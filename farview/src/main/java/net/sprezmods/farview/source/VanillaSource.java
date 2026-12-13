package net.sprezmods.farview.source;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;
import net.sprezmods.farview.mixin.SurfaceRulesContextAccessor;

/**
 * The far view's ground in a world the game makes with its own noise (a vanilla world, or one of
 * a data pack that keeps its generator): the game's own terrain, read without making chunks. For
 * each far column, its final density (the function the game fills a chunk from) sampled down the
 * column a noise cell (8 blocks) at a time, the ground's top where it turns from solid to air
 * (between two cells' corners the game interpolates, as here: so the top is the game's own); the
 * biome there; its top, soil and rock by the world's own surface rules (grass, sand, snow, the
 * badlands' bands), as the game builds a chunk's surface; the sea to its level, frozen where the
 * biome is cold, snow on cold ground. A column's place is its middle, as every source's
 * ({@link FarColumns}).
 *
 * <p>Not the game's: what its features place (trees, plants, lakes on the surface, structures),
 * which only a chunk made in full has. Trees stand in by biome (VanillaTrees: the game's own
 * kinds of tree, about as many and as tall), so a forest reads as one from afar; they aren't
 * where the game's own are, which come in with its chunks.
 *
 * <p>This build's game samples its noise a point at a time (26.3 samples whole volumes at once):
 * the density is asked at each corner, its parts that don't change with height (the game's
 * flat_cache and cache_2d) once a column (Columns), and the game's estimate of the ground (its
 * preliminary surface) from a NoiseChunk of the game's own, as its surface rules ask for it.
 */
public final class VanillaSource implements FarSource {
	/**
	 * Ints a column takes; and how tall the game's noise cells are (blocks): the density is read at
	 * their corners down a column.
	 */
	private static final int W = FarColumns.INTS, CELL = 8;
	/** How deep a column's surface rules are asked (its top, its soil, then the rock under). */
	private static final int SOIL_LOOK = 10;

	/** The level read: the stand-in chunk the surface rules are given is made for its height. */
	private final ServerLevel level;
	/** The generator's settings: its noise, its surface rules, its default block. */
	private final NoiseGeneratorSettings settings;
	/** The world's noise as the server holds it. */
	private final RandomState random;
	/** The world's surface rules: what a column's top, soil and rock are. */
	private final SurfaceRules.RuleSource rule;
	/** The game's surface system for the world (its surface noises, the badlands' bands): the rules' context is made from it. */
	private final SurfaceSystem surface;
	/** Where the world's biomes come from. */
	private final BiomeSource biomeSource;
	/** Every biome the world can have. */
	private final Set<Holder<Biome>> possible;
	/** The game's biomes, as the surface rules' context is given them. */
	private final Registry<Biome> biomeRegistry;
	/** Those biomes by number (a column's {@link FarColumns#BIOME}). */
	private final List<Holder<Biome>> biomes = new ArrayList<>();
	/** Each biome's number. */
	private final Map<Holder<Biome>, Integer> biomeIndex = new HashMap<>();
	/** Each biome's stand-in trees, by its number. */
	private final VanillaTrees.Kind[] kinds;
	/** The generator's lowest y, its height and its sea level, as the surface rules ask for them. */
	private final WorldGenerationContext context;
	/** The generator's noise settings, as clamped to the level's height. */
	private final NoiseSettings noise;
	/** The lowest y the noise fills, how many blocks high it is, and the sea's level. */
	private final int minY, height, sea;
	/** The world's seed: the stand-in trees' places come from it. */
	private final long seed;
	/** The numbers (Block.getId) of the generator's default block, a layer of snow, and ice. */
	private final int stone, snow, ice;
	/** The sea, for the NoiseChunk's aquifers (asked for nothing here). */
	private final Aquifer.FluidStatus water;

