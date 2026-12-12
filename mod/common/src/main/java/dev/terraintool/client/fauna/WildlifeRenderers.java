package dev.terraintool.client.fauna;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.terraintool.fauna.Deer;
import dev.terraintool.fauna.PlanAnimal;
import dev.terraintool.fauna.WildBear;
import dev.terraintool.fauna.WildCat;
import dev.terraintool.fauna.WildCattle;
import dev.terraintool.fauna.WildDog;
import dev.terraintool.fauna.WildFowl;
import dev.terraintool.fauna.WildGoat;
import dev.terraintool.fauna.WildPig;
import dev.terraintool.fauna.Wildlife;
import dev.terraintool.platform.ClientRegistrar;
import net.minecraft.client.model.ChickenModel;
import net.minecraft.client.model.CowModel;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PigModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.GoatRenderer;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.OcelotRenderer;
import net.minecraft.client.renderer.entity.PolarBearRenderer;
import net.minecraft.client.renderer.entity.WolfRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Ocelot;
import net.minecraft.world.entity.animal.PolarBear;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.animal.goat.Goat;

/**
 * How the mod's animals are drawn: each on its vanilla body (the polar bear's, the pig's...)
 * with its own coat ({@link Wildlife.Species#texture}) at its own size, or as a deer
 * ({@link DeerModel}), or on a body plan ({@link BodyPlanModel}).
 *
 * <p>
 * The newer game has shaggy cattle and pigs, wide-horned cows and fowl with a tail; 1.20.1 hasn't,
 * so here they are its own cow, pig and chicken, with horns, a hump or a tail of ours fixed on
 * ({@link #cattle}, {@link #fowl}), and their coats are painted for these bodies. 1.20.1 also draws
 * a young animal on the grown one's body, with a big head, so the young of a vanilla body wear the
 * grown one's coat.
 */
public final class WildlifeRenderers {
	private WildlifeRenderers() {
	}

	/** What some animals have beside their vanilla body: cattle's horns and hump, a fowl's tail. */
	static final ModelLayerLocation EXTRAS = new ModelLayerLocation(new ResourceLocation("terraintool", "animal_extras"), "main");
	/** The parts the game's models of cattle and of fowl are made of, by the names they look them up by. */
	private static final List<String> COW_PARTS = List.of("head", "body", "right_hind_leg", "left_hind_leg", "right_front_leg", "left_front_leg"),
			CHICKEN_PARTS = List.of("head", "beak", "red_thing", "body", "right_leg", "left_leg", "right_wing", "left_wing");

	/**
	 * {@link #EXTRAS}: each part stands where its body part's own middle is (the cow's head, and the
	 * cow's and the chicken's bodies, whose z is up and y toward the tail). The textures are those
	 * bodies': horns lie where the cow's has nothing, a tail where the chicken's has nothing, and the
	 * hump over the cow's back.
	 */
	static LayerDefinition extras() {
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();
		// Out to the sides, tips turned up (buffaloes).
		root.addOrReplaceChild("wide_horns", CubeListBuilder.create()
				.texOffs(28, 0).addBox(-8.0F, -3.5F, -4.0F, 4.0F, 2.0F, 2.0F)
				.texOffs(40, 0).addBox(-9.0F, -5.5F, -4.0F, 2.0F, 2.0F, 2.0F)
				.mirror().texOffs(28, 0).addBox(4.0F, -3.5F, -4.0F, 4.0F, 2.0F, 2.0F)
				.texOffs(40, 0).addBox(7.0F, -5.5F, -4.0F, 2.0F, 2.0F, 2.0F), PartPose.ZERO);
		// Out and forward, tips up (bison, yaks, muskoxen).
		root.addOrReplaceChild("long_horns", CubeListBuilder.create()
				.texOffs(28, 0).addBox(-7.0F, -4.0F, -4.5F, 4.0F, 2.0F, 2.0F)
				.texOffs(40, 0).addBox(-7.5F, -5.0F, -6.5F, 2.0F, 2.0F, 2.0F)
				.mirror().texOffs(28, 0).addBox(3.0F, -4.0F, -4.5F, 4.0F, 2.0F, 2.0F)
				.texOffs(40, 0).addBox(5.5F, -5.0F, -6.5F, 2.0F, 2.0F, 2.0F), PartPose.ZERO);
		root.addOrReplaceChild("hump", CubeListBuilder.create()
				.texOffs(40, 14).addBox(-4.0F, -10.0F, 3.0F, 8.0F, 7.0F, 4.0F), PartPose.ZERO);
		root.addOrReplaceChild("fan", CubeListBuilder.create()
				.texOffs(44, 0).addBox(-2.5F, 0.0F, -0.5F, 5.0F, 4.0F, 1.0F), PartPose.offsetAndRotation(0.0F, 3.0F, 2.0F, 0.7F, 0.0F, 0.0F));
		return LayerDefinition.create(mesh, 64, 32);
	}

