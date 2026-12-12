package dev.terraintool.client.fauna;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.terraintool.fauna.PlanAnimal;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * A model built from one of the body plans (fauna/bodies.json, in the jar as
 * assets/terraintool/bodies.json): its parts hung from their parents, each moving by its role.
 * Heads look where the animal looks, legs swing in diagonal pairs as it walks, tails sway,
 * trunks and ears stir, fins and wings beat, a snake's segments slither in a wave. Optional
 * parts show on the species that name them.
 */
public class BodyPlanModel extends HierarchicalModel<PlanAnimal> {
	/** The body plans by name, null until {@link #plans()} first reads them. */
	private static Map<String, JsonObject> plans;

	/**
	 * A part that moves: its role (head, leg, tail, trunk, fin, wing, flap, segment, ear) and its
	 * phase (0 or 1: the diagonal pair a leg swings with, the side a fin or wing is on; for a snake's
	 * segment, its place along the snake).
	 */
	private record Moving(ModelPart part, String role, int phase) {
	}

	private final ModelPart root;
	/** The parts that move: every part of the plan whose role isn't {@code body}. */
	private final List<Moving> moving = new ArrayList<>();
	/** A bird's wingbeat: how fast and how far. */
	private final float flapSpeed, flapSize;

	/**
	 * {@code root}: a baked {@link #createLayer} of the plan; {@code plan}: its name in bodies.json;
	 * {@code show}: the optional parts this species has (the plan's other optional parts are hidden).
	 */
	public BodyPlanModel(ModelPart root, String plan, Set<String> show) {
		this.root = root;
		Map<String, ModelPart> byName = new HashMap<>();
		collect(root, plans().get(plan), byName);
		JsonArray flap = plans().get(plan).getAsJsonArray("flap");
		flapSpeed = flap == null ? 1.0F : flap.get(0).getAsFloat();
		flapSize = flap == null ? 0.8F : flap.get(1).getAsFloat();
		for (JsonElement e : plans().get(plan).getAsJsonArray("parts")) {
			JsonObject p = e.getAsJsonObject();
			ModelPart part = byName.get(p.get("name").getAsString());
			if (part == null) {
				continue;
			}
			if (p.has("optional") && p.get("optional").getAsBoolean() && !show.contains(p.get("name").getAsString())) {
				part.visible = false;
			}
			String role = p.has("role") ? p.get("role").getAsString() : "body";
			if (!role.equals("body")) {
				moving.add(new Moving(part, role, p.has("phase") ? p.get("phase").getAsInt() : 0));
			}
		}
	}

	/** Every part of a plan by name, found under the root along its parents. */
	private static void collect(ModelPart root, JsonObject plan, Map<String, ModelPart> out) {
		Map<String, String> parent = new HashMap<>();
		for (JsonElement e : plan.getAsJsonArray("parts")) {
			JsonObject p = e.getAsJsonObject();
			parent.put(p.get("name").getAsString(), p.has("parent") ? p.get("parent").getAsString() : null);
		}
		for (String name : parent.keySet()) {
			List<String> path = new ArrayList<>();
			for (String n = name; n != null; n = parent.get(n)) {
				path.add(0, n);
			}
			ModelPart part = root;
			for (String n : path) {
				part = part.getChild(n);
			}
			out.put(name, part);
		}
	}