	/** level's noise, as generator makes its chunks from it: nothing is sampled until ground is asked for. */
	VanillaSource(ServerLevel level, NoiseBasedChunkGenerator generator) {
		this.level = level;
		settings = generator.generatorSettings().value();
		random = level.getChunkSource().randomState();
		rule = settings.surfaceRule();
		surface = random.surfaceSystem();
		biomeSource = generator.getBiomeSource();
		possible = biomeSource.possibleBiomes();
		biomeRegistry = level.registryAccess().registryOrThrow(Registries.BIOME);
		for (Holder<Biome> b : possible) {
			biomeIndex.put(b, biomes.size());
			biomes.add(b);
		}
		kinds = new VanillaTrees.Kind[biomes.size()];
		for (int i = 0; i < kinds.length; i++) {
			kinds[i] = VanillaTrees.kind(biomes.get(i));
		}
		noise = settings.noiseSettings().clampToHeightAccessor(level);
		minY = noise.minY();
		height = noise.height();
		sea = generator.getSeaLevel();
		context = new WorldGenerationContext(generator, level);
		seed = level.getSeed();
		stone = Block.getId(settings.defaultBlock());
		snow = Block.getId(Blocks.SNOW.defaultBlockState());
		ice = Block.getId(Blocks.ICE.defaultBlockState());
		water = new Aquifer.FluidStatus(sea, Blocks.WATER.defaultBlockState());
	}

	/**
	 * For the far view's development (-Dsprezfarview.vanillaCheck): the ground as read here
	 * against the game's own (its base height, a column at a time), at random columns round (x, z),
	 * a block a column and far apart; the differences logged.
	 */
	public void check(ServerLevel level, NoiseBasedChunkGenerator generator, int x, int z) {
		java.util.Random r = new java.util.Random(1);
		int[] strides = { 1, 4, 16, 64 };
		for (int stride : strides) {
			int worst = 0, off = 0, n = 0;
			String example = "";
			for (int t = 0; t < 60; t++) {
				int bx = x + r.nextInt(20000) - 10000, bz = z + r.nextInt(20000) - 10000;
				bx = Math.floorDiv(bx, 64) * 64;
				bz = Math.floorDiv(bz, 64) * 64;
				int[] g = grounds(new Sampling(), bx, bz, 2, stride);
				int cx = stride > CELL_XZ ? Math.round(bx / (float) CELL_XZ) * CELL_XZ : bx, cz = stride > CELL_XZ ? Math.round(bz / (float) CELL_XZ) * CELL_XZ : bz;
				int game = generator.getBaseHeight(cx, cz, Heightmap.Types.OCEAN_FLOOR_WG, level, random);
				int d = g[0] - game;
				n++;
				if (d != 0) {
					off++;
				}
				if (Math.abs(d) > Math.abs(worst)) {
					worst = d;
					example = cx + " " + cz + ": " + g[0] + " against " + game;
				}
			}
			org.slf4j.LoggerFactory.getLogger("sprezfarview").info("Far view: vanilla check, stride {}: {} of {} columns off, the worst by {} ({})", stride, off, n, worst, example);
		}
		// A wide scan for outliers: 64 x 64 columns 64 apart round (x, z), each against the game's.
		int n = 64, stride = 64, x0 = Math.floorDiv(x, 64) * 64 - n / 2 * stride, z0 = Math.floorDiv(z, 64) * 64 - n / 2 * stride;
		Sampling s = new Sampling();
		int[] g = grounds(s, x0, z0, n, stride);
		int big = 0, worst = 0, wx = 0, wz = 0;
		for (int j = 0; j < n; j++) {
			for (int i = 0; i < n; i++) {
				int cx = x0 + i * stride, cz = z0 + j * stride;
				int game = generator.getBaseHeight(cx, cz, Heightmap.Types.OCEAN_FLOOR_WG, level, random);
				int d = g[j * n + i] - game;
				if (Math.abs(d) > 8) {
					big++;
				}
				if (Math.abs(d) > Math.abs(worst)) {
					worst = d;
					wx = cx;
					wz = cz;
				}
			}
		}
		// The game's preliminary surface (its estimate, before caves and overhangs) against the ground.
		{
			int over = Integer.MIN_VALUE, under = Integer.MAX_VALUE;
			int[] hist = new int[8];
			for (int j = 0; j < n; j++) {
				for (int i = 0; i < n; i++) {
					int d = g[j * n + i] - s.preliminary(x0 + i * stride, z0 + j * stride);
					over = Math.max(over, d);
					under = Math.min(under, d);
					hist[Math.max(0, Math.min(7, (d + 64) / 16))]++;
				}
			}
			org.slf4j.LoggerFactory.getLogger("sprezfarview").info("Far view: vanilla check, ground less the preliminary surface: {} to {}; by 16s from -64: {}", under, over, java.util.Arrays.toString(hist));
		}
		StringBuilder profile = new StringBuilder();
		for (int k = height / CELL; k >= 0; k--) {
			profile.append(minY + k * CELL).append(':').append(String.format("%.3f", s.density(wx, minY + k * CELL, wz))).append(' ');
		}
		org.slf4j.LoggerFactory.getLogger("sprezfarview").info("Far view: vanilla check, scan of {} columns: {} off by more than 8, the worst by {} at {} {} (ours {}); its density down: {}", n * n, big, worst, wx, wz,
				g[((wz - z0) / stride) * n + (wx - x0) / stride], profile);
	}

