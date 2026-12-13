package net.sprezmods.farview.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.sprezmods.farview.source.EditedChunks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Marks a server's chunk whose blocks were changed at its surface (EditedChunks.Touched), and when
 * the last such change was, so that it is compared with the generator a few seconds after (and
 * as it unloads) however short a time players were near it: a tower put up in a minute, or by a
 * command. Every change made in a loaded chunk comes through here (players, commands, explosions,
 * pistons, most mods); world generation doesn't (it fills chunks before they are loaded). Only a
 * block becoming another, solid either side, at most {@link #BELOW} blocks under the column's top,
 * counts: a crop growing, water flowing or a mine dug doesn't, nor what the level does to a chunk on
 * its own (ServerLevelFarViewMixin: grass spreading and dying back, leaves falling, ice forming,
 * saplings growing). Never saved, and nothing the game does is changed.
 */
@Mixin(LevelChunk.class)
abstract class LevelChunkFarViewMixin implements EditedChunks.Touched {
	/** How far under a column's top a change still counts (blocks). */
	@Unique
	private static final int BELOW = 8;

	/** Whether a block has changed at its surface since the chunk was loaded, or last looked at. */
	@Unique
	private boolean sprezfarview$touched;
	/** The level's game time (ticks) at the last such change. */
	@Unique
	private long sprezfarview$changedAt;

	/**
	 * As a block is set, before it is: the chunk marked if it counts (see the class), with the
	 * time, and EditedChunks told the first time since it was loaded or last looked at.
	 */
	@Inject(method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("HEAD"))
	private void sprezfarview$touch(BlockPos pos, BlockState state, boolean moving, CallbackInfoReturnable<BlockState> cir) {
		LevelChunk chunk = (LevelChunk) (Object) this;
		if (!(chunk.getLevel() instanceof ServerLevel level) || level instanceof EditedChunks.Weather w && w.sprezfarview$weathering()
				|| pos.getY() < chunk.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX() & 15, pos.getZ() & 15) - BELOW) {
			return;
		}
		BlockState was = chunk.getBlockState(pos);
		if (was.getBlock() != state.getBlock() && (was.isSolid() || state.isSolid())) {
			sprezfarview$changedAt = level.getGameTime();
			if (!sprezfarview$touched) {
				sprezfarview$touched = true;
				EditedChunks.touched(chunk);
			}
		}
	}

	@Override
	public boolean sprezfarview$touched() {
		return sprezfarview$touched;
	}

	@Override
	public long sprezfarview$changedAt() {
		return sprezfarview$changedAt;
	}

	@Override
	public void sprezfarview$looked() {
		sprezfarview$touched = false;
	}
}
