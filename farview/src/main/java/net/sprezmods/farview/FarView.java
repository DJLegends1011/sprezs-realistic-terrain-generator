package net.sprezmods.farview;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.sprezmods.farview.api.FarSource;
import net.sprezmods.farview.source.EditedChunks;
import net.sprezmods.farview.source.EditedSource;
import net.sprezmods.farview.source.FarSources;
import net.sprezmods.farview.source.VanillaSource;
import net.sprezmods.farview.stream.StreamClient;
import net.sprezmods.farview.ui.OtherFarViews;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The far view: the ground beyond the game's own chunks, out to its distance (FarSettings), drawn
 * straight from the world's generator (FarSource: that of the mod that makes the world, else the
 * game's own noise), in singleplayer's overworld with no other far-view mod installed (Distant
 * Horizons, Voxy); on a server that streams it, the server's (StreamClient).
 * Its samples are taken on threads of their own ({@link FarSampler}) and drawn as one mesh
 * ({@link FarRenderer}) in a pass of the frame between the sky and the terrain; the camera's far
 * plane and the game's render-distance fog are moved out to it (mixins), so it shares the game's
 * depth (reverse Z, 32-bit float: kilometres away still sort) and fog.
 */
public final class FarView {
	private static final Logger LOGGER = LoggerFactory.getLogger("sprezfarview");
	/** Laid out again at the next tick (the settings changed). */
	private static volatile boolean relayout;
	/** When the settings last changed: applied a moment after (a slider dragged isn't applied at every step). */
	private static volatile long changedNanos;
	/**
	 * What the far view is laid out with: its distance (chunks), its innermost level's spacing, and
	 * as in effect the band's reach and its finest ring's, and the trees' reach (blocks). A change to the band or the trees makes them alone again: the levels keep what they
	 * hold (the horizon takes the longest to fill).
	 */
	private static int laidDistance, laidSpacing, laidBand, laidCoarse, laidTrees;
	/** Where the ground comes from (the generator of the mod that makes the world, or the game's own noise). */
	private static FarSource source;
	/** When the band and the trees were last made, and how long they took to fill (NaN until they have). */
	private static long bandSince, treesSince;
	private static double treesSeconds = Double.NaN;
	/** The sun's shadows on it (the settings', as laid out). */
	private static boolean sunShadows = true;
	/**
	 * Its parts while it runs (the sampler null: it isn't running): the levels' samples, the trees as
	 * things of their own and the band (each null if the settings have none), and what draws them
	 * without a shader pack (made at the first frame it draws).
	 */
	private static FarSampler sampler;
	private static FarTrees trees;
	private static FarRings band;
	private static FarRenderer renderer;
	/** With a shader pack: the far view as the pack's far-terrain programs take it (IrisFar), drawn instead of by FarRenderer. */
	private static boolean shaderMode;
	/** With a shader pack: the far view's meshes as the pack's programs draw them (made at the first frame). */
	private static DhMeshes meshes;
	/**
	 * With a shader pack: what the last far view pass drew with, kept for the water's pass later in
	 * the frame (drawWater); null before the first.
	 */
	private static Frame frame;
	/** The world it was laid out for: singleplayer's overworld, or on a server the far land it streams (StreamClient.Session). */
	private static Object world;
	/** The render distance the levels were laid out for. */
	private static int laidOutFor;
	/**
	 * The chunk mask (see gameMask), a byte a chunk, in native memory: made at the first frame, freed
	 * when the far view stops.
	 */
	private static java.nio.ByteBuffer mask;
	/**
	 * gameMask's working arrays, a flag for each of the mask's chunks: whether the client holds it
	 * (with its ground within the game's reach up and down), whether the game draws it, and whether
	 * a chunk within EDGE of it along its row isn't drawn.
	 */
	private static boolean[] loaded, drawnAt, openAlong;
	/**
	 * How near a chunk the game doesn't draw its chunks have the far view's water over theirs too
	 * (chunks; its top a little over the game's, so the two don't meet in a seam): the edge of its
	 * render distance, and as the player flies on the chunks still coming. (Past them, down
	 * through the game's water, the eye passes under the far view's, where it draws a floor:
	 * FarRenderer's FLOOR, DhMesh.band.)
	 */
	private static final int EDGE = 3;
	/**
	 * How far round the camera the game draws its own ground (blocks): its render distance, or
	 * less, the nearest chunk within it the game doesn't draw: one not yet come (flown into faster
	 * than chunks load), or one whose ground is past its reach up or down (it draws sections within
	 * its render distance each way: from high up none of the ground below). Set with the mask, each
	 * frame; and the render distance itself (blocks).
	 */
	private static float drawnReach, renderReach;
	/**
	 * When the far view was last laid out whole (System.nanoTime), and a bit for each level that has
	 * been whole since.
	 */
	private static long startNanos;
	private static int readyLevels;
	/**
	 * Seconds it took to fill (NaN until it has): the levels and the band both (the longer of the
	 * two), every level (from startNanos), and the band (from bandSince).
	 */
	private static double filledSeconds = Double.NaN, levelsSeconds = Double.NaN, bandSeconds = Double.NaN;
	/** The player's chunk fade-in time, while the far view has it at none (-1 when it doesn't). */
	private static double fadeWas = -1;

