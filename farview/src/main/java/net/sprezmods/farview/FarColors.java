package net.sprezmods.farview;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.color.block.BlockTintSources;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.sprezmods.farview.api.FarSource;
import net.sprezmods.farview.mixin.SpriteContentsAccessor;

/**
 * Each block seen from afar: its top face's sprite (or its particle sprite) and the tint over it
 * (the biome's grass, foliage or water colour for the tints that take one, else the tint the
 * block's state gives, our foliage's tones), and the two together averaged, its colour. Worked out
 * once a state, when first asked, on whichever thread asks (the models and textures are only
 * read). The sprites are numbered as they are first met, for the far view's shaders to find in
 * the block atlas.
 */
final class FarColors {
	/** Where a state's tint comes from: none, the biome's grass, foliage or water colour, or the state. */
	private enum Tint { NONE, GRASS, FOLIAGE, WATER, STATE }

	/**
	 * Per state: its sprite's average colour (RGB, with the top byte set once worked out: set last,
	 * and atomically, so whoever sees it set sees the state's tint and sprite too).
	 */
	private final java.util.concurrent.atomic.AtomicIntegerArray base;
	/** Per state: where its tint comes from (null until worked out). */
	private final Tint[] tint;
	/** Per state: the colour its tint source gives for the state alone (its tint where tint is STATE). */
	private final int[] stateTint;
	/** Per state: its top's sprite's number, its sides', and whether its sides take its tint. */
	private final int[] sprite, sideSprite;
	private final boolean[] sideTinted;
	/**
	 * The colours the game's grass, foliage and water tints give for a state alone, with no biome:
	 * a state whose tint source gives one of them takes the biome's colour of that kind instead.
	 */
	private final int grassDefault, foliageDefault, waterDefault;
	/** Per state: what a shader pack takes it for (DhMesh's materials, Distant Horizons' numbers), worked out with its sprite. */
	private final byte[] material;
	/** Per sprite number: its average colour (RGB). */
	private final java.util.concurrent.atomic.AtomicIntegerArray spriteColors = new java.util.concurrent.atomic.AtomicIntegerArray(16384);
	/** The sprites met so far, by number, and where each lies in the atlas (u0, v0, u1, v1). */
	private final Map<TextureAtlasSprite, Integer> spriteNumbers = new HashMap<>();
	private float[] rects = new float[4 * 256];
	/** How many sprites have been numbered so far. */
	private volatile int sprites;

	/** For the generator's states, and two more: water and ice. */
	FarColors(int states) {
		base = new java.util.concurrent.atomic.AtomicIntegerArray(states);
		tint = new Tint[states];
		stateTint = new int[states];
		sprite = new int[states];
		sideSprite = new int[states];
		sideTinted = new boolean[states];
		material = new byte[states];
		grassDefault = BlockTintSources.grass().color(Blocks.SHORT_GRASS.defaultBlockState());
		foliageDefault = BlockTintSources.foliage().color(Blocks.OAK_LEAVES.defaultBlockState());
		waterDefault = BlockTintSources.water().color(Blocks.WATER.defaultBlockState());
	}

	/** The colour (RGB) of the generator's state s seen from afar at (x, z), in biome b. */
	int color(FarSource w, int s, Biome b, double x, double z) {
		return ARGB.multiply(0xFF000000 | baseOf(w, s), 0xFF000000 | tint(w, s, b, x, z)) & 0xFFFFFF;
	}

	/** The tint (RGB) over state s's sprite at (x, z), in biome b: white for none. */
	int tint(FarSource w, int s, Biome b, double x, double z) {
		int k = slot(w, s);
		return k < 0 ? 0xFFFFFF : tinted(k, b, x, z);
	}

	/** State s's sprite's number. */
	int sprite(FarSource w, int s) {
		int k = slot(w, s);
		return k < 0 ? 0 : sprite[k];
	}

