package dev.terraintool.client.mixin;

import java.util.concurrent.CompletableFuture;

import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Development only (DevPregen): asks for a chunk on the server's thread without waiting for it.
 * The public {@code getChunkFuture} on that thread runs the server's tasks until the chunk is made,
 * so a tick asking for many never ends (nothing unloads, and the heap fills).
 */
@Mixin(ServerChunkCache.class)
public interface ServerChunkCacheInvoker {
	/**
	 * Vanilla's own {@code getChunkFutureMainThread}, private there: the chunk's future, returned at
	 * once. For the server's thread only.
	 */
	@Invoker("getChunkFutureMainThread")
	CompletableFuture<ChunkResult<ChunkAccess>> terraintool$getChunkFutureMainThread(int x, int z, ChunkStatus status, boolean load);
}
