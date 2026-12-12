package dev.terraintool.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiDistantGeneratorMode;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGeneratorReturnType;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBiomeWrapper;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBlockStateWrapper;
import com.seibel.distanthorizons.api.interfaces.override.worldGenerator.IDhApiWorldGenerator;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiLevelLoadEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import com.seibel.distanthorizons.api.objects.data.IDhApiFullDataSource;
import dev.terraintool.world.ContinentsBiomeSource;
import dev.terraintool.world.ContinentsChunkGenerator;
import dev.terraintool.world.TerrainWorld;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import dev.terraintool.world.FarColumns;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Distant Horizons fed straight from the continents, when it is installed: for a level of ours
 * it asks this generator, not the game's chunks, for its far terrain, and gets each column of a
 * section (64 by 64, each 1 to 256 blocks across) from the continents' own data at that spacing
 * ({@code tt_lod}): rock, soil and surface, the snow or layer on it, water and ice, its biome, and its
 * trees: at a block a column (Distant Horizons' finest, all it asks for at its higher quality
 * settings) every block of them, and of structures, as the game plans its chunks; coarser, each
 * crown's rough shape over its trunk. No chunk is generated, lit or saved for it, so a far view
 * costs a few milliseconds a section instead of building every chunk it covers.
 *
 * <p>Only loaded when Distant Horizons is (it is compiled against its API).
 */
public final class DistantLod {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");
	/** The widest a section's column is, as a power of two: 256 blocks. */
	private static final byte COARSEST = 8;
	/**
	 * How many sections are worked out at once, whatever Distant Horizons' own threads: a section
	 * may build a continent (seconds of every core), and the game's own chunks come first.
	 */
	private static final Semaphore TURNS = new Semaphore(Math.max(1, Runtime.getRuntime().availableProcessors() / 4));
	/** Sections that found every turn taken, the longest waiting first: each goes back to its pool as a turn frees ({@link Section}). */
	private static final Queue<Section> WAITING = new ConcurrentLinkedQueue<>();
	/**
	* Development only, with {@code -Dterraintool.dhstats=true}: how many sections Distant Horizons
	* asked for at each detail level, and their time, logged every 20 s.
	*/
	private static final boolean STATS = Boolean.getBoolean("terraintool.dhstats");
	/**
	 * By detail level (0 a block a column, to {@link #COARSEST}): the sections asked for, and the
	 * nanoseconds they took in all.
	 */
	private static final java.util.concurrent.atomic.AtomicLongArray ASKED = new java.util.concurrent.atomic.AtomicLongArray(COARSEST + 1), TOOK = new java.util.concurrent.atomic.AtomicLongArray(COARSEST + 1);
	/** When the counts were last logged ({@link System#nanoTime()}). */
	private static volatile long lastStats = System.nanoTime();

	/**
	 * Counts a section done at a detail level, begun at {@code since}; every 20 s, logs each level's
	 * count and mean time.
	 */
	private static void stats(int detail, long since) {
		ASKED.incrementAndGet(detail);
		TOOK.addAndGet(detail, System.nanoTime() - since);
		long now = System.nanoTime();
		if (now - lastStats > 20_000_000_000L) {
			lastStats = now;
			StringBuilder b = new StringBuilder("DHSTATS sections by detail:");
			for (int d = 0; d <= COARSEST; d++) {
				long n = ASKED.get(d);
				if (n > 0) {
					b.append(String.format(" d%d %d (%.1f ms)", d, n, TOOK.get(d) / 1e6 / n));
				}
			}
			LOGGER.info(b.toString());
		}
	}

	private DistantLod() {
	}