	/**
	 * Time spent (ns, all threads): the grounds' density, the surface rules and biomes, the trees;
	 * and columns sampled. Then the grounds' time again in two parts, at strides wider than a noise
	 * cell (CELL_XZ) and at a cell or less, and the columns sampled at each.
	 */
	static final java.util.concurrent.atomic.AtomicLong groundNanos = new java.util.concurrent.atomic.AtomicLong(), rulesNanos = new java.util.concurrent.atomic.AtomicLong(),
			treeNanos = new java.util.concurrent.atomic.AtomicLong(), columns = new java.util.concurrent.atomic.AtomicLong(), wideNanos = new java.util.concurrent.atomic.AtomicLong(),
			nearNanos = new java.util.concurrent.atomic.AtomicLong(), wideColumns = new java.util.concurrent.atomic.AtomicLong(), nearColumns = new java.util.concurrent.atomic.AtomicLong();

	/** In a line: where the time went. */
	public static String timing() {
		long c = Math.max(1, columns.get());
		return String.format("ground %.1f s (%d columns a cell or less apart %.1f us each, %d wider %.1f us), rules and biomes %.1f s, trees %.1f s (thread time) for %d columns: %.1f us a column",
				groundNanos.get() / 1e9, nearColumns.get(), nearNanos.get() / 1e3 / Math.max(1, nearColumns.get()), wideColumns.get(), wideNanos.get() / 1e3 / Math.max(1, wideColumns.get()),
				rulesNanos.get() / 1e9, treeNanos.get() / 1e9, c, (groundNanos.get() + rulesNanos.get() + treeNanos.get()) / 1e3 / c);
	}

	@Override
	public String describe() {
		return "the game's own noise (" + biomes.size() + " biomes, sea level " + sea + ")";
	}

	/** States are numbered as the game numbers them (Block.getId); stone for a number it has none for. */
	@Override
	public BlockState state(int i) {
		BlockState s = Block.BLOCK_STATE_REGISTRY.byId(i);
		return s == null ? Blocks.STONE.defaultBlockState() : s;
	}

	@Override
	public int stateCount() {
		return Block.BLOCK_STATE_REGISTRY.size();
	}

	@Override
	public Biome biome(int i) {
		return biomes.get(i >= 0 && i < biomes.size() ? i : 0).value();
	}

	/** No structures shaping the ground (the game's beardifier, as for a chunk with none). */
	private static final DensityFunctions.BeardifierOrMarker NO_STRUCTURES = new DensityFunctions.BeardifierOrMarker() {
		@Override
		public double compute(DensityFunction.FunctionContext c) {
			return 0;
		}

		@Override
		public double minValue() {
			return 0;
		}

		@Override
		public double maxValue() {
			return 0;
		}
	};

	/**
	 * What a sampling needs at once (a thread's own, for one tile): the density and the climate as
	 * Columns rebuilds them, the game's NoiseChunk for its preliminary surface, the biomes asked.
	 */
	private final class Sampling {
		/** The final density, its parts that don't change with height asked once a column. */
		final DensityFunction density;
		/** The world's climate (temperature, humidity, ...) the biomes are picked by, likewise. */
		final Climate.Sampler climate;
		/**
		 * The game's own noise chunk (a cell of one, at the world's middle): its preliminary surface
		 * (the game's estimate of the ground) is asked for any column, as the surface rules ask it.
		 */
		final NoiseChunk noiseChunk;
		/** Where the density is asked (moved, not made anew). */
		final Point at = new Point();
		/** The biomes asked so far (by their quart: the game's biomes are 4 blocks a side). */
		final Long2ObjectOpenHashMap<Holder<Biome>> asked = new Long2ObjectOpenHashMap<>();

