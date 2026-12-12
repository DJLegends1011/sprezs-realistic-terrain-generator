package dev.terraintool.fauna;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.control.SmoothSwimmingLookControl;
import net.minecraft.world.entity.ai.control.SmoothSwimmingMoveControl;
import java.util.EnumSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomFlyingGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.ai.goal.TryFindWaterGoal;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.navigation.WaterBoundPathNavigation;
import net.minecraft.world.entity.animal.AbstractFish;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowParentGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.RandomSwimmingGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.AmphibiousPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;

/**
 * The mod's animals on bodies of their own (fauna/bodies.json): crocodiles and alligators,
 * apes and monkeys, seals and their kin, wading birds and elephants. Their ways follow their
 * body plan:
 *
 * <ul>
 * <li><b>crocodilian:</b> amphibious, breathes underwater, bites players who come within four
 * blocks and anything that hurts it;
 * <li><b>ape:</b> troops; gorillas defend themselves, monkeys flee;
 * <li><b>pinniped:</b> amphibious, swims fast and long; walruses defend themselves;
 * <li><b>wader:</b> wades in shallow water without floating, flees;
 * <li><b>elephant:</b> herds, fights back when hurt, hard to push;
 * <li><b>shark, ray:</b> live in the water and only there (out of it they suffocate), swimming as
 * dolphins do; sharks hunt fish and bite back when hurt, rays glide and flee;
 * <li><b>snake:</b> bites players who come within two and a half blocks (the venomous ones, with
 * {@code venom} in their catalogue entry's {@code show}, poison them);
 * <li><b>lizard:</b> quick, runs from people;
 * <li><b>beaver:</b> amphibious, flees;
 * <li><b>raptor:</b> flies; soars in wide circles high over the land, and hunts small animals
 * (see {@link Hunting});
 * <li><b>songbird:</b> flies, flitting about near the ground, and keeps away from people.
 * </ul>
 */
public class PlanAnimal extends Animal {
	/** Each body plan's food ({@link #food}), made once. */
	private static final Map<String, Ingredient> FOODS = new ConcurrentHashMap<>();

	/**
	 * The entity type says which species it is ({@link Wildlife#of}), and so its body plan: the
	 * birds and the water creatures are given their ways of moving here.
	 */
	public PlanAnimal(EntityType<? extends PlanAnimal> type, Level level) {
		super(type, level);
		if (flies()) {
			moveControl = new FlyingMoveControl(this, 10, false);
		}
		if (aquatic()) {
			moveControl = new SmoothSwimmingMoveControl(this, 85, 10, 0.02F, 0.1F, true);
			lookControl = new SmoothSwimmingLookControl(this, 10);
			setPathfindingMalus(BlockPathTypes.WATER, 0.0F);
		}
	}

	/** Its species, by its entity type; null if the type isn't one of the mod's. */
	private Wildlife.Species species() {
		return Wildlife.of(getType());
	}

	/** Its body plan ("crocodilian", "ape" and so on), or "" without a species. */
	private String plan() {
		Wildlife.Species s = species();
		return s == null ? "" : s.base();
	}

