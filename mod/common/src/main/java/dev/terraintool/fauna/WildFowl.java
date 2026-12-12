package dev.terraintool.fauna;

import net.minecraft.world.damagesource.DamageSource;

import net.minecraft.sounds.SoundEvent;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.level.Level;

/** One of the mod's animals on the chicken's body (see {@link Wildlife}); its young are its own kind. */
public class WildFowl extends Chicken {
	/** The entity type says which species it is ({@link Wildlife#of}). */
	public WildFowl(EntityType<? extends WildFowl> type, Level level) {
		super(type, level);
	}

	@Override
	public WildFowl getBreedOffspring(ServerLevel level, AgeableMob mate) {
		return Wildlife.offspring(this, level);
	}

	/** It runs from hunters (see {@link Hunting}). */
	@Override
	protected void registerGoals() {
		super.registerGoals();
		goalSelector.addGoal(1, Hunting.flee(this));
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