		Sampling() {
			Columns columns = new Columns();
			density = random.router().finalDensity().mapAll(columns);
			Climate.Sampler c = random.sampler();
			climate = new Climate.Sampler(c.temperature().mapAll(columns), c.humidity().mapAll(columns), c.continentalness().mapAll(columns), c.erosion().mapAll(columns),
					c.depth().mapAll(columns), c.weirdness().mapAll(columns), c.spawnTarget());
			noiseChunk = new NoiseChunk(1, random, 0, 0, noise, NO_STRUCTURES, settings, (x, y, z) -> water, Blender.empty());
		}

		/** The final density at block (x, y, z). */
		double density(int x, int y, int z) {
			return density.compute(at.set(x, y, z));
		}

		/** The game's preliminary surface at column (x, z) (its estimate of the ground, before caves and overhangs). */
		int preliminary(int x, int z) {
			return noiseChunk.preliminarySurfaceLevel(x, z);
		}

		/** The biome at block (x, y, z): the game is asked once a quart. */
		Holder<Biome> biome(int x, int y, int z) {
			int qx = QuartPos.fromBlock(x), qy = QuartPos.fromBlock(y), qz = QuartPos.fromBlock(z);
			long key = BlockPos.asLong(qx, qy, qz);
			Holder<Biome> b = asked.get(key);
			if (b == null) {
				b = biomeSource.getNoiseBiome(qx, qy, qz, climate);
				asked.put(key, b);
			}
			return b;
		}
	}

	/** A block the density is asked at, moved from one to the next. */
	private static final class Point implements DensityFunction.FunctionContext {
		int x, y, z;

		Point set(int x, int y, int z) {
			this.x = x;
			this.y = y;
			this.z = z;
			return this;
		}

		@Override
		public int blockX() {
			return x;
		}

		@Override
		public int blockY() {
			return y;
		}

		@Override
		public int blockZ() {
			return z;
		}
	}

	/**
	 * Rebuilds the game's density functions for asking a point at a time down columns. The game
	 * marks some parts for its chunk filler to cache: those that don't change with height
	 * (flat_cache, cache_2d) are asked here once a column (Column); the rest (kept per cell or
	 * interpolated across one, as the chunk filler goes) are asked straight, as the game asks
	 * them outside a chunk.
	 */
	private static final class Columns implements DensityFunction.Visitor {
		@Override
		public DensityFunction apply(DensityFunction f) {
			if (f instanceof DensityFunctions.MarkerOrMarked m) {
				// (By name: the marks' kinds are an enum javac won't let this package name in this version.)
				Object type = m.type();
				return switch (((Enum<?>) type).name()) {
					case "FlatCache" -> new Column(m.wrapped(), true);
					case "Cache2D" -> new Column(m.wrapped(), false);
					default -> m.wrapped();
				};
			}
			return f;
		}
	}

	/**
	 * A part of the density that doesn't change with height, asked once a column: the last
	 * column's value kept. Flat ones (the game's flat_cache) are asked where the game asks them, at
	 * y 0 on the corner of their quart (4 blocks a side).
	 */
	private static final class Column implements DensityFunction {
		final DensityFunction wrapped;
		final boolean flat;
		final Point at = new Point();
		int x = Integer.MIN_VALUE, z = Integer.MIN_VALUE;
		double value;

		Column(DensityFunction wrapped, boolean flat) {
			this.wrapped = wrapped;
			this.flat = flat;
		}

		@Override
		public double compute(FunctionContext c) {
			int bx = c.blockX(), bz = c.blockZ();
			if (flat) {
				bx = QuartPos.toBlock(QuartPos.fromBlock(bx));
				bz = QuartPos.toBlock(QuartPos.fromBlock(bz));
			}
			if (bx != x || bz != z) {
				value = wrapped.compute(flat ? at.set(bx, 0, bz) : c);
				x = bx;
				z = bz;
			}
			return value;
		}

		@Override
		public void fillArray(double[] out, ContextProvider p) {
			p.fillAllDirectly(out, this);
		}