	/**
	 * A section Distant Horizons asked for ({@link Generator#generateLod}): its {@code work}, done
	 * on its {@code pool} in one of the {@link #TURNS}, and its {@code future}, which Distant
	 * Horizons waits on.
	 *
	 * <p>The work is done on Distant Horizons' own world generator threads, as its API asks, so the
	 * player's settings for them (how many, their priority, how much of the time they run) hold for
	 * it too. Those threads are shared with the rest of Distant Horizons' work (its files, building
	 * what it draws), so none is ever held waiting for a turn: a section that finds every turn taken
	 * lets its thread go and waits in {@link #WAITING} until one frees. Distant Horizons asks for no
	 * more sections at once than it has threads, so few wait.
	 */
	private record Section(Generator owner, Executor pool, Runnable work, CompletableFuture<Void> future) {
		/**
		 * On one of the pool's threads: the work done if a turn is free, else the section set aside
		 * until one frees; neither if its level has closed or its future is done (cancelled).
		 */
		void start() {
			if (owner.closed || future.isDone()) {
				future.cancel(false);
			} else if (!TURNS.tryAcquire()) {
				WAITING.add(this);
			} else {
				try {
					work.run();
					future.complete(null);
				} catch (Throwable e) {
					future.completeExceptionally(e);
				} finally {
					TURNS.release();
				}
			}
			// A turn free (this one's, or one freed while this was set aside, with nothing waiting
			// then to take it): handed on to the section that has waited longest.
			if (TURNS.availablePermits() > 0) {
				next();
			}
		}
	}

	/** The section that has waited longest, handed back to its pool to try for a turn again. */
	private static void next() {
		Section s = WAITING.poll();
		if (s != null) {
			try {
				s.pool().execute(s::start);
			} catch (RejectedExecutionException e) {
				// (Its pool has shut down: the game is closing.)
				s.future().cancel(false);
			}
		}
	}

	/**
	 * Has Distant Horizons ask a {@link Generator} for the far terrain of every level of continents
	 * it loads (called once, as the mod starts, and only if Distant Horizons is installed).
	 */
	public static void register() {
		DhApi.events.bind(DhApiLevelLoadEvent.class, new DhApiLevelLoadEvent() {
			@Override
			public void onLevelLoad(DhApiEventParam<EventParam> event) {
				IDhApiLevelWrapper level = event.value.levelWrapper;
				if (level.getWrappedMcObject() instanceof ServerLevel server && server.getChunkSource().getGenerator() instanceof ContinentsChunkGenerator gen) {
					DhApi.worldGenOverrides.registerWorldGeneratorOverride(level, new Generator(level, server, gen));
					LOGGER.info("SRTG feeds Distant Horizons the far terrain of {} from its continents", server.dimension().location());
				}
			}
		});
	}

	/** The far terrain of one level, from its continents. */
	static final class Generator implements IDhApiWorldGenerator {
		/** The level as Distant Horizons knows it: its wrappers of blocks and biomes are made for it. */
		private final IDhApiLevelWrapper level;
		/** The level's lowest y, and the y above its highest block. */
		private final int minY, maxY;
		private final ContinentsBiomeSource biomes;
		/**
		 * Distant Horizons' wrappers of the game's block states by the generator's index, made as
		 * met: one for each of the generator's states (structures' blocks and the stand-ins of worlds
		 * of vanilla blocks are numbered last), so sized from the world as it is first used.
		 */
		private volatile IDhApiBlockStateWrapper[] states = new IDhApiBlockStateWrapper[0];
		/** Its wrappers of the game's biomes by the generator's biome index, likewise. */
		private final IDhApiBiomeWrapper[] biomeWrappers = new IDhApiBiomeWrapper[256];
		private final IDhApiBlockStateWrapper air;
		/** Its wrappers of water and ice, null until first needed. */
		private volatile IDhApiBlockStateWrapper water, ice;
		/** Whether Distant Horizons has closed it (its level unloading): sections not yet begun are dropped. */
		private volatile boolean closed;

		/** {@code server}: the level itself, for its height; {@code gen}: its generator, for its biomes. */
		Generator(IDhApiLevelWrapper level, ServerLevel server, ContinentsChunkGenerator gen) {
			this.level = level;
			this.minY = server.getMinBuildHeight();
			this.maxY = server.getMinBuildHeight() + server.getHeight();
			this.biomes = (ContinentsBiomeSource) gen.getBiomeSource();
			this.air = DhApi.Delayed.wrapperFactory.getAirBlockStateWrapper();
		}

