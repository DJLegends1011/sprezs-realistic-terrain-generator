package dev.terraintool.client.fauna;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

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
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.animal.chicken.AdultChickenModel;
import net.minecraft.client.model.animal.chicken.BabyChickenModel;
import net.minecraft.client.model.animal.chicken.ChickenModel;
import net.minecraft.client.model.animal.chicken.ColdChickenModel;
import net.minecraft.client.model.animal.cow.BabyCowModel;
import net.minecraft.client.model.animal.cow.ColdCowModel;
import net.minecraft.client.model.animal.cow.CowModel;
import net.minecraft.client.model.animal.cow.WarmCowModel;
import net.minecraft.client.model.animal.pig.BabyPigModel;
import net.minecraft.client.model.animal.pig.ColdPigModel;
import net.minecraft.client.model.animal.pig.PigModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.entity.AgeableMobRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.GoatRenderer;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.OcelotRenderer;
import net.minecraft.client.renderer.entity.PolarBearRenderer;
import net.minecraft.client.renderer.entity.WolfRenderer;
import net.minecraft.client.renderer.entity.state.ChickenRenderState;
import net.minecraft.client.renderer.entity.state.FelineRenderState;
import net.minecraft.client.renderer.entity.state.GoatRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.PolarBearRenderState;
import net.minecraft.client.renderer.entity.state.WolfRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;

/**
 * How the mod's animals are drawn: each on its vanilla body (the polar bear's, the pig's...)
 * with its own coat ({@link Wildlife.Species#texture}) at its own size, or as a deer
 * ({@link DeerModel}).
 */
public final class WildlifeRenderers {
	private WildlifeRenderers() {
	}

	/** The shaggy cattle with a hump over their shoulders (bison, yaks): the cold cow's body and a hump. */
	@SuppressWarnings("unchecked")
	static final ModelLayerLocation HUMPED = new ModelLayerLocation(Identifier.fromNamespaceAndPath("terraintool", "humped_cow"), "main");

	/** The humped cattle's model ({@link #HUMPED}): vanilla's cold cow, with a hump on its back. */
	static LayerDefinition humpedCow() {
		return ColdCowModel.createBodyLayer().apply(mesh -> {
			// In its body, whose z is up and y toward the tail: its fur and the shaggy coat over it, drawn as the body's are.
			mesh.getRoot().getChild("body").addOrReplaceChild("hump", CubeListBuilder.create()
					.texOffs(20, 32).addBox(-4.5F, -10.0F, 3.0F, 9.0F, 7.0F, 4.0F, new CubeDeformation(0.5F))
					.texOffs(18, 4).addBox(-4.5F, -10.0F, 3.0F, 9.0F, 7.0F, 4.0F), PartPose.ZERO);
			return mesh;
		});
	}

