package dev.terraintool.client;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.imageio.ImageIO;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The continents' pictures, shipped as JPEGs ({@code assets/terraintool/continents/}, a fifth
 * the size of PNGs; the game's textures are PNGs only): read on a thread of their own when a
 * screen first asks, then made textures, the picture and a small copy for lists. Released when
 * the Customize screen closes.
 */
final class ContinentShots {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");
	/** The small copy's size (pixels). */
	private static final int THUMB_W = 160, THUMB_H = 90;
	/** The thread the pictures are read on. */
	private static final ExecutorService DECODER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "SRTG pictures");
		t.setDaemon(true);
		return t;
	});

	/** A picture read, and its small copy; both null if it couldn't be read. */
	private record Decoded(ResourceLocation source, NativeImage full, NativeImage thumb) {
	}

	/** Pictures read and waiting to be made textures ({@link #pump}). */
	private static final ConcurrentLinkedQueue<Decoded> READY = new ConcurrentLinkedQueue<>();
	/** By picture: its texture and its small copy's (render thread only); nulls if it couldn't be read. */
	private static final Map<ResourceLocation, ResourceLocation[]> LOADED = new HashMap<>();
	/** Pictures asked for since the last release, so none is read twice (render thread only). */
	private static final Set<ResourceLocation> PENDING = new HashSet<>();
	/** How many pictures have been made textures so far: it numbers their textures' names. */
	private static int made;

	private ContinentShots() {}

	/** A continent's pictures there are: {@code continents/<slug>_1.jpg} on, in order. */
	static java.util.List<ResourceLocation> of(Minecraft mc, String slug, int most) {
		java.util.List<ResourceLocation> list = new java.util.ArrayList<>();
		for (int k = 1; k <= most; k++) {
			ResourceLocation id = ResourceLocation.fromNamespaceAndPath("terraintool", "continents/" + slug + "_" + k + ".jpg");
			if (mc.getResourceManager().getResource(id).isEmpty()) {
				break;
			}
			list.add(id);
		}
		return list;
	}

	/** The texture of a picture (or of its small copy), or null while it is being read. */
	static ResourceLocation texture(Minecraft mc, ResourceLocation source, boolean small) {
		pump(mc);
		ResourceLocation[] t = LOADED.get(source);
		if (t != null) {
			return t[small ? 1 : 0];
		}
		if (PENDING.add(source)) {
			DECODER.execute(() -> READY.add(decode(mc, source)));
		}
		return null;
	}

	/** Reads a picture and makes its small copy (on the decoder's thread); neither if it can't be read. */
	private static Decoded decode(Minecraft mc, ResourceLocation source) {
		try (InputStream in = mc.getResourceManager().getResource(source).orElseThrow().open()) {
			BufferedImage img = ImageIO.read(in);
			int w = img.getWidth(), h = img.getHeight();
			int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
			NativeImage full = new NativeImage(w, h, false);
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					full.setPixelRGBA(x, y, abgr(0xFF000000 | argb[y * w + x]));
				}
			}
			return new Decoded(source, full, shrink(argb, w, h));
		} catch (Exception e) {
			LOGGER.warn("Couldn't read the picture {}", source, e);
			return new Decoded(source, null, null);
		}
	}

	/** A small copy, each pixel the average of the pixels it covers. */
	private static NativeImage shrink(int[] argb, int w, int h) {
		NativeImage out = new NativeImage(THUMB_W, THUMB_H, false);
		for (int ty = 0; ty < THUMB_H; ty++) {
			int y0 = ty * h / THUMB_H, y1 = Math.max(y0 + 1, (ty + 1) * h / THUMB_H);
			for (int tx = 0; tx < THUMB_W; tx++) {
				int x0 = tx * w / THUMB_W, x1 = Math.max(x0 + 1, (tx + 1) * w / THUMB_W);
				long r = 0, g = 0, b = 0;
				int n = 0;
				for (int y = y0; y < y1; y++) {
					for (int x = x0; x < x1; x++) {
						int c = argb[y * w + x];
						r += c >> 16 & 255;
						g += c >> 8 & 255;
						b += c & 255;
						n++;
					}
				}
				out.setPixelRGBA(tx, ty, 0xFF000000 | (int) (b / n) << 16 | (int) (g / n) << 8 | (int) (r / n));
			}
		}
		return out;
	}

	/** A colour as NativeImage takes it (ABGR) from ARGB. */
	static int abgr(int argb) {
		return argb & 0xFF00FF00 | (argb & 0xFF) << 16 | argb >> 16 & 0xFF;
	}

	/** Pictures read since last time become textures (on the render thread). */
	private static void pump(Minecraft mc) {
		Decoded d;
		while ((d = READY.poll()) != null) {
			if (d.full() == null) {
				LOADED.put(d.source(), new ResourceLocation[2]);
				continue;
			}
			ResourceLocation full = ResourceLocation.fromNamespaceAndPath("terraintool", "continent_picture_" + made);
			ResourceLocation thumb = ResourceLocation.fromNamespaceAndPath("terraintool", "continent_picture_" + made + "_small");
			made++;
			mc.getTextureManager().register(full, new DynamicTexture(d.full()));
			mc.getTextureManager().register(thumb, new DynamicTexture(d.thumb()));
			LOADED.put(d.source(), new ResourceLocation[] { full, thumb });
		}
	}

	/**
	 * Frees every picture's textures, those read by now included. A picture still being read is not
	 * dropped: when it arrives it waits in {@link #READY}, and the next {@link #pump} makes it a
	 * texture.
	 */
	static void releaseAll(Minecraft mc) {
		pump(mc);
		for (ResourceLocation[] t : LOADED.values()) {
			for (ResourceLocation id : t) {
				if (id != null) {
					mc.getTextureManager().release(id);
				}
			}
		}
		LOADED.clear();
		PENDING.clear();
	}
}
