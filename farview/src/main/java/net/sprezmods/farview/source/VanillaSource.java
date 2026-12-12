package net.sprezmods.farview.source;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.densityfunction.DensityBufferPool;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySamplerSet;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.MaterialSystem;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;
import net.sprezmods.farview.mixin.MaterialRuleContextAccessor;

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
 */
public final class VanillaSource implements FarSource {
	/**
	 * Ints a column takes; and how tall the game's noise cells are (blocks): the density is read at
	 * their corners down a column.
	 */
	private static final int W = FarColumns.INTS, CELL = 8;
	/** How deep a column's surface rules are asked (its top, its soil, then the rock under). */
	private static final int SOIL_LOOK = 10;

	/** The generator's settings: its noise, its surface rules, its default block. */
	private final NoiseGeneratorSettings settings;
	/** The world's noise as the server holds it: a sampling borrows its samplers and buffers (Sampling). */
	private final RandomState random;
	/** The final density, the function the game fills a chunk from: solid where it is over 0. */
	private final DensityFunction density;
	/** The world's surface rules: what a column's top, soil and rock are. */
	private final MaterialRule rule;
	/**
	 * The game's surface system for the world (its surface noises, the badlands' bands): the rules'
	 * context is made from it, and it has the preliminary surface (the game's estimate of the ground).
	 */
	private final MaterialSystem materials;
	/** Where the world's biomes come from. */
	private final BiomeSource biomeSource;
	/** Every biome the world can have. */
	private final Set<Holder<Biome>> possible;
	/** Those biomes by number (a column's {@link FarColumns#BIOME}). */
	private final List<Holder<Biome>> biomes = new ArrayList<>();
	/** Each biome's number. */
	private final Map<Holder<Biome>, Integer> biomeIndex = new HashMap<>();
	/** Each biome's stand-in trees, by its number. */
	private final VanillaTrees.Kind[] kinds;
	/** The generator's lowest y, its height and its sea level, as the surface rules ask for them. */
	private final WorldGenerationContext context;
	/** The lowest y the noise fills, how many blocks high it is, and the sea's level. */
	private final int minY, height, sea;
	/** The world's seed: the stand-in trees' places come from it. */
	private final long seed;
	/** The numbers (Block.getId) of the generator's default block, a layer of snow, and ice. */
	private final int stone, snow, ice;