	/** State s's sides' sprite's number (its top's where it has none of its own). */
	int sideSprite(FarSource w, int s) {
		int k = slot(w, s);
		return k < 0 ? 0 : sideSprite[k];
	}

	/** The tint over state s's sides: its top's if they take it, else white. */
	int sideTint(FarSource w, int s, Biome b, double x, double z) {
		int k = slot(w, s);
		return k < 0 || !sideTinted[k] ? 0xFFFFFF : tinted(k, b, x, z);
	}

	/** The same for water or ice (kept past the generator's states). */
	int color(BlockState state, Biome b, double x, double z) {
		int k = slot(state);
		return ARGB.multiply(0xFF000000 | base.get(k), 0xFF000000 | tinted(k, b, x, z)) & 0xFFFFFF;
	}

	/** The tint (RGB) over water's or ice's sprite at (x, z), in biome b. */
	int tint(BlockState state, Biome b, double x, double z) {
		return tinted(slot(state), b, x, z);
	}

	/** Water's or ice's sprite's number. */
	int sprite(BlockState state) {
		return sprite[slot(state)];
	}

	/** Sprite n's average colour (RGB). */
	int spriteColor(int n) {
		return n >= 0 && n < spriteColors.length() ? spriteColors.get(n) & 0xFFFFFF : 0x7F7F7F;
	}

	/** What a shader pack takes the generator's state s for (DhMesh's materials). */
	int material(FarSource w, int s) {
		int k = slot(w, s);
		return k < 0 ? DhMesh.MAT_UNKNOWN : material[k];
	}

	/** The same for water or ice. */
	int material(BlockState state) {
		return material[slot(state)];
	}

	/** How many sprites have been numbered. */
	int sprites() {
		return sprites;
	}

	/** Where sprites 0 to count - 1 lie in the atlas (u0, v0, u1, v1 each). */
	synchronized float[] rects(int count) {
		return java.util.Arrays.copyOf(rects, 4 * count);
	}

	/** The generator's state s's sprite's average colour (RGB); grey for none, or a number past its states. */
	private int baseOf(FarSource w, int s) {
		int k = slot(w, s);
		return k < 0 ? 0x7F7F7F : base.get(k) & 0xFFFFFF;
	}

	/**
	 * The generator's state s's place in the arrays (s itself), worked out if it isn't yet; -1 for
	 * none (a number under 0) or one past the generator's states.
	 */
	private int slot(FarSource w, int s) {
		if (s < 0 || s >= base.length() - 2) {
			return -1;
		}
		if (base.get(s) == 0) {
			workOut(w.state(s), s);
		}
		return s;
	}

	/**
	 * Water's place in the arrays (the last but one) or ice's (the last: any state but water is
	 * taken for ice), worked out if it isn't yet.
	 */
	private int slot(BlockState state) {
		int k = base.length() - (state.is(Blocks.WATER) ? 2 : 1);
		if (base.get(k) == 0) {
			workOut(state, k);
		}
		return k;
	}

	/** The tint (RGB) of the state at place s, at (x, z) in biome b: white for none. */
	private int tinted(int s, Biome b, double x, double z) {
		return switch (tint[s]) {
			case GRASS -> b.getGrassColor(x, z);
			case FOLIAGE -> b.getFoliageColor();
			case WATER -> b.getWaterColor();
			case STATE -> stateTint[s];
			case NONE -> 0xFFFFFF;
		} & 0xFFFFFF;
	}