		@Override
		public DensityFunction mapAll(Visitor v) {
			return v.apply(new Column(wrapped.mapAll(v), flat));
		}

		@Override
		public double minValue() {
			return wrapped.minValue();
		}

		@Override
		public double maxValue() {
			return wrapped.maxValue();
		}

		@Override
		public net.minecraft.util.KeyDispatchDataCodec<? extends DensityFunction> codec() {
			throw new UnsupportedOperationException("the far view's own, never saved");
		}
	}

	/**
	 * The chunk the surface rules are given, standing in for the one the game builds a surface in:
	 * its heights are those round the column the rules are at, sloping as its ground does. The
	 * rules read it only for that (their steep slopes: a rise of 4 or more across 2 blocks, north
	 * to south or east to west, where the game puts stone on a mountain's side).
	 */
	private static final class SlopeChunk extends ProtoChunk {
		/** The column the rules are at, its top (the water's, if under the sea), and its rise across 2 blocks east and south. */
		private int x, z, top, riseX, riseZ;

		SlopeChunk(ServerLevel level) {
			super(new ChunkPos(0, 0), UpgradeData.EMPTY, level, level.registryAccess().registryOrThrow(Registries.BIOME), null);
		}

		void at(int x, int z, int top, int riseX, int riseZ) {
			this.x = x;
			this.z = z;
			this.top = top;
			this.riseX = riseX;
			this.riseZ = riseZ;
		}

		/** The height at (lx, lz) in the chunk (the rules ask beside their column): the column's, sloped. */
		@Override
		public int getHeight(Heightmap.Types type, int lx, int lz) {
			return top + Math.round((lx - (x & 15)) * riseX / 2.0F) + Math.round((lz - (z & 15)) * riseZ / 2.0F);
		}
	}

	/** Blocks a side of the game's noise cells across (its density is interpolated between their corners, 4 by 8 by 4). */
	private static final int CELL_XZ = 4;

	/** How far under and over the game's preliminary surface a column's ground is first looked for (blocks: it is mostly 0 to 32 over it). */
	private static final int UNDER = 24, OVER = 56;

	/**
	 * Each column's ground: the y over its top solid block (n x n columns, stride apart from
	 * (x, z)). The density is sampled only at the game's noise cells' corners, and between them
	 * interpolated as the game interpolates it: down each column from the top, the top where it
	 * last turns solid. Only near the game's preliminary surface (its estimate of the ground),
	 * unless the ground turns out not to be there (then the rest of the column). Columns wider
	 * than a cell take the middle of five samples (their middle and corners, a cell's corner each):
	 * from one sample, a needle of a peak (the game's jagged peaks have them) stood as a tower a
	 * column wide.
	 */
	private int[] grounds(Sampling s, int x, int z, int n, int stride) {
		int[] out = new int[n * n];
		if (stride > CELL_XZ) {
			// Far apart: the middles, and the corners between them (each shared by four).
			int half = stride / 2;
			int[] middles = new int[n * n], corners = new int[(n + 1) * (n + 1)];
			// (Each looked for first near the one before it: the ground is mostly near its neighbour's.)
			int guess = Integer.MIN_VALUE;
			for (int j = 0; j < n; j++) {
				for (int i = 0; i < n; i++) {
					guess = middles[j * n + i] = column(s, x + i * stride, z + j * stride, i > 0 ? guess : j > 0 ? middles[(j - 1) * n] : Integer.MIN_VALUE);
				}
			}
			for (int j = 0; j <= n; j++) {
				for (int i = 0; i <= n; i++) {
					guess = corners[j * (n + 1) + i] = column(s, x - half + i * stride, z - half + j * stride, i > 0 ? guess : middles[Math.min(j, n - 1) * n]);
				}
			}
			int[] five = new int[5];
			for (int j = 0; j < n; j++) {
				for (int i = 0; i < n; i++) {
					five[0] = middles[j * n + i];
					five[1] = corners[j * (n + 1) + i];
					five[2] = corners[j * (n + 1) + i + 1];
					five[3] = corners[(j + 1) * (n + 1) + i];
					five[4] = corners[(j + 1) * (n + 1) + i + 1];
					java.util.Arrays.sort(five);
					out[j * n + i] = five[2];
				}
			}
			return out;
		}
		// Near together: the corners round them all, the columns between them interpolated.
		int cx0 = Math.floorDiv(x, CELL_XZ), cz0 = Math.floorDiv(z, CELL_XZ);
		int cx1 = Math.floorDiv(x + (n - 1) * stride, CELL_XZ) + 1, cz1 = Math.floorDiv(z + (n - 1) * stride, CELL_XZ) + 1;
		int ncx = cx1 - cx0 + 1, ncz = cz1 - cz0 + 1;
		// The window: round the preliminary surface of all of them.
		int lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
		for (int ci = 0; ci < ncz; ci++) {
			for (int ck = 0; ck < ncx; ck++) {
				int p = s.preliminary((cx0 + ck) * CELL_XZ, (cz0 + ci) * CELL_XZ);
				lowest = Math.min(lowest, p);
				highest = Math.max(highest, p);
			}
		}
		int lo = Math.max(minY, cellFloor(lowest - UNDER)), hi = Math.min(minY + height, cellFloor(highest + OVER) + CELL);
		if (!grid(s, x, z, n, stride, cx0, cz0, ncx, ncz, lo, hi, out)) {
			// Ground out of the window somewhere: the whole height.
			grid(s, x, z, n, stride, cx0, cz0, ncx, ncz, minY, minY + height, out);
		}
		return out;
	}