	/** level's noise, as generator makes its chunks from it: nothing is sampled until ground is asked for. */
	VanillaSource(ServerLevel level, NoiseBasedChunkGenerator generator) {
		settings = generator.generatorSettings().value();
		random = level.getChunkSource().randomState();
		density = settings.noiseRouter().finalDensity();
		rule = settings.materialRule().value();
		materials = random.surfaceSystem();
		biomeSource = generator.getBiomeSource();
		possible = biomeSource.possibleBiomes();
		for (Holder<Biome> b : possible) {
			biomeIndex.put(b, biomes.size());
			biomes.add(b);
		}
		kinds = new VanillaTrees.Kind[biomes.size()];
		for (int i = 0; i < kinds.length; i++) {
			kinds[i] = VanillaTrees.kind(biomes.get(i));
		}
		var noise = settings.noiseSettings().clampToHeightAccessor(level);
		minY = noise.minY();
		height = noise.height();
		sea = generator.getSeaLevel();
		context = new WorldGenerationContext(generator, level);
		seed = level.getSeed();
		stone = Block.getId(settings.defaultBlock());
		snow = Block.getId(Blocks.SNOW.defaultBlockState());
		ice = Block.getId(Blocks.ICE.defaultBlockState());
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
				int[] g;
				try (Sampling s = new Sampling()) {
					g = grounds(s, bx, bz, 2, stride);
				}
				int cx = stride > CELL_XZ ? Math.round(bx / (float) CELL_XZ) * CELL_XZ : bx, cz = stride > CELL_XZ ? Math.round(bz / (float) CELL_XZ) * CELL_XZ : bz;
				int game = generator.getBaseHeight(cx, cz, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, random);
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
		int[] g;
		try (Sampling s = new Sampling()) {
			g = grounds(s, x0, z0, n, stride);
		}
		int big = 0, worst = 0, wx = 0, wz = 0;
		for (int j = 0; j < n; j++) {
			for (int i = 0; i < n; i++) {
				int cx = x0 + i * stride, cz = z0 + j * stride;
				int game = generator.getBaseHeight(cx, cz, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, random);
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
			try (Sampling s = new Sampling()) {
				var pre = s.samplers.get(materials.preliminarySurfaceFunction());
				for (int j = 0; j < n; j++) {
					for (int i = 0; i < n; i++) {
						int cx = x0 + i * stride, cz = z0 + j * stride;
						float p;
						try (ScopedDensityBuffer b = pre.sampleVolume(new DensityVolume(1, 1, 1, cx, 0, cz))) {
							p = b.get(0);
						}
						int d = g[j * n + i] - (int) Math.floor(p);
						over = Math.max(over, d);
						under = Math.min(under, d);
						hist[Math.clamp((d + 64) / 16, 0, 7)]++;
					}
				}
			}
			org.slf4j.LoggerFactory.getLogger("sprezfarview").info("Far view: vanilla check, ground less the preliminary surface: {} to {}; by 16s from -64: {}", under, over, java.util.Arrays.toString(hist));
		}
		// Columns standing far over all their neighbours (spires), against the game's.
		StringBuilder spires = new StringBuilder();
		int found = 0;
		for (int j = 1; j < n - 1 && found < 6; j++) {
			for (int i = 1; i < n - 1 && found < 6; i++) {
				int h = g[j * n + i], most = Integer.MIN_VALUE;
				for (int dj = -1; dj <= 1; dj++) {
					for (int di = -1; di <= 1; di++) {
						if (di != 0 || dj != 0) {
							most = Math.max(most, g[(j + dj) * n + i + di]);
						}
					}
				}
				if (h - most > 30) {
					int cx = x0 + i * stride, cz = z0 + j * stride;
					int game = generator.getBaseHeight(cx, cz, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, random);
					int near = generator.getBaseHeight(cx + 8, cz, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level, random);
					spires.append(cx).append(' ').append(cz).append(": ours ").append(h).append(", the game's ").append(game).append(" (8 east ").append(near).append(", neighbours to ").append(most).append("); ");
					found++;
				}
			}
		}
		org.slf4j.LoggerFactory.getLogger("sprezfarview").info("Far view: vanilla check, spires: {}", spires);
		StringBuilder profile = new StringBuilder();
		try (Sampling s = new Sampling()) {
			int cells = height / CELL;
			DensityVolume v = new DensityVolume(1, cells + 1, 1, wx, minY, wz, 1, CELL, 1);
			try (ScopedDensityBuffer b = s.samplers.get(density).sampleVolume(v)) {
				for (int k = cells; k >= 0; k--) {
					profile.append(minY + k * CELL).append(':').append(String.format("%.3f", b.get(k))).append(' ');
				}
			}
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

	/** What a sampling needs at once (a thread's own): the density's samplers, the biomes' resolver. */
	private final class Sampling implements AutoCloseable {
		/** The density's buffers, borrowed from the world's noise and given back on close. */
		final DensityBufferPool pool = random.acquireDensityBufferPool();
		/** Its context: no structures shaping the ground (an empty Beardifier), pool's buffers, caches on. */
		final SamplerContext samplerContext = SamplerContext.builder()
				.setUserFields(ContextMap.builder().set(Beardifier.CONTEXT_KEY, Beardifier.EMPTY).build())
				.useBufferArena(pool)
				.enableCaches()
				.build();
		/** The density functions' samplers in that context. */
		final DensitySamplerSet samplers = random.samplersWithContext(samplerContext);
		/** The biome at a quart, from the world's climate sampled in that context. */
		final BiomeResolver biomes = biomeSource.createResolver(random.createClimateSampler(samplerContext));

		/** The biomes asked so far (by their quart: the game's biomes are 4 blocks a side). */
		final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Holder<Biome>> asked = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();

		/** The biome at block (x, y, z): the game is asked once a quart. */
		Holder<Biome> biome(int x, int y, int z) {
			int qx = QuartPos.fromBlock(x), qy = QuartPos.fromBlock(y), qz = QuartPos.fromBlock(z);
			long key = BlockPos.asLong(qx, qy, qz);
			Holder<Biome> b = asked.get(key);
			if (b == null) {
				b = biomes.getNoiseBiome(qx, qy, qz);
				asked.put(key, b);
			}
			return b;
		}

		@Override
		public void close() {
			random.releaseDensityBufferPool(pool);
		}
	}

	/** Blocks a side of the game's noise cells across (its density is interpolated between their corners, 4 by 8 by 4). */
	private static final int CELL_XZ = 4;

	/** How far under and over the game's preliminary surface a column's ground is first looked for (blocks: it is mostly 0 to 32 over it). */
	private static final int UNDER = 24, OVER = 56;

	/**
	 * Each column's ground: the y over its top solid block (n x n columns, stride apart from
	 * (x, z)). The density is sampled only at the game's noise cells' corners, where its own
	 * sampler reads it straight (asked between them, it fills a buffer of every block the volume
	 * spans: a tile a few kilometres wide ran out of memory), and between them interpolated as the
	 * game interpolates it: down each column from the top, the top where it last turns solid. Only
	 * near the game's preliminary surface (its estimate of the ground, a value a column), unless
	 * the ground turns out not to be there (then the rest of the column). Columns wider than a cell
	 * take the middle of five samples (their middle and corners, a cell's corner each): from one
	 * sample, a needle of a peak (the game's jagged peaks have them) stood as a tower a column wide.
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
		DensityVolume flat = new DensityVolume(ncx, 1, ncz, cx0 * CELL_XZ, 0, cz0 * CELL_XZ, CELL_XZ, 1, CELL_XZ);
		try (ScopedDensityBuffer b = s.samplers.get(materials.preliminarySurfaceFunction()).sampleVolume(flat)) {
			for (int k = 0; k < ncx * ncz; k++) {
				int p = (int) Math.floor(b.get(k));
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
		DensityVolume v = new DensityVolume(ncx, ks + 1, ncz, cx0 * CELL_XZ, lo, cz0 * CELL_XZ, CELL_XZ, CELL, CELL_XZ);
		float[] column = new float[ks + 1];
		try (ScopedDensityBuffer b = s.samplers.get(density).sampleVolume(v)) {
			for (int j = 0; j < n; j++) {
				int bz = z + j * stride, ci = Math.floorDiv(bz, CELL_XZ) - cz0;
				float fz = Math.floorMod(bz, CELL_XZ) / (float) CELL_XZ;
				for (int i = 0; i < n; i++) {
					int bx = x + i * stride, ck = Math.floorDiv(bx, CELL_XZ) - cx0;
					float fx = Math.floorMod(bx, CELL_XZ) / (float) CELL_XZ;
					for (int k = 0; k <= ks; k++) {
						float d00 = b.get(v.indexUnchecked(ck, k, ci)), d10 = b.get(v.indexUnchecked(ck + 1, k, ci));
						float d01 = b.get(v.indexUnchecked(ck, k, ci + 1)), d11 = b.get(v.indexUnchecked(ck + 1, k, ci + 1));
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
			int p;
			try (ScopedDensityBuffer b = s.samplers.get(materials.preliminarySurfaceFunction()).sampleVolume(new DensityVolume(1, 1, 1, bx, 0, bz))) {
				p = (int) Math.floor(b.get(0));
			}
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
		try (ScopedDensityBuffer b = s.samplers.get(density).sampleVolume(new DensityVolume(1, ks + 1, 1, x, lo, z, 1, CELL, 1))) {
			for (int k = 0; k <= ks; k++) {
				column[k] = b.get(k);
			}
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
		try (Sampling s = new Sampling()) {
			long t0 = System.nanoTime();
			int[] ground = grounds(s, sx, sz, n, stride);
			long t1 = System.nanoTime();
			groundNanos.addAndGet(t1 - t0);
			(stride > CELL_XZ ? wideNanos : nearNanos).addAndGet(t1 - t0);
			(stride > CELL_XZ ? wideColumns : nearColumns).addAndGet((long) n * n);
			columns.addAndGet((long) n * n);
			int[] biome = new int[n * n];
			// The surface rules, column by column (as the game does over a chunk).
			// (A volume of one column: what the rules would fill ahead over a wider one is asked a column at a time.)
			DensityVolume flat = new DensityVolume(1, 1, 1, sx, 0, sz);
			MaterialRuleContext rules = MaterialRuleContextAccessor.create(materials, random, flat, s.samplers, p -> s.biome(p.getX(), p.getY(), p.getZ()), context, possible);
			MaterialRuleContextAccessor move = (MaterialRuleContextAccessor) (Object) rules;
			RuleEvaluator evaluator = rule.compile(rules);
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
					move.sprezfarview$updateXZ(x, z, gx, gz);
					int surface = stone, soil = stone, deep = stone, soilDepth = 0;
					for (int d = 1; d <= SOIL_LOOK; d++) {
						int y = g - d;
						move.sprezfarview$updateY(d, y - minY + 1, wet ? sea : Integer.MIN_VALUE, y);
						BlockState st = evaluator.tryApply(x, y, z);
						int id = st == null ? stone : Block.getId(st);
						if (d == 1) {
							surface = id;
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
						soil = surface;
					}
					int o = k * W;
					out[o] = g;
					out[o + 2] = wet ? sea : Integer.MIN_VALUE;
					Biome bv = b.value();
					boolean cold = bv.coldEnoughToSnow(at.set(x, Math.max(g, sea), z), sea);
					out[o + 1] = !wet && cold && surface != ice ? snow : -1;
					out[o + 3] = wet && cold ? 1 : 0;
					out[o + 4] = surface;
					out[o + 5] = soil;
					// The rock a cliff shows: under its soil (the badlands' bands, else stone).
					out[o + 6] = deep != surface && deep != soil ? deep : stone;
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
		}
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
		try (Sampling s = new Sampling()) {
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
}
