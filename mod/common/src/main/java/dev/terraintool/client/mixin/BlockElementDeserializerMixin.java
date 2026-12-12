package dev.terraintool.client.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.terraintool.client.FreeRotations;
import net.minecraft.client.renderer.block.model.BlockElementRotation;
import net.minecraft.util.GsonHelper;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reads a model element's rotation in 26.x's form, any angles about X, Y and Z ({@link FreeRotations}). */
@Mixin(targets = "net.minecraft.client.renderer.block.model.BlockElement$Deserializer")
abstract class BlockElementDeserializerMixin {
	@Inject(method = "getRotation", at = @At("HEAD"), cancellable = true, require = 1)
	private void terraintool$freeRotation(JsonObject element, CallbackInfoReturnable<BlockElementRotation> cir) {
		if (!element.has("rotation")) {
			return;
		}
		JsonObject rotation = GsonHelper.getAsJsonObject(element, "rotation");
		JsonArray o = GsonHelper.getAsJsonArray(rotation, "origin");
		Vector3f origin = new Vector3f(GsonHelper.convertToFloat(o.get(0), "origin"), GsonHelper.convertToFloat(o.get(1), "origin"),
				GsonHelper.convertToFloat(o.get(2), "origin")).mul(0.0625F);
		BlockElementRotation turned = FreeRotations.read(rotation, origin);
		if (turned != null) {
			cir.setReturnValue(turned);
		}
	}
}