	/**
	 * The cattle's body: the cow, its horns wide or long as the species' {@code model} says ("warm",
	 * "cold"), some with a hump. {@code bake}: makes a layer's parts.
	 */
	static ModelPart cattle(Function<ModelLayerLocation, ModelPart> bake, String model, boolean hump) {
		Map<String, String> ours = new HashMap<>();
		ours.put("head", model.equals("warm") ? "wide_horns" : "long_horns");
		if (hump) {
			ours.put("body", "hump");
		}
		return with(bake.apply(ModelLayers.COW), COW_PARTS, bake.apply(EXTRAS), ours);
	}

	/** The fowl's body: the chicken, with a tail if the species' {@code model} is "cold". {@code bake}: makes a layer's parts. */
	static ModelPart fowl(Function<ModelLayerLocation, ModelPart> bake, String model) {
		return with(bake.apply(ModelLayers.CHICKEN), CHICKEN_PARTS, bake.apply(EXTRAS), model.equals("cold") ? Map.of("body", "fan") : Map.of());
	}

	/** A vanilla body made of {@code parts}, each of those in {@code ours} with the extra it names fixed to it. */
	private static ModelPart with(ModelPart body, List<String> parts, ModelPart extras, Map<String, String> ours) {
		Map<String, ModelPart> all = new HashMap<>();
		for (String name : parts) {
			ModelPart part = body.getChild(name);
			String extra = ours.get(name);
			if (extra != null) {
				// One part in its place, which the model moves, holding both.
				ModelPart both = new ModelPart(List.of(), Map.of(name, part, extra, extras.getChild(extra)));
				both.setInitialPose(part.getInitialPose());
				both.resetPose();
				part.setInitialPose(PartPose.ZERO);
				part.resetPose();
				part = both;
			}
			all.put(name, part);
		}
		return new ModelPart(List.of(), all);
	}