	private FarView() {
	}

	/** What a frame's drawing needs: the camera, its view, how far the game's own chunks reach (blocks), and the far view's parts. */
	record Frame(Vec3 cam, org.joml.FrustumIntersection view, float own, FarSampler sampler, FarRings band, FarTrees trees, java.nio.ByteBuffer mask, int maskSide, int maskX, int maskZ) {
		/** Whether the game draws chunk (cx, cz) itself (the mask's 1s). */
		boolean gameDraws(int cx, int cz) {
			int i = cx - maskX, j = cz - maskZ;
			return mask != null && i >= 0 && j >= 0 && i < maskSide && j < maskSide && mask.get(j * maskSide + i) != 0;
		}
	}

	/** How far the far view reaches as laid out for the distance asked (blocks): before it starts too (a shader pack is built before the world opens). */
	static int plannedReach() {
		if (sampler != null) {
			return sampler.reach();
		}
		return FarSettings.get().distance() * 16;
	}

	/** Whether the far view is wanted at all: on in its settings, with no other far-view mod installed. */
	public static boolean wanted() {
		return FarSettings.get().on() && OtherFarViews.installed() == null;
	}

	/** The settings changed: laid out again with them, a quarter of a second after the last change. */
	static void settingsChanged() {
		changedNanos = System.nanoTime();
		relayout = true;
	}

	/**
	 * Once, as the client starts (FarViewMod.initClient): from then on the far view starts and stops
	 * with the world, checked each client tick, and a server's far land is listened for (StreamClient).
	 */
	public static void register() {
		FarEvents.CLIENT_TICK.add(FarView::tick);
		StreamClient.register();
	}

	/**
	 * What the far view would draw now: singleplayer's overworld, or in the overworld of a server
	 * that streams the far land, that (once the server has welcomed the player); else nothing.
	 */
	private static Object target(Minecraft mc) {
		if (mc.level == null || mc.level.dimension() != Level.OVERWORLD) {
			return null;
		}
		return mc.getSingleplayerServer() != null ? mc.getSingleplayerServer().overworld() : StreamClient.ready();
	}

	/**
	 * The render distance the far view is laid out for: in singleplayer the one asked for, not the
	 * effective one (as a world opens, that is the server's until it hears the client's: a world at
	 * 32 got levels for 8); on a server, the server's where that is less (the game's chunks reach no
	 * further).
	 */
	private static int renderDistance(Minecraft mc) {
		return mc.getSingleplayerServer() != null ? mc.options.renderDistance().get() : mc.options.getEffectiveRenderDistance();
	}

	/** Whether the far view would draw world w: a mod offers its ground, or it's a vanilla world and those are drawn. */
	private static boolean draws(net.minecraft.server.level.ServerLevel w) {
		return FarSettings.get().vanillaWorlds ? FarSources.canRead(w) : FarSources.offered(w) != null;
	}

	/** Whether the world open is a vanilla one the far view leaves alone (vanilla worlds off): for the tuning screen. */
	public static boolean vanillaHeld() {
		var server = Minecraft.getInstance().getSingleplayerServer();
		return server != null && server.overworld() != null && !FarSettings.get().vanillaWorlds && FarSources.offered(server.overworld()) == null
				&& FarSources.canRead(server.overworld());
	}