	/**
	 * Registers each species' renderer by what it is drawn on (its {@code base}: a vanilla animal, a
	 * deer or a body plan), and the models of our own they need: the humped cow, a deer for each kind
	 * of antlers, each body plan a species has.
	 */
	public static void register(dev.terraintool.platform.ClientRegistrar r) {
		r.layer(HUMPED, WildlifeRenderers::humpedCow);
		Set<String> antlers = new HashSet<>(), plans = new HashSet<>();
		for (Wildlife.Species s : Wildlife.SPECIES.values()) {
			switch (s.base()) {
				case "polar_bear" -> r.renderer((EntityType<WildBear>) s.type(), ctx -> new Bear(ctx, s));
				case "ocelot" -> r.renderer((EntityType<WildCat>) s.type(), ctx -> new Cat(ctx, s));
				case "wolf" -> r.renderer((EntityType<WildDog>) s.type(), ctx -> new Dog(ctx, s));
				case "goat" -> r.renderer((EntityType<WildGoat>) s.type(), ctx -> new Caprine(ctx, s));
				case "pig" -> r.renderer((EntityType<WildPig>) s.type(), ctx -> new Borrowed<WildPig, LivingEntityRenderState, PigModel>(ctx,
						s.model().equals("cold") ? new ColdPigModel(ctx.bakeLayer(ModelLayers.COLD_PIG)) : new PigModel(ctx.bakeLayer(ModelLayers.PIG)),
						new BabyPigModel(ctx.bakeLayer(ModelLayers.PIG_BABY)), 0.7F, s, LivingEntityRenderState::new));
				case "cow" -> r.renderer((EntityType<WildCattle>) s.type(), ctx -> new Borrowed<WildCattle, LivingEntityRenderState, CowModel>(ctx,
						switch (s.model()) {
							case "cold" -> new ColdCowModel(ctx.bakeLayer(s.show().contains("hump") ? HUMPED : ModelLayers.COLD_COW));
							case "warm" -> new WarmCowModel(ctx.bakeLayer(ModelLayers.WARM_COW));
							default -> new CowModel(ctx.bakeLayer(ModelLayers.COW));
						},
						new BabyCowModel(ctx.bakeLayer(switch (s.model()) {
							case "cold" -> ModelLayers.COLD_COW_BABY;
							case "warm" -> ModelLayers.WARM_COW_BABY;
							default -> ModelLayers.COW_BABY;
						})), 0.7F, s, LivingEntityRenderState::new));
				case "chicken" -> r.renderer((EntityType<WildFowl>) s.type(), ctx -> new Borrowed<WildFowl, ChickenRenderState, ChickenModel>(ctx,
						s.model().equals("cold") ? new ColdChickenModel(ctx.bakeLayer(ModelLayers.COLD_CHICKEN)) : new AdultChickenModel(ctx.bakeLayer(ModelLayers.CHICKEN)),
						new BabyChickenModel(ctx.bakeLayer(ModelLayers.CHICKEN_BABY)), 0.3F, s, ChickenRenderState::new));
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
		}

		@Override
		public Identifier getTextureLocation(PolarBearRenderState state) {
			return s.texture(state.isBaby);
		}

		@Override
		protected void scale(PolarBearRenderState state, PoseStack pose) {
			super.scale(state, pose);
			WildlifeRenderers.scale(pose, s.scale());
		}

		@Override
		protected float getShadowRadius(PolarBearRenderState state) {
			return super.getShadowRadius(state) * s.scale();
		}
	}

	/** A species on the ocelot's body, likewise. */
	static final class Cat extends OcelotRenderer {
		private final Wildlife.Species s;

		/** {@code s}: the species drawn, for its coat and its scale. */
		Cat(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx);
			this.s = s;
		}

		@Override
		public Identifier getTextureLocation(FelineRenderState state) {
			return s.texture(state.isBaby);
		}

		@Override
		protected void scale(FelineRenderState state, PoseStack pose) {
			super.scale(state, pose);
			WildlifeRenderers.scale(pose, s.scale());
		}

		@Override
		protected float getShadowRadius(FelineRenderState state) {
			return super.getShadowRadius(state) * s.scale();
		}
	}

	/** A species on the wolf's body, likewise. */
	static final class Dog extends WolfRenderer {
		private final Wildlife.Species s;

		/** {@code s}: the species drawn, for its coat and its scale. */
		Dog(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx);
			this.s = s;
		}

		@Override
		public Identifier getTextureLocation(WolfRenderState state) {
			return s.texture(state.isBaby);
		}

		@Override
		protected void scale(WolfRenderState state, PoseStack pose) {
			super.scale(state, pose);
			WildlifeRenderers.scale(pose, s.scale());
		}