	/** Registers the parts of ours and a renderer for every species, with the loader's registrar. */
	@SuppressWarnings("unchecked")
	public static void register(ClientRegistrar r) {
		r.layer(EXTRAS, WildlifeRenderers::extras);
		Set<String> antlers = new HashSet<>(), plans = new HashSet<>();
		for (Wildlife.Species s : Wildlife.SPECIES.values()) {
			switch (s.base()) {
				case "polar_bear" -> r.<PolarBear>renderer((EntityType<WildBear>) s.type(), ctx -> new Bear(ctx, s));
				case "ocelot" -> r.<Ocelot>renderer((EntityType<WildCat>) s.type(), ctx -> new Cat(ctx, s));
				case "wolf" -> r.<Wolf>renderer((EntityType<WildDog>) s.type(), ctx -> new Dog(ctx, s));
				case "goat" -> r.<Goat>renderer((EntityType<WildGoat>) s.type(), ctx -> new Caprine(ctx, s));
				case "pig" -> r.renderer((EntityType<WildPig>) s.type(), ctx -> new Borrowed<WildPig, PigModel<WildPig>>(ctx,
						new PigModel<>(ctx.bakeLayer(ModelLayers.PIG)), 0.7F, s));
				case "cow" -> r.renderer((EntityType<WildCattle>) s.type(), ctx -> new Borrowed<WildCattle, CowModel<WildCattle>>(ctx,
						new CowModel<>(cattle(ctx::bakeLayer, s.model(), s.show().contains("hump"))), 0.7F, s));
				case "chicken" -> r.renderer((EntityType<WildFowl>) s.type(), ctx -> new Fowl(ctx, s));
				case "deer" -> {
					if (antlers.add(s.antlers())) {
						r.layer(DeerModel.layer(s.antlers()), () -> DeerModel.createLayer(s.antlers()));
					}
					r.renderer((EntityType<Deer>) s.type(), ctx -> new DeerRenderer(ctx, s));
				}
				case "crocodilian", "ape", "pinniped", "wader", "elephant", "shark", "ray", "snake", "lizard", "beaver", "raptor", "songbird" -> {
					if (plans.add(s.base())) {
						r.layer(BodyPlanModel.layer(s.base()), () -> BodyPlanModel.createLayer(s.base()));
					}
					r.renderer((EntityType<PlanAnimal>) s.type(), ctx -> new PlanRenderer(ctx, s));
				}
				default -> {
				}
			}
		}
	}

	private static void scale(PoseStack pose, float k) {
		pose.scale(k, k, k);
	}

	/** A species on the polar bear's body, as vanilla draws that, with its own coat, size and shadow. */
	static final class Bear extends PolarBearRenderer {
		private final Wildlife.Species s;

		/** {@code s}: the species drawn, for its coat and its scale. */
		Bear(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx);
			this.s = s;
			// Its shadow at its size (this version keeps a renderer's shadow in a field; a young one's is halved as it is drawn).
			shadowRadius *= s.scale();
		}

		@Override
		public ResourceLocation getTextureLocation(PolarBear bear) {
			return s.texture(false);
		}