	/** Starts with a world it can draw, and stops when it closes. */
	private static void tick(Minecraft mc) {
		Object w = target(mc);
		// Laid out again if the render distance is changed, or a shader pack is turned on or off.
		if (w != world || w != null && sampler != null && (renderDistance(mc) != laidOutFor || IrisFar.shadersOn() != shaderMode)) {
			relayout = false;
			stop();
			if (w != null) {
				start(mc, w);
			}
			world = w;
		} else if (relayout && System.nanoTime() - changedNanos > 250_000_000L) {
			relayout = false;
			if (w != null) {
				retune(mc, w);
			}
		}
	}

	/**
	 * The settings changed: laid out again if the far view's distance did (or it was switched on or
	 * off), else only the band or the trees made again if theirs did.
	 */
	private static void retune(Minecraft mc, Object w) {
		FarSettings s = FarSettings.get();
		if (sampler == null || !wanted() || s.distance() != laidDistance) {
			stop();
			start(mc, w);
			world = w;
			return;
		}
		sunShadows = s.sunShadows();
		if (s.trees() != laidTrees) {
			makeTrees(s.trees());
		}
		if (bandReach(s) != laidBand || s.coarse() != laidCoarse) {
			makeBand(bandReach(s), s.coarse());
		}
		LOGGER.info("Far view: now {}", s.summary());
	}

	/** How far past the game's chunks the band reaches as in effect: the settings', but no farther than the levels. */
	private static int bandReach(FarSettings s) {
		return sampler == null ? s.band() : Math.max(0, Math.min(s.band(), sampler.reach() - laidOutFor * 16));
	}

	/** The trees as things of their own out to radius blocks (none at 0): made again, the levels and band kept. */
	private static void makeTrees(int radius) {
		if (trees != null) {
			trees.close();
		}
		trees = radius > 0 ? new FarTrees(source, sampler.colors, sampler.pool, sampler.threads, radius) : null;
		laidTrees = radius;
		if (trees != null) {
			trees.under = band == null ? 0 : band.outer - 256;
		}
		treesSince = System.nanoTime();
		treesSeconds = Double.NaN;
		if (renderer != null) {
			renderer.resetTrees(trees == null ? 0 : trees.slots);
		}
		if (meshes != null) {
			meshes.resetTrees(trees);
		}
	}

	/**
	 * The band, reach blocks past the game's chunks (none at 0), a block a column for its first
	 * first blocks and coarser ring by ring past them: made again, the levels and trees kept.
	 */
	private static void makeBand(int reach, int first) {
		if (band != null) {
			band.close();
		}
		band = reach > 0 ? new FarRings(source, sampler.colors, sampler.pool, sampler.threads, laidOutFor * 16, first, reach, shaderMode) : null;
		if (band != null && band.rings.length == 0) {
			band = null;
		}
		laidBand = reach;
		laidCoarse = first;
		bandSince = System.nanoTime();
		bandSeconds = Double.NaN;
		if (band != null) {
			LOGGER.info("Far view: the band's rings: {}", band.describe());
		}
		if (trees != null) {
			trees.under = band == null ? 0 : band.outer - 256;
		}
		if (renderer != null) {
			renderer.resetBand(band);
		}
		if (meshes != null) {
			meshes.resetBand(band);
		}
	}

	/** What the tuning screen shows: what is in effect and how far along it is. */
	public record Status(boolean running, boolean shaders, int band, int trees, int levels, int levelsWhole, int bandMissing, double bandSeconds, int treesMissing, double treesSeconds,
			double levelsSeconds) {
	}

	/** What is in effect now and how far along it is, for the tuning screen (not running: all 0 and NaN). */
	public static Status status() {
		if (sampler == null) {
			return new Status(false, false, 0, 0, 0, 0, 0, Double.NaN, 0, Double.NaN, Double.NaN);
		}
		int whole = 0;
		for (int l = 0; l < sampler.levels; l++) {
			whole += sampler.ready[l] == -1L ? 1 : 0;
		}
		return new Status(true, shaderMode, laidBand, laidTrees, sampler.levels, whole, band == null ? 0 : Math.max(0, band.missing()), bandSeconds, trees == null ? 0 : Math.max(0, trees.missing),
				treesSeconds, levelsSeconds);
	}

	/** The band's reach as it would be in effect with these settings (the tuning screen's sliders show it). */
	public static int effectiveBand(FarSettings s) {
		return bandReach(s);
	}