	/**
	 * Works out a state into place s, once (one thread at a time; a second to ask finds it done):
	 * its top's and sides' sprites, where its tint comes from, what a pack takes it for, and last
	 * its colour.
	 */
	private synchronized void workOut(BlockState state, int s) {
		if (base.get(s) != 0) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		BlockStateModel model = mc.getModelManager().getBlockStateModelSet().get(state);
		List<BlockStateModelPart> parts = new ArrayList<>();
		model.collectParts(RandomSource.create(42L), parts);
		BakedQuad top = null;
		for (BlockStateModelPart part : parts) {
			for (BakedQuad q : part.getQuads(Direction.UP)) {
				top = q;
				break;
			}
			if (top == null) {
				for (BakedQuad q : part.getQuads(null)) {
					top = q;
					break;
				}
			}
			if (top != null) {
				break;
			}
		}
		TextureAtlasSprite sprite = top != null ? top.materialInfo().sprite() : mc.getModelManager().getBlockStateModelSet().getParticleMaterial(state).sprite();
		int c = average(sprite, state);
		Tint t = Tint.NONE;
		int layer = top != null ? top.materialInfo().tintIndex() : -1;
		if (state.is(Blocks.WATER)) {
			layer = 0;
		}
		if (layer >= 0) {
			BlockColors colors = mc.getBlockColors();
			BlockTintSource source = colors.getTintSource(state, layer);
			if (source != null) {
				int d = source.color(state);
				t = d == grassDefault ? Tint.GRASS : d == foliageDefault ? Tint.FOLIAGE : d == waterDefault || state.is(Blocks.WATER) ? Tint.WATER : Tint.STATE;
				stateTint[s] = d;
			}
		}
		tint[s] = t;
		material[s] = (byte) DhMesh.material(state);
		this.sprite[s] = number(sprite);
		// Its sides: a north face's sprite (a grass block's is its dirt and fringe), and whether it is tinted.
		BakedQuad sideQuad = null;
		for (BlockStateModelPart part : parts) {
			for (BakedQuad q : part.getQuads(Direction.NORTH)) {
				sideQuad = q;
				break;
			}
			if (sideQuad != null) {
				break;
			}
		}
		sideSprite[s] = sideQuad != null ? number(sideQuad.materialInfo().sprite()) : this.sprite[s];
		sideTinted[s] = sideQuad != null ? sideQuad.materialInfo().tintIndex() >= 0 : t != Tint.NONE;
		base.set(s, 0xFF000000 | c);
	}

	/** The sprite's number, numbering it if it is new. */
	private int number(TextureAtlasSprite s) {
		Integer n = spriteNumbers.get(s);
		if (n != null) {
			return n;
		}
		int k = sprites;
		if (4 * (k + 1) > rects.length) {
			rects = java.util.Arrays.copyOf(rects, rects.length * 2);
		}
		rects[4 * k] = s.getU0();
		rects[4 * k + 1] = s.getV0();
		rects[4 * k + 2] = s.getU1();
		rects[4 * k + 3] = s.getV1();
		if (k < spriteColors.length()) {
			spriteColors.set(k, 0xFF000000 | average(s, null));
		}
		spriteNumbers.put(s, k);
		sprites = k + 1;
		return k;
	}

	/** The average colour of a sprite's opaque pixels, or the block's map colour if they can't be read. */
	private static int average(TextureAtlasSprite sprite, BlockState state) {
		try {
			NativeImage image = ((SpriteContentsAccessor) sprite.contents()).sprezfarview$originalImage();
			if (image != null && !image.isClosed()) {
				long r = 0, g = 0, b = 0, n = 0;
				for (int y = 0; y < image.getHeight(); y++) {
					for (int x = 0; x < image.getWidth(); x++) {
						int p = image.getPixel(x, y);
						if (ARGB.alpha(p) > 32) {
							r += ARGB.red(p);
							g += ARGB.green(p);
							b += ARGB.blue(p);
							n++;
						}
					}
				}
				if (n > 0) {
					return ARGB.color(255, (int) (r / n), (int) (g / n), (int) (b / n)) & 0xFFFFFF;
				}
			}
		} catch (RuntimeException e) {
			// Fall back to the map's colour.
		}
		try {
			return state == null ? 0x7F7F7F : state.getMapColor(null, null).col;
		} catch (RuntimeException e) {
			return 0x7F7F7F;
		}
	}
}
