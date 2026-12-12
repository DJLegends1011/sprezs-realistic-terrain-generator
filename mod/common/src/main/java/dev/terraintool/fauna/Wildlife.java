package dev.terraintool.fauna;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.terraintool.platform.Platform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Ocelot;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.PolarBear;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The mod's own animals (the catalogue's {@code new} ones, {@code fauna/fauna.json}, copied into
 * the jar as {@code assets/terraintool/fauna.json}): each a species on a vanilla mob's body (a
 * bear on the polar bear's, a boar on the pig's, a lynx on the ocelot's...) with its own coat,
 * size, health and drops, a deer, or an animal on a body plan of its own (fauna/bodies.json:
 * crocodilians, apes, pinnipeds, waders, elephants). They spawn where their continent's fauna
 * says (see {@code world.Fauna}): on any firm ground in daylight, near water for the
 * crocodilians, pinnipeds and waders, in it for the water creatures (sea otters, manatees).
 */
public final class Wildlife {
	/**
	 * One of the mod's animals, as the catalogue gives it.
	 *
	 * <ul>
	 * <li>{@code id}: its id in the catalogue, and its entity type's ({@code terraintool:<id>}).
	 * <li>{@code base}: the body it is on: a vanilla animal's ({@code polar_bear}, {@code pig},
	 * {@code ocelot}, {@code wolf}, {@code goat}, {@code cow}, {@code chicken}), {@code deer}, or a
	 * body plan's name ({@code crocodilian}, {@code ape} and the others).
	 * <li>{@code scale}: its size, as a multiple of that body's.
	 * <li>{@code health}: its full health, in points.
	 * <li>{@code model}: which of vanilla's variants of the body's model it is drawn with
	 * ({@code cold}, {@code warm} or {@code temperate}: pigs, cattle and fowl have them); "" where
	 * the catalogue names none.
	 * <li>{@code antlers}: a deer's kind of antlers ({@code red}, {@code white_tailed},
	 * {@code moose}, {@code reindeer}, {@code roe}); "" for any other animal.
	 * <li>{@code show}: what it has beyond its body's plain form: a body plan's optional parts
	 * ({@code tusks}, {@code tail}, {@code crook}), a cow's {@code hump}, a snake's {@code venom}.
	 * </ul>
	 */
	public record Species(String id, String name, String base, float scale, float health, String model, String antlers, List<String> show,
			EntityType<? extends Mob> type) {
		/** Its coat's texture: {@code textures/entity/fauna/<id>.png}, its young's {@code <id>_baby.png}. */
		public ResourceLocation texture(boolean baby) {
			return ResourceLocation.fromNamespaceAndPath("terraintool", "textures/entity/fauna/" + id + (baby ? "_baby" : "") + ".png");
		}
	}

	/** Every animal registered, by its catalogue id, in the catalogue's order. */
	public static final Map<String, Species> SPECIES = new LinkedHashMap<>();
	/** Each species' calls: ambient, hurt, death. */
	private static final String[] VOICE = {"ambient", "hurt", "death"};
	/** The sound events of each species' calls, in {@link #VOICE}'s order. */
	private static final Map<EntityType<?>, SoundEvent[]> VOICES = new java.util.HashMap<>();
	/** The spawn eggs, for the creative menu. */
	public static final List<Item> EGGS = new ArrayList<>();

	/** An animal's own call (0 ambient, 1 hurt, 2 death), or null if it isn't one of the mod's. */
	public static SoundEvent sound(net.minecraft.world.entity.Entity animal, int which) {
		SoundEvent[] v = VOICES.get(animal.getType());
		return v == null ? null : v[which];
	}

	private Wildlife() {
	}

	/**
	 * An animal found inside the smooth ground as it is loaded (spawned as the land was made,
	 * where the layers' collision wasn't known yet, it may stand a little under the surface where
	 * the ground rises: then it can't move) is set on the surface, up to two and a half blocks up.
	 */
	public static void outOfTheGround(net.minecraft.world.entity.Entity entity, ServerLevel level) {
		if (!(entity instanceof Mob) || dev.terraintool.block.SmoothGround.legacyPaths || level.noCollision(entity, entity.getBoundingBox().deflate(1.0E-3))) {
			return;
		}
		BlockPos feet = entity.blockPosition();
		if (!dev.terraintool.block.SmoothGround.smooth(level.getBlockState(feet)) && !dev.terraintool.block.SmoothGround.smooth(level.getBlockState(feet.below()))) {
			return;
		}
		for (int k = 1; k <= 40; k++) {
			double up = k / 16.0;
			if (level.noCollision(entity, entity.getBoundingBox().move(0, up, 0).deflate(1.0E-3))) {
				entity.setPos(entity.getX(), entity.getY() + up, entity.getZ());
				return;
			}
		}
	}