		/** The finest it gives: a block a column. */
		@Override
		public byte getSmallestDataDetailLevel() {
			return 0;
		}

		/** The coarsest it gives: 256 blocks a column. */
		@Override
		public byte getLargestDataDetailLevel() {
			return COARSEST;
		}

		/** It fills Distant Horizons' own data sources ({@link #generateLod}): it hands back no chunks. */
		@Override
		public EDhApiWorldGeneratorReturnType getReturnType() {
			return EDhApiWorldGeneratorReturnType.API_DATA_SOURCES;
		}

		/** Distant Horizons' check of what it is given: only with {@code -Dterraintool.dhvalidate=true}. */
		@Override
		public boolean runApiValidation() {
			return Boolean.getBoolean("terraintool.dhvalidate");
		}

		@Override
		public void preGeneratorTaskStart() {
		}

		/**
		 * As its level unloads, once Distant Horizons has dropped what its own pool held: its sections
		 * still waiting for a turn are dropped too, and their futures cancelled.
		 */
		@Override
		public void close() {
			closed = true;
			WAITING.removeIf(s -> {
				if (s.owner() != this) {
					return false;
				}
				s.future().cancel(false);
				return true;
			});
		}

		/**
		 * One section: {@code source}'s columns, from chunk (chunkPosMinX, chunkPosMinZ)'s corner,
		 * each 2 to the {@code detailLevel} blocks across, filled on Distant Horizons' {@code pool}
		 * ({@link #TURNS} at a time, see {@link Section}) and handed to {@code done}.
		 */
		@Override
		public CompletableFuture<Void> generateLod(int chunkPosMinX, int chunkPosMinZ, int lodPosX, int lodPosZ, byte detailLevel, IDhApiFullDataSource source,
				EDhApiDistantGeneratorMode mode, ExecutorService pool, Consumer<IDhApiFullDataSource> done) {
			int detail = Math.min(detailLevel, COARSEST);
			Section s = new Section(this, pool, () -> {
				long t0 = System.nanoTime();
				try {
					fill(chunkPosMinX * 16, chunkPosMinZ * 16, detail, source);
				} finally {
					if (STATS) {
						stats(detail, t0);
					}
				}
				LodFeedStats.fed();
				done.accept(source);
			}, new CompletableFuture<>());
			pool.execute(s::start);
			return s.future();
		}

		/**
		 * Fills a data source's columns (as many a side as it has, from block (x0, z0), each 2 to the
		 * {@code detail} blocks across) from the generator's far ground; throws if no world is open.
		 */
		private void fill(int x0, int z0, int detail, IDhApiFullDataSource source) {
			TerrainWorld w = TerrainWorld.current();
			if (w == null) {
				throw new IllegalStateException("no SRTG world open");
			}
			int n = source.getWidthInDataColumns();
			FarColumns lod = w.lod(x0, z0, n, 1 << detail);
			List<DhApiTerrainDataPoint> points = new ArrayList<>(8);
			for (int j = 0; j < n; j++) {
				for (int i = 0; i < n; i++) {
					points.clear();
					column(w, lod.columns(), (j * n + i) * FarColumns.INTS, lod.runs(), points);
					source.setApiDataPointColumn(i, j, EDhApiWorldGenerationStep.LIGHT, new ArrayList<>(points));
				}
			}
		}