	/**
	 * Lays the far view out for world w with the settings as they are: its source, then its levels
	 * (how many and how far apart, from the render distance and the distance asked), its trees and
	 * its band. Nothing (the sampler stays null) if it isn't wanted or the world has no ground to read.
	 */
	private static void start(Minecraft mc, Object w) {
		// The generator's ground, with the chunks players have changed as they stand.
		source = wanted() ? open(mc, w) : null;
		if (source == null) {
			return;
		}
		FarSettings settings = FarSettings.get();
		int chunks = settings.distance(), treeReach = settings.trees();
		sunShadows = settings.sunShadows();
		laidOutFor = renderDistance(mc);
		float inner = laidOutFor * 16;
		// The innermost level reaches half as far again as the game's chunks; each level out, twice
		// as far as the last, until the far view's distance.
		int spacing = 2;
		while (spacing * (FarSampler.N / 2) < 1.5F * inner) {
			spacing *= 2;
		}
		int levels = 1;
		while (levels < FarRenderer.MAX_LEVELS && (FarSampler.N / 2) * (spacing << (levels - 1)) < chunks * 16) {
			levels++;
		}
		shaderMode = IrisFar.shadersOn();
		sampler = new FarSampler(source, levels, spacing, w instanceof StreamClient.Session);
		laidDistance = chunks;
		laidSpacing = spacing;
		// With a shader pack the ground has its crowns past the trees' reach, and is bare within it
		// for them to stand on (DhMeshes).
		makeTrees(treeReach);
		makeBand(bandReach(settings), settings.coarse());
		world = w;
		// The game (and Sodium) fade each chunk section in from the fog's colour as it is built;
		// over the far view, already showing that ground, the sections at the render distance's
		// edge (built over and over) stand pale. None while the far view is on, as Distant Horizons
		// does; the player's own time back when it stops.
		var fade = mc.options.chunkSectionFadeInTime();
		if (fade.get() > 0.0) {
			fadeWas = fade.get();
			fade.set(0.0);
		}
		startNanos = System.nanoTime();
		readyLevels = 0;
		filledSeconds = Double.NaN;
		levelsSeconds = Double.NaN;
		bandSeconds = Double.NaN;
		LOGGER.info("Far view: {}: {} levels of {} samples a side, {} to {} blocks apart, out to {} blocks{}", source.describe(), levels, FarSampler.N, spacing,
				spacing << (levels - 1), sampler.reach(), shaderMode ? ", through the shader pack" : "");
	}

	/**
	 * The far view's source for what it draws: in singleplayer, world w's ground (sourceFor) with the
	 * chunks players changed there, looked over nearest the player first; on a server, the server's
	 * far land with the changed chunks it sends.
	 */
	private static FarSource open(Minecraft mc, Object w) {
		if (w instanceof net.minecraft.server.level.ServerLevel level) {
			var player = mc.player;
			return EditedChunks.open(level, sourceFor(level), player == null ? 0 : player.getBlockX() >> 4, player == null ? 0 : player.getBlockZ() >> 4, true);
		}
		return w instanceof StreamClient.Session s ? s.source() : null;
	}

	/**
	 * Where the far view's ground comes from in world w (FarSources): the generator of the mod that
	 * makes it, else the game's own noise in a world it makes with it, else nowhere (none is drawn).
	 */
	private static FarSource sourceFor(net.minecraft.server.level.ServerLevel w) {
		// Vanilla worlds only if those are drawn.
		FarSources.Found found = FarSettings.get().vanillaWorlds ? FarSources.find(w) : FarSources.offered(w);
		if (found == null) {
			return null;
		}
		if (found.source() instanceof VanillaSource v && Boolean.getBoolean("sprezfarview.vanillaCheck")) {
			var at = Minecraft.getInstance().player.blockPosition();
			v.check(w, (net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator) w.getChunkSource().getGenerator(), at.getX(), at.getZ());
		}
		return found.source();
	}

	/** Whether the far view can draw the world open: in singleplayer, if its overworld's generator is one it reads; on a server, if the server streams the far land. */
	public static boolean canDraw() {
		Minecraft mc = Minecraft.getInstance();
		var server = mc.getSingleplayerServer();
		if (server == null) {
			return mc.level != null && StreamClient.ready() != null;
		}
		if (server.overworld() == null) {
			return false;
		}
		return draws(server.overworld());
	}

