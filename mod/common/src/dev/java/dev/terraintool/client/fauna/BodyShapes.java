package dev.terraintool.client.fauna;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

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

	/** {@code args[0]}: the file to write. */
	public static void main(String[] args) throws IOException, ReflectiveOperationException {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		Map<ModelLayerLocation, LayerDefinition> layers = new HashMap<>(LayerDefinitions.createRoots());
		layers.put(WildlifeRenderers.EXTRAS, WildlifeRenderers.extras());
		Function<ModelLayerLocation, ModelPart> bake = l -> layers.get(l).bakeRoot();

		// By the names the painter knows them by: the animals' base and model (fauna.json).
		Map<String, ModelPart> bodies = new LinkedHashMap<>();
		Map<String, ModelLayerLocation> from = new HashMap<>();
		for (var e : Map.of("polar_bear", ModelLayers.POLAR_BEAR, "ocelot", ModelLayers.OCELOT, "wolf", ModelLayers.WOLF, "goat", ModelLayers.GOAT,
				"pig/cold", ModelLayers.PIG, "pig/warm", ModelLayers.PIG).entrySet()) {
			bodies.put(e.getKey(), bake.apply(e.getValue()));
			from.put(e.getKey(), e.getValue());
		}
		for (String model : List.of("cold", "warm")) {
			bodies.put("cow/" + model, WildlifeRenderers.cattle(bake, model, false));
			from.put("cow/" + model, ModelLayers.COW);
		}
		bodies.put("cow/humped", WildlifeRenderers.cattle(bake, "cold", true));
		from.put("cow/humped", ModelLayers.COW);
		for (String model : List.of("cold", "temperate")) {
			bodies.put("chicken/" + model, WildlifeRenderers.fowl(bake, model));
			from.put("chicken/" + model, ModelLayers.CHICKEN);
		}

		JsonObject out = new JsonObject();
		for (Map.Entry<String, ModelPart> e : bodies.entrySet()) {
			out.add(e.getKey(), shape(e.getValue(), layers.get(from.get(e.getKey()))));
		}
		// The mod's own: each body plan's, and the deer's with each kind of antlers.
		for (String plan : new java.util.TreeSet<>(BodyPlanModel.plans().keySet())) {
			LayerDefinition layer = BodyPlanModel.createLayer(plan);
			out.add("plan/" + plan, shape(layer.bakeRoot(), layer));
		}
		for (String kind : List.of("moose", "red", "reindeer", "roe", "white_tailed")) {
			LayerDefinition layer = DeerModel.createLayer(kind);
			out.add("deer/" + kind, shape(layer.bakeRoot(), layer));
		}
		Path file = Path.of(args[0]);
		Files.createDirectories(file.getParent());
		Files.writeString(file, new GsonBuilder().create().toJson(out));
		System.out.println(out.size() + " bodies' shapes in " + file);
	}

	/** A body's shape: its texture's size ({@code layer}'s) and its faces. */
	private static JsonObject shape(ModelPart body, LayerDefinition layer) throws ReflectiveOperationException {
		Object size = read(layer, "material");
		int w = (int) read(size, "xTexSize"), h = (int) read(size, "yTexSize");
		JsonArray texture = new JsonArray();
		texture.add(w);
		texture.add(h);
		List<JsonObject> found = new ArrayList<>();
		// (Visited as it is drawn: each box with its part's place and turn, the parts above it included.)
		body.visit(new PoseStack(), (pose, part, index, cube) -> {
			try {
				for (Object p : (Object[]) read(cube, "polygons")) {
					JsonObject face = new JsonObject();
					face.addProperty("part", part);
					face.addProperty("box", index);
					Vector3f n = pose.normal().transform((Vector3f) read(p, "normal"), new Vector3f());
					face.add("normal", array(n.x, n.y, n.z));
					JsonArray corners = new JsonArray();
					for (Object v : (Object[]) read(p, "vertices")) {
						Vector3f at = (Vector3f) read(v, "pos");
						at = pose.pose().transformPosition(at.x() / 16, at.y() / 16, at.z() / 16, new Vector3f()).mul(16);
						corners.add(array(at.x, at.y, at.z, (float) read(v, "u") * w, (float) read(v, "v") * h));
					}
					face.add("corners", corners);
					found.add(face);
				}
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		});
		// In a fixed order, by part and then box: on this version a part's children can be visited in
		// a different order on each run, and the painter paints later faces over earlier ones, so the
		// coats changed from run to run. A part's path sorts before its children's, so parents still
		// come first, and each box keeps its faces in the game's order (the sort is stable).
		found.sort(Comparator.comparing((JsonObject f) -> f.get("part").getAsString()).thenComparingInt(f -> f.get("box").getAsInt()));
		JsonArray faces = new JsonArray();
		found.forEach(faces::add);
		JsonObject o = new JsonObject();
		o.add("texture", texture);
		o.add("faces", faces);
		return o;
	}

	/** One of the game's private fields, read. */
	private static Object read(Object of, String field) throws ReflectiveOperationException {
		Field f = of.getClass().getDeclaredField(field);
		f.setAccessible(true);
		return f.get(of);
	}

	private static JsonArray array(float... values) {
		JsonArray a = new JsonArray();
		for (float v : values) {
			a.add(Math.round(v * 1000) / 1000.0);
		}
		return a;
	}
}
