package dev.terraintool.client.fauna;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.terraintool.fauna.Deer;
import net.minecraft.client.model.QuadrupedModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;

/**
 * A deer: a long-legged body, its neck leaning forward up to a level head, and antlers of its
 * kind ({@code antlers} in the catalogue): red deer's (and elk's, sika's) branching beams, a
 * white-tail's forward-curving ones, a moose's flat palms, a reindeer's swept-back ones, a roe's
 * short spikes. The texture's layout is fauna_textures.py's (64 × 64; the antlers all draw from
 * the bone-coloured block at 40, 12).
 */
public class DeerModel extends QuadrupedModel<Deer> {
	/** Both antlers, one part on the skull: hidden on a deer that carries none, and on a fawn. */
	private final ModelPart antlers;

	/** {@code root}: a baked {@link #createLayer} of its kind's antlers. */
	public DeerModel(ModelPart root) {
		// The baby head numbers go unused: a fawn is drawn whole (see renderToBuffer).
		super(root, false, 0.0F, 0.0F, 2.0F, 2.0F, 24);
		antlers = head.getChild("neck").getChild("skull").getChild("antlers");
	}

	/** Where the model with a kind's antlers is registered: {@code terraintool:deer_} and the kind. */
	public static ModelLayerLocation layer(String kind) {
		return new ModelLayerLocation(new ResourceLocation("terraintool", "deer_" + kind), "main");
	}

	/** One side's antler boxes (x, y, z, w, h, d from the skull's top), mirrored for the other. */
	private static List<float[]> antlerBoxes(String kind) {
		return switch (kind) {
			case "white_tailed" -> List.of(new float[] {1.5F, -3, 0, 1, 3, 1}, new float[] {1.5F, -4, -4, 1, 1, 5}, new float[] {1.5F, -6, -1, 1, 2, 1},
					new float[] {1.5F, -6, -3, 1, 2, 1});
			case "moose" -> List.of(new float[] {2, -1, 0, 2, 1, 1}, new float[] {4, -4, -1, 5, 3, 2}, new float[] {4, -5, -1, 1, 1, 1}, new float[] {6, -5, -1, 1, 1, 1},
					new float[] {8, -5, -1, 1, 1, 1}, new float[] {5, -2, -2, 1, 1, 1});
			case "reindeer" -> List.of(new float[] {1.5F, -8, 1, 1, 8, 1}, new float[] {1.5F, -10, 2, 1, 3, 1}, new float[] {1.5F, -11, 0, 1, 1, 3},
					new float[] {0.5F, -3, -3, 1, 2, 2});
			case "roe" -> List.of(new float[] {1.5F, -4, 0, 1, 4, 1}, new float[] {1.5F, -3, -1, 1, 1, 1}, new float[] {1.5F, -5, 1, 1, 1, 1});
			default -> List.of(new float[] {1.5F, -7, 0, 1, 7, 1}, new float[] {2.5F, -7, 0, 2, 1, 1}, new float[] {1.5F, -3, -2, 1, 1, 2},
					new float[] {1.5F, -5, -2, 1, 1, 2}, new float[] {3.5F, -9, 0, 1, 2, 1});
		};
	}

