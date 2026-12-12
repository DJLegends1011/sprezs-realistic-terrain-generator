package dev.terraintool.client;

import java.util.Map;
import java.util.function.Function;

import dev.terraintool.TerrainTool;
import dev.terraintool.block.LayerBlock;
import dev.terraintool.platform.ClientRegistrar;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Which of the mod's blocks are drawn with holes in them (plants, foliage, the grass layer's
 * fringe). 26.x picks each quad's layer from its texture, so the mod never says; this version
 * draws a whole block in one layer, said up front. So once the models are baked, each of the mod's
 * blocks whose quads use a texture with see-through pixels is drawn cut out (with mipmaps for
 * leaves and layers, as vanilla's leaves and grass block are).
 */
public final class RenderLayers {
	private static boolean assigned;

	private RenderLayers() {
	}

	/** Once, when the client's models are first ready (its first tick). */
	static void assign(ClientRegistrar registrar) {
		if (assigned) {
			return;
		}
		assigned = true;
		BlockRenderDispatcher blocks = Minecraft.getInstance().getBlockRenderer();
		int cut = 0;
		for (Block block : BuiltInRegistries.BLOCK) {
			RenderType type = layer(block, blocks::getBlockModel);
			if (type != null) {
				registrar.renderLayer(type, block);
				cut++;
			}
		}
		org.slf4j.LoggerFactory.getLogger("terraintool").info("{} of the mod's blocks drawn cut out", cut);
		// A world already drawn (the loading screen can linger while one opens) was built with the
		// old layers: built again with these.
		Minecraft mc = Minecraft.getInstance();
		if (mc.level != null) {
			mc.levelRenderer.allChanged();
		}
	}

	/**
	 * The layer one of the mod's blocks is drawn in, from its models' textures: cut out if any has
	 * see-through pixels (with mipmaps for leaves and layers, as vanilla's leaves and grass block),
	 * else null (solid; and for other mods' blocks).
	 */
	public static RenderType layer(Block block, Function<BlockState, BakedModel> models) {
		if (!BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals(TerrainTool.MOD_ID)) {
			return null;
		}
		for (BlockState state : block.getStateDefinition().getPossibleStates()) {
			BakedModel model = models.apply(state);
			if (model == null) {
				continue;
			}
			for (Direction side : SIDES) {
				for (BakedQuad quad : model.getQuads(state, side, RANDOM)) {
					SpriteContents sprite = quad.getSprite().contents();
					if (HOLES.computeIfAbsent(sprite.name(), n -> hasHoles(sprite))) {
						return block instanceof LeavesBlock || block instanceof LayerBlock ? RenderType.cutoutMipped() : RenderType.cutout();
					}
				}
			}
		}
		return null;
	}

	private static final Direction[] SIDES = { null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST };
	private static final RandomSource RANDOM = RandomSource.create(0);
	private static final Map<ResourceLocation, Boolean> HOLES = new java.util.concurrent.ConcurrentHashMap<>();

	private static boolean hasHoles(SpriteContents sprite) {
		for (int y = 0; y < sprite.height(); y++) {
			for (int x = 0; x < sprite.width(); x++) {
				if (sprite.isTransparent(0, x, y)) {
					return true;
				}
			}
		}
		return false;
	}
}
