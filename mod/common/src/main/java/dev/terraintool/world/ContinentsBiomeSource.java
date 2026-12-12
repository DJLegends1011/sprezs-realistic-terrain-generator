package dev.terraintool.world;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;

/**
 * The world of continents' biomes: the vanilla biome the generator gives each column (by its
 * climate, ground and water), one per 4 × 4 columns as vanilla stores them; underground, in
 * worlds from mod 0.26, the caves' own where they have one (lush caves, dripstone caves, the
 * deep dark), by 4 × 4 × 4 blocks. Vanilla biomes drive grass and foliage colour, water colour,
 * weather, mob spawning and where vanilla's structures may stand.
 */
public class ContinentsBiomeSource extends BiomeSource {
	/**
	 * As a world's dimension keeps it (type {@code terraintool:continents}): nothing of its own is
	 * written, and reading it takes only the game's biomes.
	 */
	public static final Codec<ContinentsBiomeSource> CODEC = RecordCodecBuilder.create(
			i -> i.group(RegistryOps.retrieveGetter(Registries.BIOME)).apply(i, i.stable(ContinentsBiomeSource::new)));

	/** The game's biomes, to look the generator's up in by id. */
	private final HolderGetter<Biome> getter;
	/** The generator's biomes by index (as {@code TerrainWorld.biomes} names them). */
	private volatile List<Holder<Biome>> holders;
	/**
	 * Plains: what stands for a biome the game hasn't, an index the generator hasn't, and every biome
	 * before a world is open.
	 */
	private final Holder<Biome> fallback;

	/** {@code getter}: the game's biomes (the codec hands them over as a world's dimensions are read). */
	public ContinentsBiomeSource(HolderGetter<Biome> getter) {
		this.getter = getter;
		this.fallback = getter.getOrThrow(Biomes.PLAINS);
	}

	/** The holders for the generator's biome names, looked up once. */
	List<Holder<Biome>> holders() {
		List<Holder<Biome>> h = holders;
		if (h == null) {
			h = new ArrayList<>();
			try {
				Native lib = Native.get();
				for (int i = 0; i < lib.biomeCount(); i++) {
					ResourceKey<Biome> key = ResourceKey.create(Registries.BIOME, new ResourceLocation(lib.biomeName(i)));
					h.add(getter.get(key).<Holder<Biome>>map(r -> r).orElse(fallback));
				}
			} catch (RuntimeException e) {
				h.add(fallback);
			}
			holders = h;
		}
		return h;
	}

	/** The biome of a generator's biome index (plains if it hasn't one). */
	public Holder<Biome> holder(int index) {
		List<Holder<Biome>> h = holders();
		return index >= 0 && index < h.size() ? h.get(index) : fallback;
	}

	/** The last chunk's biomes looked up on a thread (structure checks ask for a chunk's often). */
	private static final ThreadLocal<Last> LAST = ThreadLocal.withInitial(Last::new);

	/** One thread's last chunk: its world, its place and its biomes ({@link TerrainWorld#biomes3d}). */
	private static final class Last {
		TerrainWorld world;
		int cx = Integer.MIN_VALUE, cz;
		byte[] biomes;

		/** Chunk (cx, cz)'s biomes: asked of the generator only if it isn't the chunk (and world) held. */
		byte[] biomes(TerrainWorld w, int cx, int cz) {
			if (w != world || cx != this.cx || cz != this.cz) {
				biomes = w.biomes3d(cx, cz);
				world = w;
				this.cx = cx;
				this.cz = cz;
			}
			return biomes;
		}
	}

	@Override
	protected Codec<? extends BiomeSource> codec() {
		return CODEC;
	}

	/** Every biome the generator can hand out, whichever of them this world's continents have. */
	@Override
	protected Stream<Holder<Biome>> collectPossibleBiomes() {
		return holders().stream().distinct();
	}

	/**
	 * Biomes outside chunk generation (commands, maps): from the world open in the generator, or
	 * plains before one is. Chunks get theirs from {@link ContinentsChunkGenerator#createBiomes}.
	 */
	@Override
	public Holder<Biome> getNoiseBiome(int qx, int qy, int qz, Climate.Sampler sampler) {
		TerrainWorld w = TerrainWorld.current();
		if (w == null) {
			return fallback;
		}
		byte[] b = LAST.get().biomes(w, qx >> 2, qz >> 2);
		int layers = b.length / 16;
		return holder(b[dev.terraintool.util.Java17.clamp(qy - (w.minY >> 2), 0, layers - 1) * 16 + (qz & 3) * 4 + (qx & 3)]);
	}
}
