package dev.terraintool.compat;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBlockColorOverrideEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBlockStateWrapperCreatedEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;
import dev.terraintool.block.FoliageBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Distant Horizons, when it is installed, colours a far tree by the average of its foliage
 * texture's leaves. Up close a crown is mostly shade between those leaves, so that average is far
 * too light: the hills beyond render distance turn lime green. Through its API our foliage's colour
 * is darkened (and a little greyed) to what a crown looks like from afar.
 *
 * <p>Only loaded when Distant Horizons is (it is compiled against its API), and only on the client,
 * which is where Distant Horizons colours what it draws.
 */
public final class DistantFoliage {
	/** How much of the texture's light a whole crown shows, and how much of its colour. */
	private static final float CROWN_LIGHT = 0.6F;
	private static final float CROWN_SATURATION = 0.85F;

	private DistantFoliage() {
	}

	/**
	 * Has Distant Horizons let us colour the mod's foliage, and colours it (called once, as the
	 * client starts, and only if Distant Horizons is installed).
	 */
	public static void register() {
		// Distant Horizons wraps each block state once, the first time it meets it, and asks then
		// whether the state's colour may be changed: only our foliage's, so the colour event below
		// fires for nothing else of ours.
		DhApi.events.bind(DhApiBlockStateWrapperCreatedEvent.class, new DhApiBlockStateWrapperCreatedEvent() {
			@Override
			public void blockStateWrapperCreated(DhApiEventParam<EventParam> event) {
				if (foliage(event.value.getBlockStateWrapper().getWrappedMcObject())) {
					event.value.setAllowApiColorOverride(true);
				}
			}
		});
		// Then each time it colours one of those (very often, on its own threads at once). It hands
		// over its colour already tinted; the crown's is made from the texture's average before
		// the tint, as the tint is meant to fall on it, and tinted as Distant Horizons tints.
		DhApi.events.bind(DhApiBlockColorOverrideEvent.class, new DhApiBlockColorOverrideEvent() {
			@Override
			public void onBlockColorOverridden(DhApiEventParam<EventParam> event) {
				EventParam p = event.value;
				// (Other mods may allow theirs too: every listener hears every block allowed.)
				if (foliage(p.getBlockStateWrapper().getWrappedMcObject())) {
					int c = tinted(crown(p.getBaseColorAsInt()), p.getTintColorAsInt());
					p.setColor(c >>> 24, c >> 16 & 255, c >> 8 & 255, c & 255);
				}
			}
		});
	}

	/** Whether the game's object Distant Horizons wraps is a state of one of the mod's foliage blocks. */
	private static boolean foliage(Object state) {
		return state instanceof BlockState s && s.getBlock() instanceof FoliageBlock;
	}

	/** A foliage texture's colour (ARGB) as a crown from afar: greyed a little, then darkened; alpha kept. */
	private static int crown(int argb) {
		float r = (argb >> 16 & 255), g = (argb >> 8 & 255), b = (argb & 255);
		float grey = 0.299F * r + 0.587F * g + 0.114F * b;
		return argb & 0xFF000000
				| channel(grey + (r - grey) * CROWN_SATURATION) << 16
				| channel(grey + (g - grey) * CROWN_SATURATION) << 8
				| channel(grey + (b - grey) * CROWN_SATURATION);
	}

	/** One colour channel (0 to 255) darkened to a crown's light. */
	private static int channel(float value) {
		return Math.max(0, Math.min(255, Math.round(value * CROWN_LIGHT)));
	}

	/**
	 * A colour (ARGB) multiplied by a tint (RGB), each channel rounded down, alpha kept: Distant
	 * Horizons' own arithmetic, so the crown comes out as it would if the texture were that dark.
	 * Its "no tint" (-1, white) leaves the colour as it is.
	 */
	private static int tinted(int argb, int tint) {
		return argb & 0xFF000000
				| (argb >> 16 & 255) * (tint >> 16 & 255) / 255 << 16
				| (argb >> 8 & 255) * (tint >> 8 & 255) / 255 << 8
				| (argb & 255) * (tint & 255) / 255;
	}
}