	/**
	 * Registers every animal the catalogue marks as built: its entity type (on the body its
	 * {@code base} names), its three sounds and its spawn egg. One whose base isn't known here is
	 * left out.
	 */
	public static void register() {
		for (JsonObject a : catalogue()) {
			if (!a.has("built") || !a.get("built").getAsBoolean()) {
				continue;
			}
			String id = a.get("id").getAsString();
			String base = a.get("base").getAsString();
			float scale = a.get("scale").getAsFloat();
			float health = a.get("health").getAsFloat();
			String model = a.has("model") ? a.get("model").getAsString() : "";
			String antlers = a.has("antlers") ? a.get("antlers").getAsString() : "";
			List<String> show = new ArrayList<>();
			if (a.has("show")) {
				a.getAsJsonArray("show").forEach(e -> show.add(e.getAsString()));
			}
			boolean water = a.get("category").getAsString().equals("water_creature");
			boolean nearWater = base.equals("crocodilian") || base.equals("pinniped") || base.equals("wader") || base.equals("beaver");
			ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("terraintool", id));
			EntityType<? extends Mob> type = switch (base) {
				case "polar_bear" -> build(key, WildBear::new, 1.4f, 1.4f, scale, () -> PolarBear.createAttributes().add(Attributes.MAX_HEALTH, health));
				case "pig" -> build(key, WildPig::new, 0.9f, 0.9f, scale, () -> Pig.createAttributes().add(Attributes.MAX_HEALTH, health));
				case "ocelot" -> build(key, WildCat::new, 0.6f, 0.7f, scale, () -> Ocelot.createAttributes().add(Attributes.MAX_HEALTH, health));
				case "wolf" -> build(key, WildDog::new, 0.6f, 0.85f, scale, () -> Wolf.createAttributes().add(Attributes.MAX_HEALTH, health));
				case "goat" -> build(key, WildGoat::new, 0.9f, 1.3f, scale, () -> Goat.createAttributes().add(Attributes.MAX_HEALTH, health));
				case "cow" -> build(key, WildCattle::new, 0.9f, 1.4f, scale, () -> Cow.createAttributes().add(Attributes.MAX_HEALTH, health));
				case "chicken" -> build(key, WildFowl::new, 0.4f, 0.7f, scale, () -> Chicken.createAttributes().add(Attributes.MAX_HEALTH, health));
				case "deer" -> build(key, Deer::new, 0.9f, 1.6f, scale, () -> Deer.createAttributes().add(Attributes.MAX_HEALTH, health));
				case "crocodilian" -> plan(key, base, 1.0f, 0.55f, scale, health, water, nearWater);
				case "ape" -> plan(key, base, 0.8f, 1.1f, scale, health, water, nearWater);
				case "pinniped" -> plan(key, base, 0.8f, 0.6f, scale, health, water, nearWater);
				case "wader" -> plan(key, base, 0.5f, 1.4f, scale, health, water, nearWater);
				case "elephant" -> plan(key, base, 1.4f, 1.7f, scale, health, water, nearWater);
				case "shark" -> plan(key, base, 1.0f, 0.7f, scale, health, water, nearWater);
				case "ray" -> plan(key, base, 1.0f, 0.3f, scale, health, water, nearWater);
				case "snake" -> plan(key, base, 0.6f, 0.3f, scale, health, water, nearWater);
				case "lizard" -> plan(key, base, 0.5f, 0.35f, scale, health, water, nearWater);
				case "beaver" -> plan(key, base, 0.7f, 0.6f, scale, health, water, nearWater);
				case "raptor" -> plan(key, base, 0.7f, 0.6f, scale, health, water, nearWater);
				case "songbird" -> plan(key, base, 0.4f, 0.4f, scale, health, water, nearWater);
				default -> null;
			};
			if (type == null) {
				continue;
			}
			SPECIES.put(id, new Species(id, a.get("name").getAsString(), base, scale, health, model, antlers, List.copyOf(show), type));
			// Its sounds (assets' sounds.json: its body's calls at its own pitch) and its spawn egg.
			SoundEvent[] voice = new SoundEvent[3];
			for (int k = 0; k < 3; k++) {
				ResourceLocation sid = ResourceLocation.fromNamespaceAndPath("terraintool", "entity." + id + "." + VOICE[k]);
				voice[k] = Registry.register(BuiltInRegistries.SOUND_EVENT, sid, SoundEvent.createVariableRangeEvent(sid));
			}
			VOICES.put(type, voice);
			// White on white: 1.21.1 tints an egg's two layers by its colours, and the mod's eggs
			// have textures of their own (textures/item/<id>_spawn_egg.png), drawn as they are.
			ResourceLocation egg = ResourceLocation.fromNamespaceAndPath("terraintool", id + "_spawn_egg");
			EGGS.add(Registry.register(BuiltInRegistries.ITEM, egg, new SpawnEggItem(type, 0xFFFFFF, 0xFFFFFF, new Item.Properties())));
		}
	}

	/** The species of a type of the mod's animals, if it is one. */
	public static Species of(EntityType<?> type) {
		for (Species s : SPECIES.values()) {
			if (s.type() == type) {
				return s;
			}
		}
		return null;
	}

	/**
	 * An animal on a vanilla mob's body, registered; its attributes and where it spawns go to the
	 * loader ({@link Platform}), which registers them at its time.
	 */
	/**
	 * An animal on a vanilla mob's body, or a deer: a land creature whose box is the body's
	 * ({@code w} wide, {@code h} high, in blocks) times the species' {@code scale}, spawning on firm
	 * ground in daylight.
	 */
	private static <T extends Mob> EntityType<T> build(ResourceKey<EntityType<?>> key, EntityType.EntityFactory<T> factory, float w, float h, float scale,
			Supplier<AttributeSupplier.Builder> attributes) {
		EntityType<T> type = Registry.register(BuiltInRegistries.ENTITY_TYPE, key, EntityType.Builder.of(factory, MobCategory.CREATURE)
				.sized(w * scale, h * scale)
				.clientTrackingRange(10)
				.build(key.location().toString()));
		Platform.get().attributes(type, attributes);
		Platform.get().spawnPlacement(type, SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Wildlife::checkSpawn);
		return type;
	}

	/** An animal on a body plan of its own: on the land (near water, if it lives by it) or in the water. Registered as {@link #build}. */
	private static EntityType<PlanAnimal> plan(ResourceKey<EntityType<?>> key, String base, float w, float h, float scale, float health, boolean water,
			boolean nearWater) {
		EntityType<PlanAnimal> type = Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
				EntityType.Builder.of(PlanAnimal::new, water ? MobCategory.WATER_CREATURE : MobCategory.CREATURE)
						.sized(w * scale, h * scale)
						.clientTrackingRange(10)
						.build(key.location().toString()));
		Platform.get().attributes(type, () -> PlanAnimal.createAttributes(base, health));
		Platform.get().spawnPlacement(type, water ? SpawnPlacementTypes.IN_WATER : SpawnPlacementTypes.ON_GROUND,
				water ? Heightmap.Types.OCEAN_FLOOR : Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
				water ? Wildlife::checkWaterSpawn : nearWater ? Wildlife::checkShoreSpawn : Wildlife::checkSpawn);
		return type;
	}

	/** In water with water under it too: two blocks of it at the least. */
	public static <T extends Mob> boolean checkWaterSpawn(EntityType<T> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource random) {
		return level.getFluidState(pos).is(FluidTags.WATER) && level.getFluidState(pos.below()).is(FluidTags.WATER);
	}

	/**
	 * Firm ground in daylight, with water within six blocks: while the world generates, within its
	 * own chunk (a generating chunk's neighbours aren't to be read).
	 */
	public static <T extends Mob> boolean checkShoreSpawn(EntityType<T> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource random) {
		if (!checkSpawn(type, level, reason, pos, random)) {
			return false;
		}
		int x0 = pos.getX() - 6, x1 = pos.getX() + 6, z0 = pos.getZ() - 6, z1 = pos.getZ() + 6;
		if (level instanceof WorldGenRegion) {
			int cx = pos.getX() & ~15, cz = pos.getZ() & ~15;
			x0 = Math.max(x0, cx);
			x1 = Math.min(x1, cx + 15);
			z0 = Math.max(z0, cz);
			z1 = Math.min(z1, cz + 15);
		}
		for (BlockPos p : BlockPos.betweenClosed(x0, pos.getY() - 2, z0, x1, pos.getY() + 1, z1)) {
			if (level.getFluidState(p).is(FluidTags.WATER)) {
				return true;
			}
		}
		return false;
	}

	/** Any firm ground under it (not leaves, water or air) in daylight. */
	public static <T extends Mob> boolean checkSpawn(EntityType<T> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource random) {
		BlockState below = level.getBlockState(pos.below());
		return !below.isAir() && below.getFluidState().isEmpty() && !below.is(BlockTags.LEAVES) && level.getRawBrightness(pos, 0) > 8;
	}

	/** A young one of the parent's own kind. */
	@SuppressWarnings("unchecked")
	static <T extends AgeableMob> T offspring(AgeableMob parent, ServerLevel level) {
		return (T) parent.getType().create(level);
	}

	/** The catalogue's entries, read from the jar; none if the file isn't in it. */
	private static List<JsonObject> catalogue() {
		List<JsonObject> out = new ArrayList<>();
		try (InputStream in = Wildlife.class.getResourceAsStream("/assets/terraintool/fauna.json")) {
			if (in == null) {
				return out;
			}
			for (JsonElement e : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray()) {
				out.add(e.getAsJsonObject());
			}
		} catch (java.io.IOException e) {
			throw new IllegalStateException("can't read the fauna catalogue", e);
		}
		return out;
	}
}
