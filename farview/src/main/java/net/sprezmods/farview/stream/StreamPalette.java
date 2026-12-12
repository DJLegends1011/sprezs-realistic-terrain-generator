package net.sprezmods.farview.stream;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.LoggerFactory;

/**
 * The numbers the streamed far land gives block states and biomes (StreamServer, StreamClient):
 * each named once (a state as the game writes it, {@code minecraft:grass_block[snowy=false]}; a
 * biome by its id), numbered in the order first used, and never renumbered, so tiles kept on disk
 * by the server and by its players keep their meaning (the game's own numbers change with the mods
 * installed). Kept with them (palette.txt: a line a name, {@code s } or {@code b } before it). Two
 * lists that only grow: a player tells the server how much of each it has and their hash, and
 * keeps its tiles if the server's start alike.
 */
class StreamPalette {
	private final Path file;
	/** The names, by number. */
	private final List<String> states = new ArrayList<>(), biomes = new ArrayList<>();
	/** The hash of the first n names of each list, at n (so a player's shorter lists are checked against the server's). */
	private final List<Long> stateHashes = new ArrayList<>(List.of(0L)), biomeHashes = new ArrayList<>(List.of(0L));
	/** The file open for names to be added to, or null (until the first is, and once closed or cleared). */
	private BufferedWriter out;

	/** The names kept in file, read in the order they were numbered (none if it isn't there). */
	StreamPalette(Path file) {
		this.file = file;
		if (Files.isRegularFile(file)) {
			try {
				for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
					if (line.startsWith("s ")) {
						add(states, stateHashes, line.substring(2));
					} else if (line.startsWith("b ")) {
						add(biomes, biomeHashes, line.substring(2));
					}
				}
			} catch (IOException e) {
				LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't read {}", file, e);
			}
		}
	}

	/** A name added to list, numbered next (the subclass learns what it names). */
	void add(List<String> list, List<Long> hashes, String name) {
		long h = hashes.get(hashes.size() - 1);
		h = (h ^ name.hashCode()) * 0x100000001B3L + name.length();
		list.add(name);
		hashes.add(h);
		named(list == states, list.size() - 1, name);
	}

	/** Name number i of the states (or the biomes) was added. */
	void named(boolean state, int i, String name) {
	}

	/** States, then biomes, numbered so far. */
	synchronized int stateCount() {
		return states.size();
	}

	/** Biomes numbered so far. */
	synchronized int biomeCount() {
		return biomes.size();
	}

	/** The hash of the first states state names and biomes biome names (the player's, if it has as many). */
	synchronized long hash(int states, int biomes) {
		if (states > this.states.size() || biomes > this.biomes.size() || states < 0 || biomes < 0) {
			return 0;
		}
		return stateHashes.get(states) * 31 + biomeHashes.get(biomes);
	}

	/** The hash of every name numbered so far. */
	synchronized long hash() {
		return hash(states.size(), biomes.size());
	}

	/**
	 * Whether a player that says it has the first states state names and biomes biome names, hashing
	 * to hash, has them as these lists start, so the tiles it keeps still mean what they did. Counts
	 * no player could have (negative, or more than there are) never stand, whatever hash comes with
	 * them: they are a player's word, not to be trusted.
	 */
	synchronized boolean startsWith(int states, int biomes, long hash) {
		return states >= 0 && biomes >= 0 && states <= this.states.size() && biomes <= this.biomes.size() && hash(states, biomes) == hash;
	}

	/** The state names from number from to number to. */
	synchronized List<String> states(int from, int to) {
		return new ArrayList<>(states.subList(from, to));
	}

	/** The biome names from number from up to (not including) number to. */
	synchronized List<String> biomes(int from, int to) {
		return new ArrayList<>(biomes.subList(from, to));
	}

	/** Names added from from on, states (or biomes), as they were numbered (a player's from its server). */
	synchronized void extend(boolean state, int from, List<String> names) {
		List<String> list = state ? states : biomes;
		if (from != list.size()) {
			// (Not where this list ends: a gap or a repeat. Those it lacks come again with the next.)
			if (from > list.size()) {
				return;
			}
			names = names.subList(Math.min(names.size(), list.size() - from), names.size());
		}
		for (String n : names) {
			add(list, state ? stateHashes : biomeHashes, n);
			write(state, n);
		}
	}

	/** Everything forgotten (a player whose server's lists no longer start as its own). */
	synchronized void clear() {
		states.clear();
		biomes.clear();
		stateHashes.subList(1, stateHashes.size()).clear();
		biomeHashes.subList(1, biomeHashes.size()).clear();
		cleared();
		try {
			if (out != null) {
				out.close();
				out = null;
			}
			Files.deleteIfExists(file);
		} catch (IOException e) {
			LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't empty {}", file, e);
		}
	}

	/** The lists were emptied. */
	void cleared() {
	}

	/** The number of name, numbered now if it isn't yet (the server's). */
	synchronized int number(boolean state, String name, Map<String, Integer> numbers) {
		Integer n = numbers.get(name);
		if (n == null) {
			List<String> list = state ? states : biomes;
			n = list.size();
			add(list, state ? stateHashes : biomeHashes, name);
			numbers.put(name, n);
			write(state, name);
		}
		return n;
	}

	/** A name added to the file (opened if it isn't) and flushed; one that can't be written is only logged. */
	private void write(boolean state, String name) {
		try {
			if (out == null) {
				Files.createDirectories(file.getParent());
				out = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			}
			out.write(state ? "s " : "b ");
			out.write(name);
			out.write('\n');
			out.flush();
		} catch (IOException e) {
			LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't keep a name in {}", file, e);
		}
	}

	/** The file closed; the names stay in memory. */
	synchronized void close() {
		try {
			if (out != null) {
				out.close();
				out = null;
			}
		} catch (IOException e) {
			// (Closing anyway.)
		}
	}

	/** A state as named (air if the game has no such state now). */
	static BlockState parse(String name) {
		try {
			return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), name, false).blockState();
		} catch (Exception e) {
			return Blocks.AIR.defaultBlockState();
		}
	}

	/** The server's: numbers for states and biomes as its tiles are made. */
	static final class Numbering extends StreamPalette {
		/** The number of each name; and of each of the game's states met, so its name is worked out once. */
		private Map<String, Integer> stateNumbers, biomeNumbers;
		private Map<BlockState, Integer> byState;

		/** The numbering kept in file, read. */
		Numbering(Path file) {
			super(file);
		}

		/** (Made as the first name is read, which is in the superclass's constructor: before this class's fields would be.) */
		private void init() {
			if (stateNumbers == null) {
				stateNumbers = new HashMap<>();
				biomeNumbers = new HashMap<>();
				byState = new HashMap<>();
			}
		}

		/** Each name's number remembered (of a name kept twice, the first). */
		@Override
		void named(boolean state, int i, String name) {
			init();
			(state ? stateNumbers : biomeNumbers).putIfAbsent(name, i);
		}

		/** The number of state s (air for none). */
		synchronized int state(BlockState s) {
			init();
			if (s == null) {
				s = Blocks.AIR.defaultBlockState();
			}
			Integer n = byState.get(s);
			if (n == null) {
				n = number(true, BlockStateParser.serialize(s), stateNumbers);
				byState.put(s, n);
			}
			return n;
		}

		/** The number of the biome with id id. */
		synchronized int biome(String id) {
			init();
			return number(false, id, biomeNumbers);
		}
	}
}
