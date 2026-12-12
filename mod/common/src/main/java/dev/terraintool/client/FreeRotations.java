package dev.terraintool.client;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

import com.google.gson.JsonObject;
import net.minecraft.client.renderer.block.model.BlockElementRotation;
import net.minecraft.core.Direction;
import net.minecraft.util.GsonHelper;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Block model elements turned as 26.x turns them: by any angles about X, then Y, then Z
 * ({@code "rotation": {"origin": [...], "x": a, "y": b, "z": c}}), where this version takes one
 * axis at 0, 22.5 or 45 degrees. The mod's plants and foliage are drawn with such turns. The model
 * reader ({@code mixin/BlockElementDeserializerMixin}) keeps an element's turn here, keyed by the
 * rotation it hands the game (an unturned one standing in for it), and the face baker
 * ({@code mixin/FaceBakeryMixin}) turns the element's points by it.
 */
public final class FreeRotations {
	private static final Map<BlockElementRotation, Matrix4f> TURNS = Collections.synchronizedMap(new IdentityHashMap<>());

	private FreeRotations() {
	}

	/** An element's rotation in 26.x's form, or null if it is in this version's own (an axis and an angle). */
	public static BlockElementRotation read(JsonObject rotation, Vector3f origin) {
		if (rotation.has("axis") || !(rotation.has("x") || rotation.has("y") || rotation.has("z"))) {
			return null;
		}
		float x = GsonHelper.getAsFloat(rotation, "x", 0), y = GsonHelper.getAsFloat(rotation, "y", 0), z = GsonHelper.getAsFloat(rotation, "z", 0);
		boolean rescale = GsonHelper.getAsBoolean(rotation, "rescale", false);
		float d = (float) (Math.PI / 180);
		Matrix4f m = new Matrix4f().rotationZYX(z * d, y * d, x * d);
		if (rescale && (x != 0 || y != 0 || z != 0)) {
			m.scale(1 / reach(m, 1, 0, 0), 1 / reach(m, 0, 1, 0), 1 / reach(m, 0, 0, 1));
		}
		BlockElementRotation standIn = new BlockElementRotation(origin, Direction.Axis.Y, 0, false);
		TURNS.put(standIn, m);
		return standIn;
	}

	/** How far an axis's unit reaches along the axis it ends nearest, turned (26.x's rescale). */
	private static float reach(Matrix4f m, float x, float y, float z) {
		Vector3f v = m.transformDirection(new Vector3f(x, y, z));
		return Math.max(Math.max(Math.abs(v.x), Math.abs(v.y)), Math.abs(v.z));
	}

	/** Turns a point of an element by its 26.x rotation: false if the rotation isn't one of those. */
	public static boolean apply(Vector3f point, BlockElementRotation rotation) {
		Matrix4f m = rotation == null ? null : TURNS.get(rotation);
		if (m == null) {
			return false;
		}
		Vector3f origin = new Vector3f(rotation.origin());
		m.transformPosition(point.sub(origin));
		point.add(origin);
		return true;
	}
}
