package dev.terraintool.client.mixin;

import dev.terraintool.client.ClientWorldGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every singleplayer world passes here before its server starts: an SRTG world isn't opened where
 * the generator can't run (it would crash at its first chunk), nor when the definition kept in
 * its save can't be read, and the player is told why.
 */
@Mixin(Minecraft.class)
abstract class MinecraftWorldLoadMixin {
	/**
	 * Before the world's server is started: if the world can't be opened here
	 * ({@link ClientWorldGuard#stopLoad}), closes its loaded data and its save and goes no further.
	 */
	@Inject(method = "doWorldLoad", at = @At("HEAD"), cancellable = true)
	private void terraintool$noGenerator(String name, LevelStorageSource.LevelStorageAccess access, PackRepository packs, WorldStem stem,
			boolean newWorld, CallbackInfo ci) {
		if (ClientWorldGuard.stopLoad(stem.registries().compositeAccess(), access.getLevelPath(LevelResource.ROOT))) {
			stem.close();
			try {
				access.close();
			} catch (java.io.IOException e) {
				org.slf4j.LoggerFactory.getLogger("terraintool").warn("Couldn't close the save {}", name, e);
			}
			ci.cancel();
		}
	}
}