	/**
	 * The deer's model with the antlers of a kind ({@code red}, {@code white_tailed}, {@code moose},
	 * {@code reindeer}, {@code roe}; any other gets the red deer's). A moose also has a bigger muzzle,
	 * and the bell under its throat.
	 */
	public static LayerDefinition createLayer(String kind) {
		boolean moose = kind.equals("moose");
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();
		root.addOrReplaceChild("body", CubeListBuilder.create().texOffs(0, 34).addBox(-3.5F, -4.0F, -8.0F, 7, 7, 16), PartPose.offset(0.0F, 10.0F, 0.0F))
				.addOrReplaceChild("tail", CubeListBuilder.create().texOffs(48, 34).addBox(-1.0F, 0.0F, 0.0F, 2, 4, 1),
						PartPose.offsetAndRotation(0.0F, -3.5F, 8.0F, 0.35F, 0.0F, 0.0F));
		// The head turns about the neck's root; the neck leans forward, the skull back level.
		PartDefinition head = root.addOrReplaceChild("head", CubeListBuilder.create(), PartPose.offset(0.0F, 7.0F, -7.0F));
		PartDefinition neck = head.addOrReplaceChild("neck", CubeListBuilder.create().texOffs(0, 0).addBox(-1.5F, -9.0F, -2.0F, 3, 10, 4),
				PartPose.rotation(0.55F, 0.0F, 0.0F));
		CubeListBuilder skullCubes = CubeListBuilder.create()
				.texOffs(14, 0).addBox(-2.0F, -3.0F, -4.0F, 4, 4, 6)
				.texOffs(34, 0).addBox(moose ? -2.0F : -1.5F, moose ? -2.0F : -1.5F, moose ? -8.0F : -7.0F, moose ? 4 : 3, moose ? 4 : 3, moose ? 4 : 3)
				.texOffs(50, 0).addBox(2.0F, -4.0F, 0.0F, 2, 2, 1)
				.texOffs(50, 4).addBox(-4.0F, -4.0F, 0.0F, 2, 2, 1);
		if (moose) {
			// The bell under a moose's throat.
			skullCubes.texOffs(58, 0).addBox(-0.5F, 1.5F, -4.0F, 1, 3, 2);
		}
		PartDefinition skull = neck.addOrReplaceChild("skull", skullCubes, PartPose.offsetAndRotation(0.0F, -8.0F, 0.0F, -0.55F, 0.0F, 0.0F));
		CubeListBuilder antlers = CubeListBuilder.create();
		for (float[] b : antlerBoxes(kind)) {
			antlers.texOffs(40, 12).addBox(b[0], b[1], b[2], b[3], b[4], b[5]);
			antlers.texOffs(40, 12).addBox(-b[0] - b[3], b[1], b[2], b[3], b[4], b[5]);
		}
		skull.addOrReplaceChild("antlers", antlers, PartPose.offset(0.0F, -3.0F, 0.0F));
		CubeListBuilder leg = CubeListBuilder.create().texOffs(0, 16).addBox(-1.0F, 0.0F, -1.0F, 2, 11, 2);
		CubeListBuilder mirrored = CubeListBuilder.create().mirror().texOffs(0, 16).addBox(-1.0F, 0.0F, -1.0F, 2, 11, 2);
		root.addOrReplaceChild("right_hind_leg", leg, PartPose.offset(-2.0F, 13.0F, 6.5F));
		root.addOrReplaceChild("left_hind_leg", mirrored, PartPose.offset(2.0F, 13.0F, 6.5F));
		root.addOrReplaceChild("right_front_leg", leg, PartPose.offset(-2.0F, 13.0F, -6.5F));
		root.addOrReplaceChild("left_front_leg", mirrored, PartPose.offset(2.0F, 13.0F, -6.5F));
		return LayerDefinition.create(mesh, 64, 64);
	}

	/** Moves as any quadruped does; its antlers show only on a grown deer that carries them. */
	@Override
	public void setupAnim(Deer deer, float walk, float speed, float age, float yaw, float pitch) {
		super.setupAnim(deer, walk, speed, age, yaw, pitch);
		antlers.visible = deer.hasAntlers() && !deer.isBaby();
	}

	/**
	 * Every part at its own size, a fawn's too: the renderer draws a fawn as the whole deer made
	 * smaller, where the vanilla quadrupeds give a baby a big head on a small body.
	 */
	@Override
	public void renderToBuffer(PoseStack pose, VertexConsumer buffer, int light, int overlay, float r, float g, float b, float a) {
		headParts().forEach(part -> part.render(pose, buffer, light, overlay, r, g, b, a));
		bodyParts().forEach(part -> part.render(pose, buffer, light, overlay, r, g, b, a));
	}
}