	/**
	 * A species' attributes: its {@code health}, and its speed, bite and the rest by body plan.
	 * Where a plan has big and small species (gorillas and monkeys, walruses and seals), the big
	 * ones, told by their health, hit harder.
	 */
	public static AttributeSupplier.Builder createAttributes(String plan, float health) {
		AttributeSupplier.Builder b = Mob.createMobAttributes().add(Attributes.MAX_HEALTH, health).add(Attributes.ATTACK_DAMAGE, 2.0);
		return switch (plan) {
			case "crocodilian" -> b.add(Attributes.MOVEMENT_SPEED, 0.18).add(Attributes.ATTACK_DAMAGE, 6.0).add(Attributes.ARMOR, 4.0).add(Attributes.FOLLOW_RANGE, 12.0);
			case "ape" -> b.add(Attributes.MOVEMENT_SPEED, 0.27).add(Attributes.ATTACK_DAMAGE, health > 20 ? 8.0 : 2.0);
			case "pinniped" -> b.add(Attributes.MOVEMENT_SPEED, 0.15).add(Attributes.ATTACK_DAMAGE, health > 20 ? 6.0 : 2.0);
			case "wader" -> b.add(Attributes.MOVEMENT_SPEED, 0.22);
			case "elephant" -> b.add(Attributes.MOVEMENT_SPEED, 0.2).add(Attributes.ATTACK_DAMAGE, 10.0).add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
					.add(Attributes.ATTACK_KNOCKBACK, 1.5);
			case "shark" -> b.add(Attributes.MOVEMENT_SPEED, 1.1).add(Attributes.ATTACK_DAMAGE, health > 30 ? 8.0 : 5.0).add(Attributes.FOLLOW_RANGE, 16.0);
			case "ray" -> b.add(Attributes.MOVEMENT_SPEED, 0.8);
			case "snake" -> b.add(Attributes.MOVEMENT_SPEED, 0.2).add(Attributes.ATTACK_DAMAGE, health > 12 ? 4.0 : 2.0).add(Attributes.FOLLOW_RANGE, 6.0);
			case "lizard" -> b.add(Attributes.MOVEMENT_SPEED, 0.32);
			case "beaver" -> b.add(Attributes.MOVEMENT_SPEED, 0.2);
			case "raptor" -> b.add(Attributes.MOVEMENT_SPEED, 0.2).add(Attributes.FLYING_SPEED, 0.7).add(Attributes.ATTACK_DAMAGE, 4.0).add(Attributes.FOLLOW_RANGE, 32.0);
			case "songbird" -> b.add(Attributes.MOVEMENT_SPEED, 0.2).add(Attributes.FLYING_SPEED, 0.5);
			default -> b.add(Attributes.MOVEMENT_SPEED, 0.25);
		};
	}

	/** At home on land and in water: crocodilians, pinnipeds and beavers. */
	private boolean amphibious() {
		return plan().equals("crocodilian") || plan().equals("pinniped") || plan().equals("beaver");
	}

	/** A bird: flies. */
	boolean flies() {
		return plan().equals("raptor") || plan().equals("songbird");
	}

	/** Lives in the water and only there. */
	private boolean aquatic() {
		return plan().equals("shark") || plan().equals("ray");
	}

	/** Its bite poisons: its catalogue entry's {@code show} has {@code venom}. */
	private boolean venomous() {
		Wildlife.Species s = species();
		return s != null && s.show().contains("venom");
	}

	/**
	 * Defends itself when hurt: every crocodilian, elephant, snake and shark, and of the others
	 * those with more than 20 health (gorillas, walruses, manatees), never a ray.
	 */
	private boolean fierce() {
		Wildlife.Species s = species();
		return s != null && (s.base().equals("crocodilian") || s.base().equals("elephant") || s.base().equals("snake") || s.base().equals("shark")
				|| s.health() > 20 && !s.base().equals("ray"));
	}

	/**
	 * Finds its way as its plan moves: in water alone (sharks, rays), through the air (the birds),
	 * over land and through water (the amphibious), or as any land animal.
	 */
	@Override
	protected PathNavigation createNavigation(Level level) {
		Wildlife.Species s = Wildlife.of(getType());
		if (s != null && (s.base().equals("shark") || s.base().equals("ray"))) {
			return new WaterBoundPathNavigation(this, level);
		}
		if (s != null && (s.base().equals("raptor") || s.base().equals("songbird"))) {
			FlyingPathNavigation nav = new FlyingPathNavigation(this, level);
			nav.setCanOpenDoors(false);
			nav.setCanFloat(true);
			return nav;
		}
		if (s != null && (s.base().equals("crocodilian") || s.base().equals("pinniped") || s.base().equals("beaver"))) {
			AmphibiousPathNavigation nav = new AmphibiousPathNavigation(this, level);
			nav.setCanFloat(false);
			return nav;
		}
		return super.createNavigation(level);
	}

