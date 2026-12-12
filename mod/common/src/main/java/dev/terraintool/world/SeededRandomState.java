package dev.terraintool.world;

import net.minecraft.world.level.levelgen.RandomState;

/**
 * The seed a world's {@link RandomState} was made from (26.3 has {@code RandomState.seed()}; on 26.2
 * {@code mixin/RandomStateMixin} keeps it).
 */
public interface SeededRandomState {
	/** The seed. */
	long terraintool$seed();

	/** The seed a random state was made from. */
	static long of(RandomState random) {
		return ((SeededRandomState) (Object) random).terraintool$seed();
	}
}