	/**
	 * Closes every part there is and frees what it holds, gives the player's chunk fade-in time
	 * back, and forgets the world it was laid out for.
	 */
	private static void stop() {
		if (sampler != null) {
			sampler.close();
		}
		if (trees != null) {
			trees.close();
		}
		if (band != null) {
			band.close();
		}
		if (renderer != null) {
			renderer.close();
		}
		if (meshes != null) {
			meshes.close();
		}
		if (mask != null) {
			org.lwjgl.system.MemoryUtil.memFree(mask);
		}
		if (fadeWas >= 0.0) {
			Minecraft.getInstance().options.chunkSectionFadeInTime().set(fadeWas);
			fadeWas = -1;
		}
		mask = null;
		sampler = null;
		source = null;
		trees = null;
		band = null;
		renderer = null;
		meshes = null;
		frame = null;
		world = null;
	}

	/** Whether the far view is running: laid out for the world open, whether or not any of it is drawn yet. */
	public static boolean active() {
		return sampler != null;
	}

	/** Whether the client holds chunk (cx, cz) (from any thread: Sodium's builders ask). */
	public static boolean clientHolds(int cx, int cz) {
		var level = Minecraft.getInstance().level;
		return level != null && level.getChunkSource().hasChunk(cx, cz);
	}

	/** How far the camera's far plane must reach for the far view (blocks). */
	public static float depthFar() {
		// The far corner of a window five tiles out each way, and some. (With a shader pack, the far
		// view has a depth of its own: the world's is left as it is.)
		return sampler == null || shaderMode ? 0 : sampler.reach() * 2.0F;
	}

	/** The tiles over chunks players changed since the last frame made again (EditedChunks, or the server's), drawn as they were till then. */
	private static void staleEdited() {
		if (!(source instanceof EditedSource edited)) {
			return;
		}
		for (Long k = edited.edits.changed(); k != null; k = edited.edits.changed()) {
			int x0 = net.minecraft.world.level.ChunkPos.getX(k) * 16, z0 = net.minecraft.world.level.ChunkPos.getZ(k) * 16;
			sampler.stale(x0, z0, x0 + 16, z0 + 16);
			if (band != null) {
				band.stale(x0, z0, x0 + 16, z0 + 16);
			}
			if (trees != null) {
				trees.stale(x0, z0, x0 + 16, z0 + 16);
			}
		}
	}

	/** Where the game's render-distance fog should start and end with the far view (blocks). */
	public static float fogStart() {
		return sampler == null || shaderMode ? 0 : sampler.reach() * 0.55F;
	}

	/** Where that fog should end (blocks); as fogStart, 0 when not running or with a shader pack. */
	public static float fogEnd() {
		return sampler == null || shaderMode ? 0 : sampler.reach() * 0.98F;
	}

	/**
	 * Seconds the far view took to fill since it was last laid out whole (NaN until it has): until
	 * every level held every tile, or until the band did, if there is one and it took longer.
	 */
	public static double filledSeconds() {
		return filledSeconds;
	}

	/** In the frame's far view pass, on the render thread: takes what has been sampled, and draws. */
	public static void draw(RenderTarget target) {
		if (sampler == null) {
			return;
		}
		if (shaderMode) {
			drawThroughPack();
			return;
		}
		if (renderer == null) {
			renderer = new FarRenderer(sampler.levels, trees == null ? 0 : trees.slots, band);
		}
		Minecraft mc = Minecraft.getInstance();
		var camera = mc.gameRenderer.mainCamera();
		Vec3 cam = camera.position();
		// Where the camera looks, along the ground (yaw 0 faces south, +z).
		double yaw = Math.toRadians(camera.yRot());
		int[] at = gameMask(mc, cam);
		staleEdited();
		float own = drawnReach;
		sampler.schedule(cam.x, cam.z, -Math.sin(yaw), Math.cos(yaw), own);
		if (trees != null) {
			trees.schedule(cam.x, cam.z, -Math.sin(yaw), Math.cos(yaw), own);
			for (FarTrees.Tile t = trees.poll(); t != null; t = trees.poll()) {
				renderer.upload(t, trees.side);
			}
		}
		if (band != null) {
			band.schedule(cam.x, cam.z, -Math.sin(yaw), Math.cos(yaw), own);
			// A few tiles a frame (each up to a few hundred kilobytes): the rest wait their turn.
			FarRings.Made t;
			for (int k = 0; k < 16 && (t = band.poll()) != null; k++) {
				renderer.upload(t);
			}
		}
		for (FarSampler.Tile t = sampler.poll(); t != null; t = sampler.poll()) {
			renderer.upload(t);
		}
		noteProgress();
		org.joml.FrustumIntersection view = new org.joml.FrustumIntersection(camera.getViewRotationProjectionMatrix(new org.joml.Matrix4f()), false);
		renderer.draw(target, cam, view, sampler, trees, band, sun(mc, camera), mask, at[0], at[1], at[2], own);
	}

