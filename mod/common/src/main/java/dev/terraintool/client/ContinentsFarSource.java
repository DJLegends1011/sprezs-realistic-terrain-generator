package dev.terraintool.client;

import dev.terraintool.world.ContinentsBiomeSource;
import dev.terraintool.world.TerrainWorld;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;
import net.sprezmods.farview.api.FarSourceProvider;

/**
 * The far view's ground in a world of continents, for Sprez's Far View where that mod is installed
 * (on Fabric its entrypoint sprezfarview, on NeoForge a service, META-INF/services): the
 * generator's own far ground and trees, as Distant Horizons is fed. The only class of SRTG's that
 * refers to Far View's, which are absent without it: only Far View loads this one.
 */
public final class ContinentsFarSource implements FarSourceProvider {
	@Override
	public FarSource sourceFor(ServerLevel level) {
		TerrainWorld world = TerrainWorld.current();
		if (world != null && level.getChunkSource().getGenerator().getBiomeSource() instanceof ContinentsBiomeSource biomes) {
			return new Continents(world, biomes);
		}
		return null;
	}

	/** The far ground of the world open, as its generator has it, with the level's biomes. */
	private record Continents(TerrainWorld world, ContinentsBiomeSource biomes) implements FarSource {
		@Override
		public FarColumns lod(int x0, int z0, int n, int stride) {
			dev.terraintool.world.FarColumns c = world.lod(x0, z0, n, stride);
			return new FarColumns(c.columns(), c.runs());
		}

		@Override
		public int[] trees(int x0, int z0, int n, int stride) {
			return world.trees(x0, z0, n, stride);
		}

		@Override
		public BlockState state(int i) {
			return world.state(i);
		}

		@Override
		public int stateCount() {
			return world.stateCount();
		}

		@Override
		public Biome biome(int i) {
			return biomes.holder(Math.max(0, i)).value();
		}

		@Override
		public String describe() {
			return "the world of continents";
		}
	}
}