		/** One column's runs, from the bottom of the world to its top. */
		private void column(TerrainWorld w, int[] c, int k, int[] runs, List<DhApiTerrainDataPoint> out) {
			int full = dev.terraintool.util.Java17.clamp(c[k], minY + 2, maxY - 2), soil = Math.max(0, c[k + 7]);
			IDhApiBiomeWrapper biome = biome(c[k + 8]);
			int rockTop = Math.max(minY, full - 1 - soil);
			put(out, minY, rockTop, state(w, c[k + 6]), biome, 0);
			put(out, rockTop, full - 1, state(w, c[k + 5]), biome, 0);
			put(out, full - 1, full, state(w, c[k + 4]), biome, 0);
			int y = full;
			int waterTop = Math.min(c[k + 2], maxY - 1);
			// Its trees' and structures' blocks (at a block a column), bottom up from the ground.
			int first = c[k + 14], count = c[k + 15];
			boolean onGround = count > 0 && runs[3 * first] <= full;
			if (waterTop > full) {
				if (c[k + 3] != 0) {
					put(out, y, waterTop - 1, water(), biome, 12);
					put(out, waterTop - 1, waterTop, ice(), biome, 15);
				} else {
					put(out, y, waterTop, water(), biome, 13);
				}
				y = waterTop;
			} else if (c[k + 1] >= 0 && !onGround) {
				// The snow or layer on the ground, unless a log or a building stands in its place.
				put(out, y, y + 1, state(w, c[k + 1]), biome, 15);
				y++;
			}
			for (int r = first; r < first + count; r++) {
				int from = Math.max(runs[3 * r], y), to = Math.min(runs[3 * r + 1], maxY - 1);
				if (to > from) {
					put(out, y, from, air, biome, 15);
					put(out, from, to, state(w, runs[3 * r + 2]), biome, 15);
					y = to;
				}
			}
			int crownBottom = c[k + 9], crownTop = Math.min(c[k + 10], maxY - 1);
			if (crownBottom != Integer.MIN_VALUE && crownTop > Math.max(y, crownBottom)) {
				crownBottom = Math.max(y, crownBottom);
				// Under the crown: its trunk, if it stands in this column, else air.
				put(out, y, crownBottom, c[k + 12] >= 0 ? state(w, c[k + 12]) : air, biome, 15);
				put(out, crownBottom, crownTop, state(w, c[k + 11]), biome, 15);
				y = crownTop;
			}
			put(out, y, maxY, air, biome, 15);
		}

		/** A run from y bottom to top (DH counts a data source's heights from the world's bottom). */
		private void put(List<DhApiTerrainDataPoint> out, int bottom, int top, IDhApiBlockStateWrapper state, IDhApiBiomeWrapper biome, int sky) {
			if (top > bottom) {
				out.add(DhApiTerrainDataPoint.create((byte) 0, 0, sky, bottom - minY, top - minY, state, biome));
			}
		}

		/** Distant Horizons' wrapper of the generator's state index (air for none, -1). */
		private IDhApiBlockStateWrapper state(TerrainWorld w, int index) {
			IDhApiBlockStateWrapper[] all = states;
			if (all.length != w.stateCount()) {
				// (Two threads at once may each make one: the one kept is wrapped again as met.)
				all = new IDhApiBlockStateWrapper[w.stateCount()];
				states = all;
			}
			if (index < 0 || index >= all.length) {
				return air;
			}
			IDhApiBlockStateWrapper s = all[index];
			if (s == null) {
				s = wrap(w.state(index));
				all[index] = s;
			}
			return s;
		}

		private IDhApiBlockStateWrapper wrap(BlockState state) {
			return state.isAir() ? air : DhApi.Delayed.wrapperFactory.getBlockStateWrapper(new Object[] { state }, level);
		}

		private IDhApiBlockStateWrapper water() {
			if (water == null) {
				water = wrap(Blocks.WATER.defaultBlockState());
			}
			return water;
		}

		private IDhApiBlockStateWrapper ice() {
			if (ice == null) {
				ice = wrap(Blocks.ICE.defaultBlockState());
			}
			return ice;
		}

		/** Distant Horizons' wrapper of the generator's biome index (the first biome's for none, -1). */
		private IDhApiBiomeWrapper biome(int index) {
			int i = dev.terraintool.util.Java17.clamp(index, 0, biomeWrappers.length - 1);
			IDhApiBiomeWrapper b = biomeWrappers[i];
			if (b == null) {
				b = DhApi.Delayed.wrapperFactory.getBiomeWrapper(new Object[] { biomes.holder(i) }, level);
				biomeWrappers[i] = b;
			}
			return b;
		}
	}
}