		@Override
		protected void scale(PolarBear bear, PoseStack pose, float partialTick) {
			super.scale(bear, pose, partialTick);
			WildlifeRenderers.scale(pose, s.scale());
		}
	}

	/** A species on the ocelot's body, likewise. */
	static final class Cat extends OcelotRenderer {
		private final Wildlife.Species s;

		/** {@code s}: the species drawn, for its coat and its scale. */
		Cat(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx);
			this.s = s;
			// Its shadow at its size (this version keeps a renderer's shadow in a field; a young one's is halved as it is drawn).
			shadowRadius *= s.scale();
		}

		@Override
		public ResourceLocation getTextureLocation(Ocelot cat) {
			return s.texture(false);
		}

		@Override
		protected void scale(Ocelot cat, PoseStack pose, float partialTick) {
			super.scale(cat, pose, partialTick);
			WildlifeRenderers.scale(pose, s.scale());
		}
	}

	/** A species on the wolf's body, likewise. */
	static final class Dog extends WolfRenderer {
		private final Wildlife.Species s;

		/** {@code s}: the species drawn, for its coat and its scale. */
		Dog(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx);
			this.s = s;
			// Its shadow at its size (this version keeps a renderer's shadow in a field; a young one's is halved as it is drawn).
			shadowRadius *= s.scale();
		}

		@Override
		public ResourceLocation getTextureLocation(Wolf dog) {
			return s.texture(false);
		}

		@Override
		protected void scale(Wolf dog, PoseStack pose, float partialTick) {
			super.scale(dog, pose, partialTick);
			WildlifeRenderers.scale(pose, s.scale());
		}
	}

	/** A species on the goat's body, likewise. */
	static final class Caprine extends GoatRenderer {
		private final Wildlife.Species s;

		/** {@code s}: the species drawn, for its coat and its scale. */
		Caprine(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx);
			this.s = s;
			// Its shadow at its size (this version keeps a renderer's shadow in a field; a young one's is halved as it is drawn).
			shadowRadius *= s.scale();
		}

		@Override
		public ResourceLocation getTextureLocation(Goat goat) {
			return s.texture(false);
		}

		@Override
		protected void scale(Goat goat, PoseStack pose, float partialTick) {
			super.scale(goat, pose, partialTick);
			WildlifeRenderers.scale(pose, s.scale());
		}
	}

	/** An animal on a vanilla body's model, as it is or with parts of ours, in its own coat and size. */
	static class Borrowed<T extends Mob, M extends EntityModel<T>> extends MobRenderer<T, M> {
		private final Wildlife.Species s;

		/** {@code model}: the body; {@code shadow}: its shadow's radius at vanilla's size; {@code s}: the species drawn. */
		Borrowed(EntityRendererProvider.Context ctx, M model, float shadow, Wildlife.Species s) {
			super(ctx, model, shadow * s.scale());
			this.s = s;
		}

		@Override
		public ResourceLocation getTextureLocation(T animal) {
			return s.texture(false);
		}

		@Override
		protected void scale(T animal, PoseStack pose, float partialTick) {
			super.scale(animal, pose, partialTick);
			WildlifeRenderers.scale(pose, s.scale());
		}
	}

	/** A fowl, on the chicken's body. */
	static final class Fowl extends Borrowed<WildFowl, ChickenModel<WildFowl>> {
		/** {@code s}: the species drawn, for its tail, its coat and its scale. */
		Fowl(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx, new ChickenModel<>(fowl(ctx::bakeLayer, s.model())), 0.3F, s);
		}

		/** How far its wings are out (the chicken model reads them from this), beating as it falls or flutters. */
		@Override
		protected float getBob(WildFowl bird, float partialTick) {
			float flap = Mth.lerp(partialTick, bird.oFlap, bird.flap);
			float flapSpeed = Mth.lerp(partialTick, bird.oFlapSpeed, bird.flapSpeed);
			return (Mth.sin(flap) + 1.0F) * flapSpeed;
		}
	}

	/** An animal on its own body plan, drawn from the plan's model at its scale. */
	static final class PlanRenderer extends MobRenderer<PlanAnimal, BodyPlanModel> {
		private final Wildlife.Species s;

		/**
		 * {@code s}: the species drawn, for its plan (its {@code base}), the optional parts it shows,
		 * its coat and its scale.
		 */
		PlanRenderer(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx, new BodyPlanModel(ctx.bakeLayer(BodyPlanModel.layer(s.base())), s.base(), Set.copyOf(s.show())), 0.5F * s.scale());
			this.s = s;
		}

		@Override
		public ResourceLocation getTextureLocation(PlanAnimal animal) {
			return s.texture(animal.isBaby());
		}

		/** At the species' scale, a young one at half of it: the plan has one model for every age. */
		@Override
		protected void scale(PlanAnimal animal, PoseStack pose, float partialTick) {
			super.scale(animal, pose, partialTick);
			WildlifeRenderers.scale(pose, s.scale() * (animal.isBaby() ? 0.5F : 1.0F));
		}
	}

	/** A deer of a species: the deer's model with its kind of antlers, in its coat at its scale. */
	static final class DeerRenderer extends MobRenderer<Deer, DeerModel> {
		private final Wildlife.Species s;

		/** {@code s}: the species drawn, for its kind of antlers, its coat and its scale. */
		DeerRenderer(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx, new DeerModel(ctx.bakeLayer(DeerModel.layer(s.antlers()))), 0.55F * s.scale());
			this.s = s;
		}

		@Override
		public ResourceLocation getTextureLocation(Deer deer) {
			return s.texture(deer.isBaby());
		}

		/** At the species' scale, a fawn at 0.55 of it: the deer has one model for every age. */
		@Override
		protected void scale(Deer deer, PoseStack pose, float partialTick) {
			super.scale(deer, pose, partialTick);
			WildlifeRenderers.scale(pose, s.scale() * (deer.isBaby() ? 0.55F : 1.0F));
		}
	}
}