	/** Its ways, by body plan (the class comment lists them). */
	@Override
	protected void registerGoals() {
		String plan = plan();
		if (aquatic()) {
			goalSelector.addGoal(0, new TryFindWaterGoal(this));
			if (plan.equals("shark")) {
				goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.2, true));
				targetSelector.addGoal(1, new HurtByTargetGoal(this));
				targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, AbstractFish.class, 100, true, false, null));
			} else {
				goalSelector.addGoal(1, new PanicGoal(this, 1.5));
			}
			goalSelector.addGoal(4, new RandomSwimmingGoal(this, 1.0, 10));
			goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 6.0F));
			return;
		}
		if (flies()) {
			goalSelector.addGoal(0, new FloatGoal(this));
			if (plan.equals("raptor")) {
				goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.4, true));
				targetSelector.addGoal(1, new HurtByTargetGoal(this));
				targetSelector.addGoal(2, Hunting.hunt(this));
				goalSelector.addGoal(5, new SoarGoal(this));
			} else {
				goalSelector.addGoal(1, new PanicGoal(this, 1.4));
				goalSelector.addGoal(2, new AvoidEntityGoal<>(this, Player.class, 8.0F, 1.2, 1.5));
				goalSelector.addGoal(2, Hunting.flee(this));
			}
			goalSelector.addGoal(3, new BreedGoal(this, 1.0));
			goalSelector.addGoal(6, new WaterAvoidingRandomFlyingGoal(this, 1.0));
			goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 8.0F));
			return;
		}
		if (!amphibious()) {
			goalSelector.addGoal(0, new FloatGoal(this));
		}
		if (fierce()) {
			goalSelector.addGoal(1, new MeleeAttackGoal(this, plan.equals("crocodilian") ? 1.5 : 1.25, true));
			targetSelector.addGoal(1, new HurtByTargetGoal(this));
		} else {
			goalSelector.addGoal(1, new PanicGoal(this, 1.7));
		}
		if (plan.equals("crocodilian")) {
			targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false,
					(LivingEntity target) -> distanceToSqr(target) < 16.0));
			targetSelector.addGoal(3, Hunting.hunt(this));
		} else if (plan.equals("snake")) {
			// Strikes at whoever steps too close.
			targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false,
					(LivingEntity target) -> distanceToSqr(target) < 6.25));
		} else if (!fierce()) {
			goalSelector.addGoal(1, Hunting.flee(this));
		}
		if (plan.equals("lizard")) {
			goalSelector.addGoal(2, new AvoidEntityGoal<>(this, Player.class, 6.0F, 1.3, 1.8));
		}
		goalSelector.addGoal(3, new BreedGoal(this, 1.0));
		goalSelector.addGoal(4, new TemptGoal(this, 1.1, food(), false));
		goalSelector.addGoal(5, new FollowParentGoal(this, 1.1));
		if (amphibious()) {
			goalSelector.addGoal(6, new RandomSwimmingGoal(this, 1.0, 20));
			goalSelector.addGoal(7, new RandomStrollGoal(this, 0.8));
		} else if (plan.equals("wader")) {
			goalSelector.addGoal(6, new RandomStrollGoal(this, 0.8));
		} else {
			goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.8));
		}
		goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 8.0F));
		goalSelector.addGoal(9, new RandomLookAroundGoal(this));
	}

	/** What it is fed to breed, by body plan. */
	@Override
	public boolean isFood(ItemStack stack) {
		return food().test(stack);
	}

	/** What it eats, is tempted with and is bred with (1.20.1's tempting takes an ingredient). */
	private Ingredient food() {
		return FOODS.computeIfAbsent(plan(), plan -> switch (plan) {
			case "crocodilian" -> Ingredient.of(Items.BEEF, Items.CHICKEN, Items.COD, Items.SALMON);
			case "ape" -> Ingredient.of(Items.APPLE, Items.MELON_SLICE, Items.SWEET_BERRIES);
			case "pinniped", "wader" -> Ingredient.of(Items.COD, Items.SALMON);
			case "elephant" -> Ingredient.of(Items.WHEAT, Items.HAY_BLOCK, Items.APPLE);
			case "shark", "ray" -> Ingredient.of(Items.COD, Items.SALMON, Items.TROPICAL_FISH);
			case "snake", "lizard" -> Ingredient.of(Items.SPIDER_EYE);
			case "beaver" -> Ingredient.of(Items.STICK);
			case "raptor" -> Ingredient.of(Items.RABBIT, Items.CHICKEN, Items.COD);
			case "songbird" -> Ingredient.of(Items.WHEAT_SEEDS, Items.SWEET_BERRIES);
			default -> Ingredient.of(Items.WHEAT);
		});
	}

	@Override
	public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob mate) {
		return Wildlife.offspring(this, level);
	}

	/**
	 * The amphibious and the water creatures breathe underwater: their air doesn't run down there.
	 * (As in the 1.21.1 port, whose canBreatheUnderwater is final, asking an entity tag; this is what it decides.)
	 */
	/** The amphibious and the water creatures don't drown. */
	@Override
	protected int decreaseAirSupply(int air) {
		return amphibious() || aquatic() ? air : super.decreaseAirSupply(air);
	}

	/** The water creatures swim as dolphins do. (1.20.1 moves in water within travel, as its dolphin does.) */
	@Override
	public void travel(Vec3 input) {
		if (!aquatic() || !isControlledByLocalInstance() || !isInWater()) {
			super.travel(input);
			return;
		}
		moveRelative(getSpeed(), input);
		move(MoverType.SELF, getDeltaMovement());
		setDeltaMovement(getDeltaMovement().scale(0.9));
		if (getTarget() == null) {
			setDeltaMovement(getDeltaMovement().add(0.0, -0.005, 0.0));
		}
	}

	/** Out of the water the water creatures run out of air and suffocate, as fish do. */
	@Override
	public void baseTick() {
		int air = getAirSupply();
		super.baseTick();
		if (aquatic() && level() instanceof ServerLevel level) {
			if (isAlive() && !isInWater()) {
				setAirSupply(air - 1);
				if (getAirSupply() <= -20) {
					setAirSupply(0);
					hurt(damageSources().drown(), 2.0F);
				}
			} else {
				setAirSupply(300);
			}
		}
	}

	/** Birds come down without harm. */
	@Override
	public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
		return !flies() && super.causeFallDamage(fallDistance, multiplier, source);
	}

	/**
	 * A raptor soaring: wide circles high over where it started (18 to 33 blocks over the ground
	 * there, or over the bird itself if it is higher), for half a minute to over a minute at a time.
	 */
	static final class SoarGoal extends Goal {
		private final PlanAnimal bird;
		/**
		 * The circle: its centre (cx, cz), height y and radius r in blocks, and the angle (radians)
		 * round it that the bird is being sent to.
		 */
		private double cx, cz, y, r, angle;
		/** Ticks of soaring left. */
		private int left;

		/** Takes over the bird's movement while it soars. */
		SoarGoal(PlanAnimal bird) {
			this.bird = bird;
			setFlags(EnumSet.of(Goal.Flag.MOVE));
		}

		/** Starts at random (one chance in 120 each time it is asked), when the bird is after nothing. */
		@Override
		public boolean canUse() {
			return bird.getTarget() == null && bird.getRandom().nextInt(120) == 0;
		}

		/** Ends when its time is up, or as soon as the bird has something to chase. */
		@Override
		public boolean canContinueToUse() {
			return left > 0 && bird.getTarget() == null;
		}

		/**
		 * Picks the circle (centred where the bird is, 10 to 23 blocks in radius), its height over the
		 * higher of the bird and the ground under it, and how long the soaring lasts.
		 */
		@Override
		public void start() {
			cx = bird.getX();
			cz = bird.getZ();
			r = 10 + bird.getRandom().nextInt(14);
			int ground = bird.level().getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(cx), (int) Math.floor(cz));
			y = Math.max(ground, bird.getY()) + 18 + bird.getRandom().nextInt(16);
			angle = Math.atan2(bird.getZ() - cz, bird.getX() - cx);
			left = 600 + bird.getRandom().nextInt(900);
		}

		/** Sends the bird on round the circle, the point it flies toward moving 0.6 blocks a tick. */
		@Override
		public void tick() {
			left--;
			angle += 0.6 / r;
			bird.getMoveControl().setWantedPosition(cx + r * Math.cos(angle), y, cz + r * Math.sin(angle), 1.0);
		}
	}

	/** A venomous snake's bite poisons. */
	@Override
	public boolean doHurtTarget(Entity target) {
		boolean hit = super.doHurtTarget(target);
		if (hit && venomous() && target instanceof LivingEntity living) {
			living.addEffect(new MobEffectInstance(MobEffects.POISON, 100, 0), this);
		}
		return hit;
	}

	/**
	 * The call that stands in by body plan where a species has none of its own: now and then a hiss
	 * for a snake, a parrot's for the birds, and for the rest none.
	 */
	private SoundEvent getAmbientSoundOf() {
		return switch (plan()) {
			case "snake" -> random.nextInt(3) == 0 ? SoundEvents.CAT_HISS : null;
			case "raptor", "songbird" -> SoundEvents.PARROT_AMBIENT;
			default -> super.getAmbientSound();
		};
	}

	/** Swims as fast as it walks (the amphibious ones). */
	@Override
	protected float getWaterSlowDown() {
		return amphibious() ? 0.95F : super.getWaterSlowDown();
	}

	/** Wading birds stand in water up to their bellies without floating. */
	@Override
	public double getFluidJumpThreshold() {
		return plan().equals("wader") ? getEyeHeight() * 0.8 : super.getFluidJumpThreshold();
	}

	/** Currents don't carry the amphibious along. */
	@Override
	public boolean isPushedByFluid() {
		return !amphibious() && super.isPushedByFluid();
	}

	/** The vanilla animal's cry that stands in by body plan where a species has none of its own. */
	private SoundEvent getHurtSoundOf(DamageSource source) {
		return switch (plan()) {
			case "crocodilian" -> SoundEvents.TURTLE_HURT;
			case "ape" -> SoundEvents.PANDA_HURT;
			case "wader" -> SoundEvents.PARROT_HURT;
			case "elephant" -> SoundEvents.RAVAGER_HURT;
			case "shark", "ray" -> SoundEvents.COD_HURT;
			case "snake" -> SoundEvents.CAT_HISS;
			case "lizard" -> SoundEvents.SILVERFISH_HURT;
			case "beaver" -> SoundEvents.RABBIT_HURT;
			case "raptor", "songbird" -> SoundEvents.PARROT_HURT;
			default -> SoundEvents.DOLPHIN_HURT;
		};
	}

	/** The death cry that stands in, likewise. */
	private SoundEvent getDeathSoundOf() {
		return switch (plan()) {
			case "crocodilian" -> SoundEvents.TURTLE_DEATH;
			case "ape" -> SoundEvents.PANDA_DEATH;
			case "wader" -> SoundEvents.PARROT_DEATH;
			case "elephant" -> SoundEvents.RAVAGER_DEATH;
			case "shark", "ray" -> SoundEvents.COD_DEATH;
			case "snake", "lizard" -> SoundEvents.SILVERFISH_DEATH;
			case "beaver" -> SoundEvents.RABBIT_DEATH;
			case "raptor", "songbird" -> SoundEvents.PARROT_DEATH;
			default -> SoundEvents.DOLPHIN_DEATH;
		};
	}

	/** Its species' own calls (see {@link Wildlife#sound}). */
	@Override
	protected SoundEvent getAmbientSound() {
		SoundEvent own = Wildlife.sound(this, 0);
		return own != null ? own : getAmbientSoundOf();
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
