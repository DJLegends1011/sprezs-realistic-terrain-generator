package dev.terraintool.fauna;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowParentGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;

/**
 * A deer (red deer, elk, moose, reindeer and the rest; see {@link Wildlife}): grazes and
 * wanders in herds, shies from players who don't creep up on it (sneaking), and flees when hurt.
 * Stags carry antlers, half of those born or met; reindeer cows do too.
 */
public class Deer extends Animal {
	/** Whether this deer carries antlers: kept in step with clients, which draw them. */
	private static final EntityDataAccessor<Boolean> ANTLERS = SynchedEntityData.defineId(Deer.class, EntityDataSerializers.BOOLEAN);
	/** What it eats, is tempted with and is bred with. */
	private static final Ingredient FOOD = Ingredient.of(Items.WHEAT, Items.APPLE);

	/** The entity type says which species it is ({@link Wildlife#of}). */
	public Deer(EntityType<? extends Deer> type, Level level) {
		super(type, level);
	}

	/** What every deer has (12 health, speed 0.25); each species is then given its own health. */
	public static AttributeSupplier.Builder createAttributes() {
		return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 12.0).add(Attributes.MOVEMENT_SPEED, 0.25);
	}

	@Override
	protected void defineSynchedData() {
		super.defineSynchedData();
		entityData.define(ANTLERS, false);
	}

	/** Whether this deer carries antlers: decided when it spawns or is born, and saved with it. */
	public boolean hasAntlers() {
		return entityData.get(ANTLERS);
	}

	@Override
	protected void registerGoals() {
		goalSelector.addGoal(0, new FloatGoal(this));
		goalSelector.addGoal(1, new PanicGoal(this, 2.0));
		goalSelector.addGoal(2, new AvoidEntityGoal<>(this, Player.class, 10.0F, 1.4, 1.9,
				e -> !e.isDiscrete() && EntitySelector.NO_CREATIVE_OR_SPECTATOR.test(e)));
		goalSelector.addGoal(2, Hunting.flee(this));
		goalSelector.addGoal(3, new BreedGoal(this, 1.0));
		goalSelector.addGoal(4, new TemptGoal(this, 1.1, FOOD, true));
		goalSelector.addGoal(5, new FollowParentGoal(this, 1.15));
		goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.9));
		goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 8.0F));
		goalSelector.addGoal(8, new RandomLookAroundGoal(this));
	}

	@Override
	public boolean isFood(ItemStack stack) {
		return FOOD.test(stack);
	}

	/** A young one of its own species, a stag or not by the toss of a coin ({@link #antlered}). */
	@Override
	public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob mate) {
		Deer young = Wildlife.offspring(this, level);
		if (young != null) {
			young.entityData.set(ANTLERS, antlered(level.getRandom().nextBoolean()));
		}
		return young;
	}

	/** A deer that spawns is a stag or not by the toss of a coin ({@link #antlered}). */
	@Override
	public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, SpawnGroupData group,
			CompoundTag tag) {
		entityData.set(ANTLERS, antlered(level.getRandom().nextBoolean()));
		return super.finalizeSpawn(level, difficulty, reason, group, tag);
	}

	/** Whether a deer of this kind with this sex carries antlers: stags, and reindeer cows. */
	private boolean antlered(boolean stag) {
		Wildlife.Species s = Wildlife.of(getType());
		return stag || s != null && s.antlers().equals("reindeer");
	}

	@Override
	public void addAdditionalSaveData(CompoundTag out) {
		super.addAdditionalSaveData(out);
		out.putBoolean("Antlers", hasAntlers());
	}

	@Override
	public void readAdditionalSaveData(CompoundTag in) {
		super.readAdditionalSaveData(in);
		entityData.set(ANTLERS, in.getBoolean("Antlers"));
	}

	/** A goat's cry, for a deer whose species has no call of its own. */
	private SoundEvent getHurtSoundOf(DamageSource source) {
		return SoundEvents.GOAT_HURT;
	}

	/** A goat's, likewise. */
	private SoundEvent getDeathSoundOf() {
		return SoundEvents.GOAT_DEATH;
	}

	/** Deer call at six tenths of an animal's usual volume. */
	@Override
	protected float getSoundVolume() {
		return 0.6F;
	}

	/** Its species' own calls (see {@link Wildlife#sound}). */
	@Override
	protected SoundEvent getAmbientSound() {
		SoundEvent own = Wildlife.sound(this, 0);
		return own != null ? own : super.getAmbientSound();
	}

	@Override
	protected SoundEvent getHurtSound(DamageSource source) {
		SoundEvent own = Wildlife.sound(this, 1);
		return own != null ? own : getHurtSoundOf(source);
	}

	@Override
	protected SoundEvent getDeathSound() {
		SoundEvent own = Wildlife.sound(this, 2);
		return own != null ? own : getDeathSoundOf();
	}
}
