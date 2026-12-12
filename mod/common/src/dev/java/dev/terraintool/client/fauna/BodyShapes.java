package dev.terraintool.client.fauna;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.SharedConstants;
import net.minecraft.client.model.geom.LayerDefinitions;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.server.Bootstrap;
import org.joml.Vector3f;

/**
 * Development only: writes down the shapes of the bodies the mod's animals are drawn on, vanilla's
 * and the mod's own (its body plans, {@code plan/<name>}, and deer, {@code deer/<antlers>}), for
 * {@code mod/tools/fauna_textures.py} to paint their coats on and draw templates for artists
 * ({@code gradlew :common:bodyShapes}). For each body: its texture's size, and every face of every
 * box, with its four corners both in the texture (in pixels) and in the model at rest.
 * <p>
 * The file stays in the build folder: the shapes are the game's, so they are read from it here
 * and never kept in the repository.
 */
public final class BodyShapes {
	private BodyShapes() {
	}

	/** The bodies by the names the painter knows them by: the animals' {@code base} and {@code model} (fauna.json), and their young's. */
	private static Map<String, ModelLayerLocation> bodies() {
		Map<String, ModelLayerLocation> m = new LinkedHashMap<>();
		m.put("polar_bear", ModelLayers.POLAR_BEAR);
		m.put("polar_bear_baby", ModelLayers.POLAR_BEAR_BABY);
		m.put("ocelot", ModelLayers.OCELOT);
		m.put("ocelot_baby", ModelLayers.OCELOT_BABY);
		m.put("wolf", ModelLayers.WOLF);
		m.put("wolf_baby", ModelLayers.WOLF_BABY);
		m.put("goat", ModelLayers.GOAT);
		m.put("goat_baby", ModelLayers.GOAT_BABY);
		m.put("pig/cold", ModelLayers.COLD_PIG);
		m.put("pig/cold_baby", ModelLayers.PIG_BABY);
		m.put("pig/warm", ModelLayers.PIG);
		m.put("pig/warm_baby", ModelLayers.PIG_BABY);
		m.put("cow/cold", ModelLayers.COLD_COW);
		m.put("cow/cold_baby", ModelLayers.COLD_COW_BABY);
		m.put("cow/warm", ModelLayers.WARM_COW);
		m.put("cow/warm_baby", ModelLayers.WARM_COW_BABY);
		m.put("chicken/cold", ModelLayers.COLD_CHICKEN);
		m.put("chicken/cold_baby", ModelLayers.CHICKEN_BABY);
		m.put("chicken/temperate", ModelLayers.CHICKEN);
		m.put("chicken/temperate_baby", ModelLayers.CHICKEN_BABY);
		return m;
	}

	/** {@code args[0]}: the file to write. */
	public static void main(String[] args) throws IOException, ReflectiveOperationException {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		Map<ModelLayerLocation, LayerDefinition> layers = LayerDefinitions.createRoots();
		JsonObject out = new JsonObject();
		for (Map.Entry<String, ModelLayerLocation> e : bodies().entrySet()) {
			out.add(e.getKey(), shape(layers.get(e.getValue())));
		}
		// The mod's own: the shaggy cattle's, each body plan's and the deer's with each kind of antlers.
		out.add("cow/humped", shape(WildlifeRenderers.humpedCow()));
		for (String plan : new java.util.TreeSet<>(BodyPlanModel.plans().keySet())) {
			out.add("plan/" + plan, shape(BodyPlanModel.createLayer(plan)));
		}
		for (String kind : List.of("moose", "red", "reindeer", "roe", "white_tailed")) {
			out.add("deer/" + kind, shape(DeerModel.createLayer(kind)));
		}
		Path file = Path.of(args[0]);
		Files.createDirectories(file.getParent());
		Files.writeString(file, new GsonBuilder().create().toJson(out));
		System.out.println(out.size() + " bodies' shapes in " + file);
	}

	/** A body's shape: its texture's size and its faces. */
	private static JsonObject shape(LayerDefinition layer) throws ReflectiveOperationException {
		var material = LayerDefinition.class.getDeclaredField("material");
		material.setAccessible(true);
		Object size = material.get(layer);
		JsonArray texture = new JsonArray();
		int[] wh = new int[2];
		int k = 0;
		for (String field : List.of("xTexSize", "yTexSize")) {
			var f = size.getClass().getDeclaredField(field);
			f.setAccessible(true);
			wh[k++] = f.getInt(size);
			texture.add(wh[k - 1]);
		}
		JsonArray faces = new JsonArray();
		// (Visited as it is drawn: each box with its part's place and turn, the parts above it included.)
		layer.bakeRoot().visit(new PoseStack(), (pose, part, index, cube) -> {
			for (ModelPart.Polygon p : cube.polygons) {
				JsonObject face = new JsonObject();
				face.addProperty("part", part);
				face.addProperty("box", index);
				Vector3f n = pose.transformNormal(p.normal(), new Vector3f());
				face.add("normal", array(n.x, n.y, n.z));
				JsonArray corners = new JsonArray();
				for (ModelPart.Vertex v : p.vertices()) {
					Vector3f at = pose.pose().transformPosition(v.x() / 16, v.y() / 16, v.z() / 16, new Vector3f()).mul(16);
					corners.add(array(at.x, at.y, at.z, v.u() * wh[0], v.v() * wh[1]));
				}
				face.add("corners", corners);
				faces.add(face);
			}
		});
		JsonObject o = new JsonObject();
		o.add("texture", texture);
		o.add("faces", faces);
		return o;
	}

	private static JsonArray array(float... values) {
		JsonArray a = new JsonArray();
		for (float v : values) {
			a.add(Math.round(v * 1000) / 1000.0);
		}
		return a;
	}
}
