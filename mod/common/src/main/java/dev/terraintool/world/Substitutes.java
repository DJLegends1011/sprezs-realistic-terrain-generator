package dev.terraintool.world;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The generator writes the newest Minecraft's blocks (it is the same on every branch); a block this
 * version doesn't have is swapped for the nearest one it does, by {@code substitutes.json}'s
 * "blocks" (its "textures" and "ids" are for {@code tools/older_content.py}, which rewrote the
 * mod's own models and data for this version). The swapped block keeps the properties it shares
 * with the original (a log's axis, a slab's type). In a world of vanilla blocks alone, "vanilla_blocks"
 * goes first: there a block must not become one of the mod's.
 */
public final class Substitutes {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");
	private static final Map<String, String> BLOCKS = load("blocks");
	private static final Map<String, String> VANILLA = load("vanilla_blocks");

	private Substitutes() {
	}

	private static Map<String, String> load(String table) {
		Map<String, String> m = new HashMap<>();
		try (InputStream in = Substitutes.class.getResourceAsStream("/terraintool/substitutes.json")) {
			if (in != null) {
				JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
				if (o.has(table)) {
					o.getAsJsonObject(table).entrySet().forEach(e -> m.put(e.getKey(), e.getValue().getAsString()));
				}
			}
		} catch (Exception e) {
			LOGGER.error("Couldn't read the block substitutes", e);
		}
		return m;
	}

	/** A block state as the generator (or a tree in the library) names it, in this version's blocks. */
	public static BlockState parse(String text) throws CommandSyntaxException {
		return parse(text, false);
	}

	/** The same, in a world of vanilla blocks alone when {@code vanillaOnly}. */
	public static BlockState parse(String text, boolean vanillaOnly) throws CommandSyntaxException {
		int bracket = text.indexOf('[');
		String id = bracket < 0 ? text : text.substring(0, bracket);
		String to = vanillaOnly && VANILLA.containsKey(id) ? VANILLA.get(id) : BLOCKS.get(id);
		if (to == null) {
			return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), text, false).blockState();
		}
		BlockState s = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), to, false).blockState();
		if (bracket < 0) {
			return s;
		}
		Block block = s.getBlock();
		for (String kv : text.substring(bracket + 1, text.length() - 1).split(",")) {
			int eq = kv.indexOf('=');
			if (eq < 0) {
				continue;
			}
			Property<?> p = block.getStateDefinition().getProperty(kv.substring(0, eq).trim());
			if (p != null) {
				s = with(s, p, kv.substring(eq + 1).trim());
			}
		}
		return s;
	}

	private static <T extends Comparable<T>> BlockState with(BlockState s, Property<T> p, String value) {
		return p.getValue(value).map(v -> s.setValue(p, v)).orElse(s);
	}
}