		@Override
		protected float getShadowRadius(WolfRenderState state) {
			return super.getShadowRadius(state) * s.scale();
		}
	}

	/** A species on the goat's body, likewise. */
	static final class Caprine extends GoatRenderer {
		private final Wildlife.Species s;

		/** {@code s}: the species drawn, for its coat and its scale. */
		Caprine(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx);
			this.s = s;
		}

		@Override
		public Identifier getTextureLocation(GoatRenderState state) {
			return s.texture(state.isBaby);
		}

		@Override
		protected void scale(GoatRenderState state, PoseStack pose) {
			super.scale(state, pose);
			WildlifeRenderers.scale(pose, s.scale());
		}

		@Override
		protected float getShadowRadius(GoatRenderState state) {
			return super.getShadowRadius(state) * s.scale();
		}
	}

	/** A vanilla body (model) whose own renderer picks its model by variant: ours is fixed. */
	static final class Borrowed<T extends Mob, S extends LivingEntityRenderState, M extends EntityModel<? super S>> extends AgeableMobRenderer<T, S, M> {
		private final Wildlife.Species s;
		/** Makes the render state the models read (the chicken's is a kind of its own). */
		private final Supplier<S> state;

		/**
		 * {@code adult}, {@code baby}: the vanilla models it is drawn with; {@code shadow}: the vanilla
		 * animal's shadow radius (blocks), scaled here with the species.
		 */
		Borrowed(EntityRendererProvider.Context ctx, M adult, M baby, float shadow, Wildlife.Species s, Supplier<S> state) {
			super(ctx, adult, baby, shadow * s.scale());
			this.s = s;
			this.state = state;
		}

		@Override
		public S createRenderState() {
			return state.get();
		}

		@Override
		public Identifier getTextureLocation(S state) {
			return s.texture(state.isBaby);
		}

		@Override
		protected void scale(S state, PoseStack pose) {
			super.scale(state, pose);
			WildlifeRenderers.scale(pose, s.scale());
		}
	}

	/** A body plan animal as drawn: whether it is in the air (a bird's wings beat, else folded). */
	public static final class PlanRenderState extends LivingEntityRenderState {
		/** Off the ground, out of the water and not riding anything. */
		public boolean flying;
	}

	/** An animal on its own body plan, drawn from the plan's model at its scale. */
	static final class PlanRenderer extends MobRenderer<PlanAnimal, LivingEntityRenderState, BodyPlanModel> {
		private final Wildlife.Species s;

		/**
		 * {@code s}: the species drawn, for its plan (its {@code base}), the optional parts it shows,
		 * its coat and its scale.
		 */
		PlanRenderer(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx, new BodyPlanModel(ctx.bakeLayer(BodyPlanModel.layer(s.base())), s.base(), Set.copyOf(s.show())), 0.5F * s.scale());
			this.s = s;
		}

		/** A {@link PlanRenderState}, so the model can tell a bird in the air. */
		@Override
		public LivingEntityRenderState createRenderState() {
			return new PlanRenderState();
		}

		@Override
		public void extractRenderState(PlanAnimal animal, LivingEntityRenderState state, float partialTick) {
			super.extractRenderState(animal, state, partialTick);
			if (state instanceof PlanRenderState p) {
				p.flying = !animal.onGround() && !animal.isInWater() && !animal.isPassenger();
			}
		}

		@Override
		public Identifier getTextureLocation(LivingEntityRenderState state) {
			return s.texture(state.isBaby);
		}

		/** At the species' scale, a young one at half of it: the plan has one model for every age. */
		@Override
		protected void scale(LivingEntityRenderState state, PoseStack pose) {
			super.scale(state, pose);
			WildlifeRenderers.scale(pose, s.scale() * (state.isBaby ? 0.5F : 1.0F));
		}
	}

	/** A deer of a species: the deer's model with its kind of antlers, in its coat at its scale. */
	static final class DeerRenderer extends MobRenderer<Deer, DeerRenderState, DeerModel> {
		private final Wildlife.Species s;

		/** {@code s}: the species drawn, for its kind of antlers, its coat and its scale. */
		DeerRenderer(EntityRendererProvider.Context ctx, Wildlife.Species s) {
			super(ctx, new DeerModel(ctx.bakeLayer(DeerModel.layer(s.antlers()))), 0.55F * s.scale());
			this.s = s;
		}

		@Override
		public DeerRenderState createRenderState() {
			return new DeerRenderState();
		}

		@Override
		public void extractRenderState(Deer deer, DeerRenderState state, float partialTick) {
			super.extractRenderState(deer, state, partialTick);
			state.antlers = deer.hasAntlers();
		}

		@Override
		public Identifier getTextureLocation(DeerRenderState state) {
			return s.texture(state.isBaby);
		}

		/** At the species' scale, a fawn at 0.55 of it: the deer has one model for every age. */
		@Override
		protected void scale(DeerRenderState state, PoseStack pose) {
			super.scale(state, pose);
			WildlifeRenderers.scale(pose, s.scale() * (state.isBaby ? 0.55F : 1.0F));
		}
	}
}