	/**
	 * Which chunks round the camera the game draws itself, into the mask (1 for each, 2 near its
	 * edge): those within its render distance whose neighbours it has too (a chunk is drawn once
	 * they are); the mask reaches a chunk past it each way. Returns its side and first chunk (x, z).
	 */
	private static int[] gameMask(Minecraft mc, Vec3 cam) {
		int rd = mc.options.getEffectiveRenderDistance();
		int reach = Math.min(rd + 1, (FarRenderer.MAX_MASK - 1) / 2), side = 2 * reach + 1;
		int cx = Math.floorDiv((int) Math.floor(cam.x), 16) - reach, cz = Math.floorDiv((int) Math.floor(cam.z), 16) - reach;
		if (mask == null) {
			mask = org.lwjgl.system.MemoryUtil.memAlloc(FarRenderer.MAX_MASK * FarRenderer.MAX_MASK);
		}
		if (loaded == null || loaded.length < side * side) {
			loaded = new boolean[FarRenderer.MAX_MASK * FarRenderer.MAX_MASK];
			drawnAt = new boolean[loaded.length];
			openAlong = new boolean[loaded.length];
		}
		var chunks = mc.level.getChunkSource();
		// The game draws a chunk's sections only within its render distance each way, up and down
		// too (Sodium as vanilla): from high over the ground the chunks round the camera are drawn
		// without their ground, so the far view draws them. A chunk counts as out of reach if the
		// lowest of five of its columns' tops (its corners and middle) is.
		double reachY = rd * 16 - 16;
		boolean high = cam.y - reachY > mc.level.getMinY();
		renderReach = rd * 16.0F;
		drawnReach = renderReach;
		GameSections.beginFrame(cx, cz, side);
		for (int j = 0; j < side; j++) {
			for (int i = 0; i < side; i++) {
				boolean has = chunks.hasChunk(cx + i, cz + j);
				if (!has) {
					GameSections.gone(cx + i, cz + j);
				}
				if (has && high && (i - reach) * (i - reach) + (j - reach) * (j - reach) <= rd * rd) {
					var chunk = mc.level.getChunk(cx + i, cz + j);
					int low = Integer.MAX_VALUE, top = Integer.MIN_VALUE;
					for (int k = 0; k < 5; k++) {
						int h = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, k == 4 ? 8 : (k & 1) * 15, k == 4 ? 8 : (k >> 1) * 15);
						low = Math.min(low, h);
						top = Math.max(top, h);
					}
					// The top block's section, as the game measures it: its nearest point.
					double below = cam.y - (Math.floorDiv(low - 1, 16) * 16 + 16), above = Math.floorDiv(top - 1, 16) * 16 - cam.y;
					if (below > reachY || above > reachY) {
						has = false;
					}
				}
				loaded[j * side + i] = has;
			}
		}
		for (int j = 0; j < side; j++) {
			for (int i = 0; i < side; i++) {
				// A chunk short of the render distance: where the game's own edge falls is the
				// renderer's to say (Sodium's isn't vanilla's circle); the far view under a chunk the
				// game draws only hides behind it, a chunk it doesn't draw would show the sky.
				boolean within = (i - reach) * (i - reach) + (j - reach) * (j - reach) <= (rd - 1) * (rd - 1) && i > 0 && j > 0 && i < side - 1 && j < side - 1;
				boolean drawn = within;
				for (int dj = -1; drawn && dj <= 1; dj++) {
					for (int di = -1; drawn && di <= 1; di++) {
						drawn = loaded[(j + dj) * side + i + di];
					}
				}
				if (within && !drawn) {
					double d = Math.max(0, Math.hypot((cx + i + 0.5) * 16 - cam.x, (cz + j + 0.5) * 16 - cam.z) - 12);
					drawnReach = (float) Math.min(drawnReach, d);
				}
				// And only once its ground is built to draw (Sodium's, a moment after it comes):
				// before, neither drew it (GameSections). Not counted in the reach above: Sodium
				// builds what is out of view only once it is looked at, and a chunk behind the
				// camera held the far view's band in toward it, made again and again.
				drawn = drawn && GameSections.built(mc, cx + i, cz + j);
				drawnAt[j * side + i] = drawn;
			}
		}
		// A chunk the game draws within EDGE of one it doesn't (its render distance's edge, or
		// the chunks still coming as the player flies on): 2, the far view's water drawn over its
		// water too (farinfo.glsl). Each row's first (any not drawn within EDGE along it), then
		// down the columns.
		for (int j = 0; j < side; j++) {
			for (int i = 0; i < side; i++) {
				boolean open = false;
				for (int a = i - EDGE; !open && a <= i + EDGE; a++) {
					open = a < 0 || a >= side || !drawnAt[j * side + a];
				}
				openAlong[j * side + i] = open;
			}
		}
		mask.clear();
		for (int j = 0; j < side; j++) {
			for (int i = 0; i < side; i++) {
				byte v = 0;
				if (drawnAt[j * side + i]) {
					boolean near = false;
					for (int b = j - EDGE; !near && b <= j + EDGE; b++) {
						near = b < 0 || b >= side || openAlong[b * side + i];
					}
					v = near ? (byte) 2 : 1;
				}
				mask.put(v);
			}
		}
		mask.flip();
		return new int[] { side, cx, cz };
	}

	/**
	 * With a shader pack, in the frame's far view pass: takes what has been made into its meshes,
	 * and with Iris before 1.12 draws the solid ground through the pack (its water later,
	 * drawWater). Iris 1.12 asks for both itself, later in the frame (IrisFarPipeline12.lodPass).
	 */
	private static void drawThroughPack() {
		Minecraft mc = Minecraft.getInstance();
		if (meshes == null) {
			// Room for up to 32 million quads (2 GB; the buffer grows to it as it needs): the band
			// and trees may be made wider as the far view runs.
			// (Kept as the Iris installed draws them: in OpenGL's buffers before Iris 1.12, the game's from 1.12 on.)
			int most = Integer.getInteger("sprezfarview.shaderQuads", 32 << 20);
			meshes = new DhMeshes(sampler.colors, sampler.levels, band, trees, IrisFar.version() >= 12 ? new DhPages(most) : new DhBuffer(most));
		}
		var camera = mc.gameRenderer.mainCamera();
		Vec3 cam = camera.position();
		double yaw = Math.toRadians(camera.yRot());
		int[] at = gameMask(mc, cam);
		staleEdited();
		float own = drawnReach;
		sampler.schedule(cam.x, cam.z, -Math.sin(yaw), Math.cos(yaw), own);
		if (trees != null) {
			trees.schedule(cam.x, cam.z, -Math.sin(yaw), Math.cos(yaw), own);
			FarTrees.Tile square;
			for (int k = 0; k < 8 && (square = trees.poll()) != null; k++) {
				meshes.trees(square, cam);
			}
		}
		if (band != null) {
			band.schedule(cam.x, cam.z, -Math.sin(yaw), Math.cos(yaw), own);
			FarRings.Made t;
			for (int k = 0; k < 16 && (t = band.poll()) != null; k++) {
				meshes.band(t);
			}
		}
		// A few ground tiles a frame (each meshed with its neighbours' edges on this thread).
		FarSampler.Tile t;
		for (int k = 0; k < 8 && (t = sampler.poll()) != null; k++) {
			meshes.ground(t, sampler);
		}
		// Those meshed for another reach of the trees, a few a frame.
		meshes.remesh(sampler, 4);
		noteProgress();
		frame = new Frame(cam, new org.joml.FrustumIntersection(camera.getViewRotationProjectionMatrix(new org.joml.Matrix4f()), false), own, sampler, band, trees, mask, at[0], at[1], at[2]);
		if (IrisFar.version() == 11) {
			IrisFarPipeline p = IrisFarPipeline.current;
			if (p != null) {
				p.drawSolid(meshes, frame);
			}
		}
	}

	/**
	 * With a shader pack, the render distance its far-terrain programs are told (its "far", which
	 * packs keep the far terrain out of, a little short of it: Bliss, as for Distant Horizons): the
	 * game's own, or while chunks within it aren't drawn (flown into faster than they load), out
	 * to the nearest of them, so the far view shows there rather than nothing.
	 */
	static float packFar() {
		return drawnReach < renderReach - 16 ? drawnReach + 16 : -1;
	}

	/** Whether the far view is being drawn through a shader pack (else the pack is told there is no far terrain to read). */
	static boolean drawingThroughPack() {
		return shaderMode && sampler != null && frame != null;
	}

	/**
	 * With a shader pack and Iris before 1.12, as the world's see-through things are drawn (Iris's
	 * beginTranslucents): the far view's water.
	 */
	public static void drawWater() {
		if (shaderMode && meshes != null && frame != null && IrisFar.version() == 11 && IrisFarPipeline.current != null) {
			IrisFarPipeline.current.drawWater(meshes, frame);
		}
	}

	/** With a shader pack: the far view's meshes, as its pass left them this frame (null if it isn't drawn through the pack). */
	static DhMeshes packMeshes() {
		return shaderMode ? meshes : null;
	}

	/** With a shader pack: what the far view's pass this frame drew with (null before it). */
	static Frame packFrame() {
		return shaderMode ? frame : null;
	}

	/**
	 * Toward the sun as the sky draws it (its angle turns it from east to west over the top), or
	 * the moon's at night, and how dark its shadows on the far view (less at night, none in rain).
	 */
	private static float[] sun(Minecraft mc, net.minecraft.client.Camera camera) {
		float partialTicks = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		var probe = camera.attributeProbe();
		float angle = (float) Math.toRadians((Float) probe.getValue(net.minecraft.world.attribute.EnvironmentAttributes.SUN_ANGLE, partialTicks));
		float strength = sunShadows ? 0.45F : 0.0F;
		if (Math.cos(angle) < 0) {
			angle = (float) Math.toRadians((Float) probe.getValue(net.minecraft.world.attribute.EnvironmentAttributes.MOON_ANGLE, partialTicks));
			strength = sunShadows ? 0.2F : 0.0F;
		}
		float x = (float) -Math.sin(angle), y = (float) Math.cos(angle);
		strength *= 1.0F - mc.level.getRainLevel(partialTicks);
		return new float[] { x, y, 0.0F, y > 0 ? strength : 0.0F };
	}

	/** Logs each level as it first has every tile, and when all have. */
	private static void noteProgress() {
		for (int l = 0; l < sampler.levels; l++) {
			if ((readyLevels & 1 << l) == 0 && sampler.ready[l] == -1L) {
				readyLevels |= 1 << l;
				double s = (System.nanoTime() - startNanos) / 1e9;
				LOGGER.info("Far view: level {} ({} blocks apart) whole {} s in", l, sampler.spacing(l), String.format("%.1f", s));
				if (readyLevels == (1 << sampler.levels) - 1) {
					levelsSeconds = s;
					LOGGER.info("Far view: every level whole {} s in{}", String.format("%.1f", s), (source instanceof EditedSource e ? e.inner : source) instanceof VanillaSource ? "; " + VanillaSource.timing() : "");
				}
			}
		}
		if (trees != null && trees.missing == 0 && Double.isNaN(treesSeconds)) {
			treesSeconds = (System.nanoTime() - treesSince) / 1e9;
			LOGGER.info("Far view: the trees whole {} s in", String.format("%.1f", treesSeconds));
		}
		if (band != null && band.whole() && Double.isNaN(bandSeconds)) {
			bandSeconds = (System.nanoTime() - bandSince) / 1e9;
			double[] ms = band.times();
			LOGGER.info("Far view: the band whole {} s in: {} tiles, each {} ms from the generator, {} ms made into faces, {} ms into quads; {} faces held",
					String.format("%.1f", bandSeconds), band.made(), String.format("%.1f", ms[0]), String.format("%.1f", ms[1]), String.format("%.1f", ms[2]),
					renderer != null ? renderer.bandFaces() : meshes != null ? meshes.quadsHeld() : 0);
		}
		// Filled: every level, and the band.
		if (Double.isNaN(filledSeconds) && !Double.isNaN(levelsSeconds) && (band == null || !Double.isNaN(bandSeconds))) {
			filledSeconds = Math.max(levelsSeconds, band == null ? 0 : bandSeconds);
		}
	}
}
