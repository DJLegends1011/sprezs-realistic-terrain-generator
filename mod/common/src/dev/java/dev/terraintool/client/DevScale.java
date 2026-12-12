package dev.terraintool.client;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Development only ({@link DevShots}: "SCALE x z half step"): the ground's height (the floor, under
 * any water) and the biome at the surface over a square of the open world, from its generator
 * alone (no chunks made), every {@code step} blocks within {@code half} of (x, z). Written to
 * {@code scale.bin} in the game directory (three ints: the points a side, the step and the sea
 * level; then per point a short height and a short biome index, rows north to south) with
 * {@code scale.txt} naming the biomes; then the game quits. For measuring how big a world's
 * biomes, lands and seas are.
 */
final class DevScale {
	private DevScale() {
	}

	/**
	 * Measures the square reaching {@code half} blocks each way from (cx, cz), a point every
	 * {@code step} blocks, and writes the two files: in {@code scale.bin} the ints n (points a side),
	 * step and the sea level, then the points. A point's biome is read at the ground, or at sea level
	 * where the ground is under it, and is -1 if it is none of the generator's. Run on the server's
	 * thread, the rows sampled in parallel; the client is told to quit when it is done.
	 */
	static void run(MinecraftServer server, int cx, int cz, int half, int step) {
		ServerLevel level = server.overworld();
		var source = level.getChunkSource();
		var generator = source.getGenerator();
		var random = source.randomState();
		var biomes = generator.getBiomeSource();
		int n = 2 * half / step, sea = generator.getSeaLevel();
		short[] height = new short[n * n], biome = new short[n * n];
		Map<Holder<Biome>, Integer> index = new HashMap<>();
		List<String> names = new ArrayList<>();
		for (Holder<Biome> b : biomes.possibleBiomes()) {
			index.put(b, names.size());
			names.add(b.unwrapKey().map(k -> k.identifier().getPath()).orElse("?"));
		}
		long t0 = System.nanoTime();
		IntStream.range(0, n).parallel().forEach(j -> {
			// A row's own sampling context (the far view's VanillaSource reads biomes the same way).
			var pool = random.acquireDensityBufferPool();
			try {
				var context = SamplerContext.builder().setUserFields(ContextMap.builder().set(Beardifier.CONTEXT_KEY, Beardifier.EMPTY).build()).useBufferArena(pool)
						.enableCaches().build();
				BiomeResolver resolver = biomes.createResolver(random.createClimateSampler(context));
				int z = cz - half + j * step;
				for (int i = 0; i < n; i++) {
					int x = cx - half + i * step;
					int floor = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random);
					int y = Math.max(floor, sea);
					Holder<Biome> b = resolver.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
					height[j * n + i] = (short) floor;
					biome[j * n + i] = (short) (int) index.getOrDefault(b, -1);
				}
			} finally {
				random.releaseDensityBufferPool(pool);
			}
		});
		Path dir = server.getServerDirectory();
		try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(dir.resolve("scale.bin")))) {
			out.writeInt(n);
			out.writeInt(step);
			out.writeInt(sea);
			for (int k = 0; k < n * n; k++) {
				out.writeShort(height[k]);
				out.writeShort(biome[k]);
			}
			Files.write(dir.resolve("scale.txt"), names);
		} catch (IOException e) {
			System.out.println("DEVSCALE failed: " + e);
		}
		System.out.printf("DEVSCALE %d x %d points, %d blocks apart, round %d %d, in %.1f s%n", n, n, step, cx, cz, (System.nanoTime() - t0) / 1e9);
		Minecraft.getInstance().execute(Minecraft.getInstance()::stop);
	}
}