	/** Where a plan's model is registered: {@code terraintool:body_} and the plan's name. */
	public static ModelLayerLocation layer(String plan) {
		return new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath("terraintool", "body_" + plan), "main");
	}

	/**
	 * A plan's model as bodies.json has it: each part its boxes (where they draw from the texture,
	 * their corner and size in pixels), hung from its parent at its pivot and turned by its rotation
	 * (radians), on a texture of the plan's size. Throws if a part names a parent the plan hasn't.
	 */
	public static LayerDefinition createLayer(String plan) {
		JsonObject p = plans().get(plan);
		MeshDefinition mesh = new MeshDefinition();
		Map<String, PartDefinition> defs = new HashMap<>();
		defs.put("root", mesh.getRoot());
		List<JsonObject> pending = new ArrayList<>();
		for (JsonElement e : p.getAsJsonArray("parts")) {
			pending.add(e.getAsJsonObject());
		}
		// Parents before their children, whatever the file's order.
		while (!pending.isEmpty()) {
			boolean progress = false;
			for (var it = pending.iterator(); it.hasNext();) {
				JsonObject part = it.next();
				String parent = part.has("parent") ? part.get("parent").getAsString() : "root";
				if (!defs.containsKey(parent)) {
					continue;
				}
				CubeListBuilder cubes = CubeListBuilder.create();
				if (part.has("mirror") && part.get("mirror").getAsBoolean()) {
					cubes.mirror();
				}
				for (JsonElement b : part.getAsJsonArray("boxes")) {
					JsonObject box = b.getAsJsonObject();
					JsonArray uv = box.getAsJsonArray("uv"), from = box.getAsJsonArray("from"), size = box.getAsJsonArray("size");
					cubes.texOffs(uv.get(0).getAsInt(), uv.get(1).getAsInt())
							.addBox(from.get(0).getAsFloat(), from.get(1).getAsFloat(), from.get(2).getAsFloat(), size.get(0).getAsFloat(), size.get(1).getAsFloat(),
									size.get(2).getAsFloat());
				}
				JsonArray pivot = part.getAsJsonArray("pivot");
				JsonArray rot = part.has("rotation") ? part.getAsJsonArray("rotation") : null;
				PartPose pose = PartPose.offsetAndRotation(pivot.get(0).getAsFloat(), pivot.get(1).getAsFloat(), pivot.get(2).getAsFloat(),
						rot == null ? 0 : rot.get(0).getAsFloat(), rot == null ? 0 : rot.get(1).getAsFloat(), rot == null ? 0 : rot.get(2).getAsFloat());
				defs.put(part.get("name").getAsString(), defs.get(parent).addOrReplaceChild(part.get("name").getAsString(), cubes, pose));
				it.remove();
				progress = true;
			}
			if (!progress) {
				throw new IllegalStateException("body plan " + plan + ": a part's parent is missing");
			}
		}
		JsonArray tex = p.getAsJsonArray("texture");
		return LayerDefinition.create(mesh, tex.get(0).getAsInt(), tex.get(1).getAsInt());
	}

	@Override
	public ModelPart root() {
		return root;
	}

	/** Each moving part turned as its role moves, from the model's rest pose, in step with its phase. */
	@Override
	public void setupAnim(PlanAnimal animal, float walk, float speed, float age, float yaw, float pitch) {
		root.getAllParts().forEach(ModelPart::resetPose);
		// In the air: a bird's wings beat, else they fold.
		boolean flying = !animal.onGround() && !animal.isInWater() && !animal.isPassenger();
		for (Moving m : moving) {
			switch (m.role()) {
				case "head" -> {
					m.part().xRot += pitch * Mth.DEG_TO_RAD;
					m.part().yRot += yaw * Mth.DEG_TO_RAD;
				}
				case "leg" -> m.part().xRot += flying ? 0.9F : Mth.cos(walk * 0.6662F + m.phase() * Mth.PI) * 1.2F * speed;
				case "tail" -> m.part().yRot += Mth.sin(walk * 0.5F) * 0.35F * speed + Mth.sin(age * 0.08F) * 0.05F;
				case "trunk" -> m.part().xRot += Mth.sin(age * 0.05F) * 0.08F;
				// Fins and a ray's wings beat, the two sides together (phase 1 the left).
				case "fin" -> m.part().zRot += Mth.sin(age * 0.15F + m.phase() * Mth.PI) * 0.15F;
				case "wing" -> m.part().zRot += Mth.sin(age * 0.12F + m.phase() * Mth.PI) * 0.35F;
				// A bird's wings: beating in the air, folded down along its sides on the ground.
				case "flap" -> m.part().zRot += flying ? Mth.sin(age * flapSpeed + m.phase() * Mth.PI) * flapSize : m.phase() == 0 ? -1.35F : 1.35F;
				// A snake's segments turn in a wave along it, faster as it goes.
				case "segment" -> m.part().yRot += Mth.sin(walk * 0.9F + age * 0.06F - m.phase() * 0.9F) * (0.12F + Math.min(speed, 1.0F) * 0.3F);
				case "ear" -> m.part().yRot += Mth.sin(age * 0.07F) * 0.08F;
				default -> {
				}
			}
		}
	}

	/** The body plans, read once from the jar. */
	public static synchronized Map<String, JsonObject> plans() {
		if (plans == null) {
			plans = new HashMap<>();
			try (InputStream in = BodyPlanModel.class.getResourceAsStream("/assets/terraintool/bodies.json")) {
				if (in != null) {
					JsonObject all = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
					for (var e : all.entrySet()) {
						if (e.getValue().isJsonObject()) {
							plans.put(e.getKey(), e.getValue().getAsJsonObject());
						}
					}
				}
			} catch (java.io.IOException e) {
				throw new IllegalStateException("can't read the body plans", e);
			}
		}
		return plans;
	}
}