	/** y brought down to a cell's corner (they are every CELL blocks up from the world's lowest y). */
	private int cellFloor(int y) {
		return minY + Math.floorDiv(y - minY, CELL) * CELL;
	}

	/**
	 * The columns' ground from the corners from y lo to hi (cell corners, interpolated as the game
	 * does): false if any column's ground isn't between them (solid at the top, or air throughout
	 * and lo not the bottom).
	 */
	private boolean grid(Sampling s, int x, int z, int n, int stride, int cx0, int cz0, int ncx, int ncz, int lo, int hi, int[] out) {
		int ks = (hi - lo) / CELL;
		// The density at every corner, a column of corners at a time (so each column's flat parts are asked once).
		float[] d = new float[ncx * ncz * (ks + 1)];
		for (int ci = 0; ci < ncz; ci++) {
			for (int ck = 0; ck < ncx; ck++) {
				int bx = (cx0 + ck) * CELL_XZ, bz = (cz0 + ci) * CELL_XZ, o = (ci * ncx + ck) * (ks + 1);
				for (int k = 0; k <= ks; k++) {
					d[o + k] = (float) s.density(bx, lo + k * CELL, bz);
				}
			}
		}
		float[] column = new float[ks + 1];
		for (int j = 0; j < n; j++) {
			int bz = z + j * stride, ci = Math.floorDiv(bz, CELL_XZ) - cz0;
			float fz = Math.floorMod(bz, CELL_XZ) / (float) CELL_XZ;
			for (int i = 0; i < n; i++) {
				int bx = x + i * stride, ck = Math.floorDiv(bx, CELL_XZ) - cx0;
				float fx = Math.floorMod(bx, CELL_XZ) / (float) CELL_XZ;
				int o00 = (ci * ncx + ck) * (ks + 1), o10 = o00 + (ks + 1), o01 = o00 + ncx * (ks + 1), o11 = o01 + (ks + 1);
				for (int k = 0; k <= ks; k++) {
					float d00 = d[o00 + k], d10 = d[o10 + k], d01 = d[o01 + k], d11 = d[o11 + k];
					float d0 = d00 + (d10 - d00) * fx, d1 = d01 + (d11 - d01) * fx;
					column[k] = d0 + (d1 - d0) * fz;
				}
				int t = top(column, ks, lo);
				if (t == Integer.MAX_VALUE && hi < minY + height || t == Integer.MIN_VALUE && lo > minY) {
					return false;
				}
				out[j * n + i] = t == Integer.MAX_VALUE ? hi : t == Integer.MIN_VALUE ? minY : t;
			}
		}
		return true;
	}

