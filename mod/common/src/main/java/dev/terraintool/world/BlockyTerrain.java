package dev.terraintool.world;

import dev.terraintool.TerrainTool;
import dev.terraintool.block.SmoothGround;
import dev.terraintool.platform.Events;
import dev.terraintool.platform.Platform;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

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
public record BlockyTerrain(boolean on) {
	/** The channel it goes on. */
	public static final ResourceLocation ID = TerrainTool.id("blocky_terrain");

	/** Writes it: one boolean. */
	public void write(FriendlyByteBuf buf) {
		buf.writeBoolean(on);
	}

	/** Reads one. */
	public static BlockyTerrain read(FriendlyByteBuf buf) {
		return new BlockyTerrain(buf.readBoolean());
	}

	/** Has the server tell every player who joins whether its terrain is blocky (called once, as the mod starts). */
	public static void register() {
		Events.PLAYER_JOIN.add(player -> Platform.get().sendBlockyTerrain(player, new BlockyTerrain(SmoothGround.blockyWorld)));
	}
}
