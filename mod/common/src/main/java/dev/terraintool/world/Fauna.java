package dev.terraintool.world;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.MobSpawnSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Each continent's own animals (its biome's {@code fauna}, terrain-core's {@code fauna.rs}):
 * spawn lists by category in place of vanilla's by biome. A continent's lists stand for its
 * animals of the land and water ({@link #OURS}); monsters, bats and glow squid stay vanilla's,
 * as does everything on the open sea and on continents whose biome has no fauna.
 *
 * <p>Natural spawning checks that what it picked is still in the list at the spot, so each
 * fauna's lists are built once and handed out again (by key: the continent's recipe and region).
 */
public final class Fauna {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");
	/** The categories a continent's fauna decides. */
	public static final Set<MobCategory> OURS = Set.of(MobCategory.CREATURE, MobCategory.WATER_CREATURE, MobCategory.WATER_AMBIENT, MobCategory.AXOLOTLS);
	/** Animals a fauna named that the game hasn't (their ids), so each is warned of once. */
	private static final Set<String> UNKNOWN = ConcurrentHashMap.newKeySet();

	/** The world whose generator is asked. */
	private final TerrainWorld world;
	/** Chunk (packed) to its fauna's key; -1 for vanilla's. */
	private final Map<Long, Long> keys = new ConcurrentHashMap<>();
	/** Each fauna's spawn lists by category, by its key: built once (see the class comment). */
	private final Map<Long, Map<MobCategory, WeightedRandomList<MobSpawnSettings.SpawnerData>>> lists = new ConcurrentHashMap<>();
	/** Each fauna's animals a player added (spawning anywhere at generation), by key. */
	private final Map<Long, Set<EntityType<?>>> anywhere = new ConcurrentHashMap<>();

	/** The fauna of one open world: nothing is asked of its generator until a spawn list is wanted. */
	Fauna(TerrainWorld world) {
		this.world = world;
	}

	/** Whether an animal at a block was added to its continent by its player (and spawns anywhere at generation). */
	public boolean anywhere(EntityType<?> type, BlockPos pos) {
		long key = key(pos);
		Set<EntityType<?>> s = key < 0 ? null : anywhere.get(key);
		return s != null && s.contains(type);
	}

	/** The spawn list for a category at a block, or empty where vanilla's holds. */
	public Optional<WeightedRandomList<MobSpawnSettings.SpawnerData>> at(MobCategory category, BlockPos pos) {
		if (!OURS.contains(category)) {
			return Optional.empty();
		}
		long key = key(pos);
		if (key < 0) {
			return Optional.empty();
		}
		Map<MobCategory, WeightedRandomList<MobSpawnSettings.SpawnerData>> byCategory = lists.get(key);
		return Optional.of(byCategory == null ? MobSpawnSettings.EMPTY_MOB_LIST : byCategory.getOrDefault(category, MobSpawnSettings.EMPTY_MOB_LIST));
	}

	/** The fauna key of a block's chunk (its lists loaded if new), -1 for vanilla's. */
	private long key(BlockPos pos) {
		long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
		Long key = keys.get(chunk);
		if (key == null) {
			key = load(pos.getX(), pos.getZ());
			if (keys.size() > 1 << 16) {
				keys.clear();
			}
			keys.put(chunk, key);
		}
		return key;
	}

	/** Asks the generator for the fauna at a block; builds its lists if they're new. */
	private long load(int x, int z) {
		JsonObject o = JsonParser.parseString(world.fauna(x, z)).getAsJsonObject();
		long key = o.get("key").getAsLong();
		if (key >= 0 && !lists.containsKey(key)) {
			Map<MobCategory, List<MobSpawnSettings.SpawnerData>> builders = new EnumMap<>(MobCategory.class);
			Set<EntityType<?>> added = new java.util.HashSet<>();
			for (JsonElement e : o.getAsJsonArray("spawns")) {
				JsonObject s = e.getAsJsonObject();
				String id = s.get("entity").getAsString();
				Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(id));
				MobCategory category = category(s.get("category").getAsString());
				if (type.isEmpty() || category == null) {
					if (UNKNOWN.add(id)) {
						LOGGER.warn("Fauna names an animal the game doesn't have: {} ({})", id, s.get("category").getAsString());
					}
					continue;
				}
				int min = s.get("min").getAsInt(), max = s.get("max").getAsInt();
				builders.computeIfAbsent(category, c -> new ArrayList<>())
						.add(new MobSpawnSettings.SpawnerData(type.get(), s.get("weight").getAsInt(), min, Math.max(min, max)));
				if (s.get("anywhere") != null && s.get("anywhere").getAsBoolean()) {
					added.add(type.get());
				}
			}
			Map<MobCategory, WeightedRandomList<MobSpawnSettings.SpawnerData>> built = new EnumMap<>(MobCategory.class);
			builders.forEach((c, b) -> built.put(c, WeightedRandomList.create(b)));
			lists.putIfAbsent(key, built);
			anywhere.putIfAbsent(key, Set.copyOf(added));
		}
		return key;
	}

	/** The game's mob category of this name ({@code creature}, {@code water_ambient}), or null. */
	private static MobCategory category(String name) {
		for (MobCategory c : MobCategory.values()) {
			if (c.getSerializedName().equals(name)) {
				return c;
			}
		}
		return null;
	}
}
