package dev.terraintool.world;

import dev.terraintool.TerrainTool;
import dev.terraintool.block.SmoothGround;
import dev.terraintool.platform.Events;
import dev.terraintool.platform.Platform;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Whether the world a player joins has blocky terrain (its definition's {@code terrain}, blocky or
 * vanilla), said by the server as the player joins, whatever world it runs (one not of continents
 * has smooth snow): in such a world nothing is smooth
 * ({@link SmoothGround#blockyWorld}), and the player's client must walk on snow as the server
 * does, or the server would correct every step. The loader carries it
 * ({@link Platform#sendBlockyTerrain}); the client's loader code sets {@link SmoothGround#blockyWorld}
 * when it comes. Joining a server that says nothing (one without SRTG), the client takes the
 * ground as blocky ({@link SmoothGround#joined}).
 */
public record BlockyTerrain(boolean on) implements CustomPacketPayload {
	/** The message's id ({@code terraintool:blocky_terrain}): what the loaders register and send it by. */
	public static final Type<BlockyTerrain> TYPE = new Type<>(TerrainTool.id("blocky_terrain"));
	/** How it is written and read: one boolean. */
	public static final StreamCodec<FriendlyByteBuf, BlockyTerrain> CODEC = StreamCodec.of((buf, v) -> buf.writeBoolean(v.on), buf -> new BlockyTerrain(buf.readBoolean()));

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}

	/** Has the server tell every player who joins whether its terrain is blocky (called once, as the mod starts). */
	public static void register() {
		Events.PLAYER_JOIN.add(player -> Platform.get().sendBlockyTerrain(player, new BlockyTerrain(SmoothGround.blockyWorld)));
	}
}