	/**
	 * One column's ground at the cell corner nearest (x, z): near guess (a neighbour's ground), or
	 * with none near its preliminary surface; else the rest of its height.
	 */
	private int column(Sampling s, int x, int z, int guess) {
		int bx = Math.round(x / (float) CELL_XZ) * CELL_XZ, bz = Math.round(z / (float) CELL_XZ) * CELL_XZ;
		int lo, hi;
		if (guess != Integer.MIN_VALUE) {
			lo = Math.max(minY, cellFloor(guess - 40));
			hi = Math.min(minY + height, cellFloor(guess + 40) + CELL);
		} else {
			int p = s.preliminary(bx, bz);
			lo = Math.max(minY, cellFloor(p - UNDER));
			hi = Math.min(minY + height, cellFloor(p + OVER) + CELL);
		}
		int t = column(s, bx, bz, lo, hi);
		if (t == Integer.MAX_VALUE) {
			// Solid at the window's top: higher (a peak over its estimate).
			t = hi < minY + height ? column(s, bx, bz, hi, minY + height) : Integer.MAX_VALUE;
			return t == Integer.MAX_VALUE ? minY + height : t == Integer.MIN_VALUE ? hi : t;
		}
		if (t == Integer.MIN_VALUE) {
			// Air throughout: lower (a gorge, an overhang's underside).
			t = lo > minY ? column(s, bx, bz, minY, lo) : Integer.MIN_VALUE;
			return t == Integer.MAX_VALUE ? lo : t == Integer.MIN_VALUE ? minY : t;
		}
		return t;
	}

	/** Column (x, z)'s ground between y lo and hi (cell corners): MAX_VALUE if solid at hi, MIN_VALUE if air throughout. */
	private int column(Sampling s, int x, int z, int lo, int hi) {
		int ks = (hi - lo) / CELL;
		float[] column = new float[ks + 1];
		for (int k = 0; k <= ks; k++) {
			column[k] = (float) s.density(x, lo + k * CELL, z);
		}
		return top(column, ks, lo);
	}

	/**
	 * The y over the top solid block of a column of the density at the cells' corners (every CELL
	 * blocks up from lo): MAX_VALUE if solid at its top, MIN_VALUE if air throughout.
	 */
	private static int top(float[] column, int cells, int lo) {
		for (int k = cells; k >= 0; k--) {
			float d0 = column[k];
			if (d0 <= 0) {
				continue;
			}
			if (k == cells) {
				return Integer.MAX_VALUE;
			}
			float d1 = column[k + 1];
			// Solid while the density is over 0: the last solid block under where the line from one corner to the next crosses it.
			return lo + k * CELL + Math.max(1, (int) Math.ceil(CELL * d0 / (d0 - d1)));
		}
		return Integer.MIN_VALUE;
	}

