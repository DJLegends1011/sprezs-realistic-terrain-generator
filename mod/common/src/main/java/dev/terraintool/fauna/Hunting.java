package dev.terraintool.fauna;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Wolf;

/**
 * Predators and their prey. The wild cats, the wild dogs (and vanilla's wolves), the crocodilians
 * and the birds of prey hunt now and then: every few minutes one looks for an animal smaller than itself
 * (a cat or a crocodile one up to half again its size, a dog one smaller than itself, any young
 * one), not another hunter, not a tame, named or leashed one, and not one near a person (the
 * wild keep away from people), and chases it down. The herds and flocks run from them.
 */
public final class Hunting {
	/** Ticks between one hunt and the next for each hunter. */
	private static final int REST = 3000;
	/** The game time (ticks) each hunter last set off after prey; a hunter that is gone drops out by itself. */
	private static final Map<Entity, Long> LAST_HUNT = Collections.synchronizedMap(new WeakHashMap<>());

	private Hunting() {
	}

	/** Whether an animal hunts. */
	public static boolean predator(Entity e) {
		if (e instanceof WildCat || e instanceof WildDog || e instanceof Wolf) {
			return !(e instanceof TamableAnimal t && t.isTame());
		}
		Wildlife.Species s = e instanceof PlanAnimal ? Wildlife.of(e.getType()) : null;
		return s != null && (s.base().equals("crocodilian") || s.base().equals("raptor"));
	}

	/** An animal's size: the volume of its box (width × width × height, in blocks). */
	private static double size(Entity e) {
		return e.getBbWidth() * e.getBbWidth() * e.getBbHeight();
	}

	/** Whether a hunter would take an animal. */
	static boolean prey(Mob hunter, LivingEntity t, ServerLevel level) {
		if (hunter instanceof TamableAnimal own && own.isTame() || !(t instanceof Animal a) || !a.isAlive() || predator(t) || t.getType() == hunter.getType() || a.isLeashed() || a.hasCustomName()
				|| t instanceof TamableAnimal tame && tame.isTame()) {
			return false;
		}
		double most = hunter instanceof WildDog || hunter instanceof Wolf ? 1.0 : 1.5;
		if (!a.isBaby() && size(t) > most * size(hunter)) {
			return false;
		}
		return level.getNearestPlayer(t, 12.0) == null;
	}

	/** A hunter's search for prey, once it has rested from its last hunt. */
	public static NearestAttackableTargetGoal<Animal> hunt(Mob hunter) {
		return new Hunt(hunter);
	}

	/**
	 * The goal hunt() makes. A named class rather than an anonymous one: javac names an anonymous
	 * class's constructor parameters after its superclass's, and in Forge 1.20.1's renamed Minecraft
	 * two of NearestAttackableTargetGoal's can share a name, which it refuses ("variable o is already
	 * defined").
	 */
	private static final class Hunt extends NearestAttackableTargetGoal<Animal> {
		private final Mob hunter;

		Hunt(Mob hunter) {
			super(hunter, Animal.class, 200, true, false, t -> hunter.level() instanceof ServerLevel level
					&& level.getGameTime() - LAST_HUNT.getOrDefault(hunter, -REST * 2L) > REST && prey(hunter, t, level));
			this.hunter = hunter;
		}

		@Override
		public void start() {
			super.start();
			LAST_HUNT.put(hunter, hunter.level().getGameTime());
		}
	}

	/** Prey running from any hunter within ten blocks. */
	public static AvoidEntityGoal<LivingEntity> flee(PathfinderMob prey) {
		return new AvoidEntityGoal<>(prey, LivingEntity.class, e -> predator(e) && !e.isBaby(), 10.0F, 1.3, 1.7, e -> true);
	}
}
