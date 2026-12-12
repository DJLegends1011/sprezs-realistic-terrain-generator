package dev.terraintool.fauna;

import net.minecraft.world.damagesource.DamageSource;

import net.minecraft.sounds.SoundEvent;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.level.Level;

/** One of the mod's animals on the wolf's body (see {@link Wildlife}); its young are its own kind. */
public class WildDog extends Wolf {
	/** The entity type says which species it is ({@link Wildlife#of}). */
	public WildDog(EntityType<? extends WildDog> type, Level level) {
		super(type, level);
	}

	@Override
	public WildDog getBreedOffspring(ServerLevel level, AgeableMob mate) {
		return Wildlife.offspring(this, level);
	}

	/** It hunts now and then (see {@link Hunting}). */
	@Override
	protected void registerGoals() {
		super.registerGoals();
		targetSelector.addGoal(2, Hunting.hunt(this));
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
		return own != null ? own : super.getHurtSound(source);
	}

	@Override
	protected SoundEvent getDeathSound() {
		SoundEvent own = Wildlife.sound(this, 2);
		return own != null ? own : super.getDeathSound();
	}
}