	@Override
	public FarColumns lod(int x0, int z0, int n, int stride) {
		int half = stride / 2, sx = x0 + half, sz = z0 + half;
		int[] out = new int[n * n * W];
		List<int[]> runs = new ArrayList<>();
		int runCount = 0;
		Sampling s = new Sampling();
		long t0 = System.nanoTime();
		int[] ground = grounds(s, sx, sz, n, stride);
		long t1 = System.nanoTime();
		groundNanos.addAndGet(t1 - t0);
		(stride > CELL_XZ ? wideNanos : nearNanos).addAndGet(t1 - t0);
		(stride > CELL_XZ ? wideColumns : nearColumns).addAndGet((long) n * n);
		columns.addAndGet((long) n * n);
		int[] biome = new int[n * n];
		// The surface rules, column by column (as the game does over a chunk).
		SlopeChunk slopes = new SlopeChunk(level);
		SurfaceRules.Context rules = SurfaceRulesContextAccessor.create(surface, random, slopes, s.noiseChunk, p -> s.biome(p.getX(), p.getY(), p.getZ()), biomeRegistry, context);
		SurfaceRulesContextAccessor move = (SurfaceRulesContextAccessor) (Object) rules;
		SurfaceRules.SurfaceRule evaluator = rule.apply(rules);
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		for (int j = 0; j < n; j++) {
			for (int i = 0; i < n; i++) {
				int k = j * n + i, x = sx + i * stride, z = sz + j * stride;
				int g = ground[k];
				boolean wet = g < sea;
				Holder<Biome> b = s.biome(x, Math.max(g, sea), z);
				biome[k] = biomeIndex.getOrDefault(b, 0);
				// The surface's slope across 2 blocks, as the game measures it (its steep rocks), from the columns either side.
				int gx = slope(ground, n, i, j, 1, 0, stride), gz = slope(ground, n, i, j, 0, 1, stride);
				// (Under the sea the game's heights there are the water's top: never steep.)
				slopes.at(x, z, Math.max(g, sea), wet ? 0 : gx, wet ? 0 : gz);
				move.sprezfarview$updateXZ(x, z);
				int surfaceId = stone, soil = stone, deep = stone, soilDepth = 0;
				for (int d = 1; d <= SOIL_LOOK; d++) {
					int y = g - d;
					move.sprezfarview$updateY(d, y - minY + 1, wet ? sea : Integer.MIN_VALUE, x, y, z);
					BlockState st = evaluator.tryApply(x, y, z);
					int id = st == null ? stone : Block.getId(st);
					if (d == 1) {
						surfaceId = id;
					} else if (d == 2) {
						soil = id;
					}
					if (id == stone || st != null && !st.getFluidState().isEmpty()) {
						break;
					}
					deep = id;
					if (d > 1) {
						soilDepth++;
					}
				}
				if (soilDepth == 0) {
					soil = surfaceId;
				}
				int o = k * W;
				out[o] = g;
				out[o + 2] = wet ? sea : Integer.MIN_VALUE;
				Biome bv = b.value();
				boolean cold = bv.coldEnoughToSnow(at.set(x, Math.max(g, sea), z));
				out[o + 1] = !wet && cold && surfaceId != ice ? snow : -1;
				out[o + 3] = wet && cold ? 1 : 0;
				out[o + 4] = surfaceId;
				out[o + 5] = soil;
				// The rock a cliff shows: under its soil (the badlands' bands, else stone).
				out[o + 6] = deep != surfaceId && deep != soil ? deep : stone;
				out[o + 7] = soilDepth;
				out[o + 8] = biome[k];
				out[o + 9] = Integer.MIN_VALUE;
				out[o + 10] = Integer.MIN_VALUE;
				out[o + 11] = -1;
				out[o + 12] = -1;
				out[o + 13] = Integer.MIN_VALUE;
				out[o + 14] = 0;
				out[o + 15] = 0;
			}
		}
		long t2 = System.nanoTime();
		rulesNanos.addAndGet(t2 - t1);
		if (stride == 1) {
			runCount = VanillaTrees.blocks(out, n, x0, z0, ground, biome, kinds, sea, seed, runs);
		} else {
			VanillaTrees.crowns(out, n, sx, sz, stride, ground, biome, kinds, sea, seed);
		}
		treeNanos.addAndGet(System.nanoTime() - t2);
		int[] flatRuns = new int[3 * runCount];
		int r = 0;
		for (int[] run : runs) {
			flatRuns[r++] = run[0];
			flatRuns[r++] = run[1];
			flatRuns[r++] = run[2];
		}
		return new FarColumns(out, flatRuns);
	}

	/** The ground's rise across 2 blocks along (dx, dz) at column (i, j), from its neighbours a stride away (one side at the edge). */
	private static int slope(int[] ground, int n, int i, int j, int dx, int dz, int stride) {
		int i0 = Math.max(0, i - dx), j0 = Math.max(0, j - dz), i1 = Math.min(n - 1, i + dx), j1 = Math.min(n - 1, j + dz);
		int span = (i1 - i0) + (j1 - j0);
		if (span == 0) {
			return 0;
		}
		return Math.round((ground[j1 * n + i1] - ground[j0 * n + i0]) * 2.0F / (span * stride));
	}

	/**
	 * The stand-in trees (VanillaTrees.list), each on the ground of its sample: stride is taken to
	 * be the trees' grid's (4 blocks), as the far view asks.
	 */
	@Override
	public int[] trees(int x0, int z0, int n, int stride) {
		Sampling s = new Sampling();
		int half = stride / 2, sx = x0 + half, sz = z0 + half;
		int[] ground = grounds(s, sx, sz, n, stride);
		int[] biome = new int[n * n];
		for (int j = 0; j < n; j++) {
			for (int i = 0; i < n; i++) {
				int k = j * n + i;
				biome[k] = biomeIndex.getOrDefault(s.biome(sx + i * stride, Math.max(ground[k], sea), sz + j * stride), 0);
			}
		}
		return VanillaTrees.list(x0, z0, n, stride, ground, biome, kinds, sea, seed);
	}
}
