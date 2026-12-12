package dev.terraintool.client;

import java.lang.foreign.MemorySegment;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import dev.terraintool.world.Native;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Customize screen's pictures of a world, made on a thread of their own: the world opened
 * in the generator (a handle of the screen's, not the game's), what travelling in it takes and
 * its continents around the spawn, then a thumbnail of each of those, nearest the spawn first.
 * A new request supersedes the last one; thumbnails are kept by continent (recipe, seed, scale,
 * size and the types mixed into it), so moving the continents apart, or turning one type off,
 * reuses the rest.
 */
final class ContinentPreviews implements AutoCloseable {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");
	/** The map's pixels across. */
	static final int MAP_PX = 256;
	/** Spans the map can show (blocks): the smallest that holds a few continents and the sea between. */
	private static final int[] SPANS = { 8_000, 12_000, 16_000, 24_000, 32_000, 48_000, 64_000, 96_000, 128_000, 192_000 };
	/** How many of the continents' grid pitches the map spans at least. */
	private static final float SPAN_PITCHES = 3.2f;

	/**
	 * A world laid out around its spawn continent (centred on it), and what travelling in it takes
	 * (blocks). {@code generation}: the request it answers. {@code continent} and {@code sea}: the
	 * typical continent's side, and the sea from one to its nearest neighbour. {@code pitch}: the
	 * spacing of the grid the continents are placed on. {@code span}: the side of the square the
	 * map shows, and (cx, cz) its middle, the spawn continent's. {@code placed}: the continents
	 * that reach into that square, nearest its middle first, 400 at most. {@code partners}: for each
	 * of them, in the same order, the types mixed into it (their recipes' indices; none with one
	 * biome per continent).
	 */
	record Layout(int generation, float continent, float sea, float pitch, int span, int cx, int cz, List<Native.Placed> placed, List<int[]> partners) {
	}

	/**
	 * A continent's thumbnail, {@code w} × {@code w} RGBA: {@code placed} is the continent, and
	 * {@code generation} the request whose layout it is in.
	 */
	record Thumb(int generation, Native.Placed placed, int w, byte[] rgba) {
	}

	/** A request that failed: which one, and the generator's message (the error's own, if a call threw). */
	record Failed(int generation, String message) {
	}

	private final Native lib;
	/** The one thread everything here is made on, a request at a time. */
	private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "SRTG preview");
		t.setDaemon(true);
		return t;
	});
	/** The newest request's number; work on an older one is given up. */
	private final AtomicInteger generation = new AtomicInteger();
	/** What the worker has made and the screen hasn't taken yet ({@link #poll}). */
	private final ConcurrentLinkedQueue<Object> results = new ConcurrentLinkedQueue<>();
	/** Thumbnails made so far (the worker's own). */
	private final Map<String, byte[]> thumbs = new LinkedHashMap<>(256, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
			return size() > 400;
		}
	};
	/** The world open now, and what it was opened from (the worker's own). */
	private MemorySegment handle;
	private String opened;

	/** Previews made with the generator's library; no world is opened before the first request. */
	ContinentPreviews(Native lib) {
		this.lib = lib;
	}

	/** Lays out the world (a definition, a seed, its continent scale) and starts its thumbnails; returns the request's generation. */
	int request(String json, long seed, double scale) {
		int gen = generation.incrementAndGet();
		worker.execute(() -> run(gen, json, seed, scale));
		return gen;
	}

	/** The next result ({@link Layout}, {@link Thumb} or {@link Failed}), or null. */
	Object poll() {
		return results.poll();
	}

	/** A thumbnail of a continent of recipe {@code k} rolled with {@code seed} in the world open now, w × w RGBA, and its side (blocks) in {@code size[0]}. */
	CompletableFuture<byte[]> recipe(int k, int seed, int w, int[] size) {
		return CompletableFuture.supplyAsync(() -> handle == null ? null : lib.previewRecipe(handle, k, seed, w, size), worker);
	}

	/** Whether a newer request (or the close) has come since request {@code gen}. */
	private boolean stale(int gen) {
		return gen != generation.get();
	}

	/**
	 * One request, on the worker: opens the world unless it is the one open already, sends its
	 * {@link Layout} (the map the smallest of {@link #SPANS} that holds {@link #SPAN_PITCHES}
	 * pitches, centred on the spawn continent), then a {@link Thumb} of each continent on it, made
	 * or kept from before; or a {@link Failed}. Given up as soon as the request is stale.
	 */
	private void run(int gen, String json, long seed, double scale) {
		if (stale(gen)) {
			return;
		}
		try {
			String key = seed + "\n" + json;
			if (!key.equals(opened)) {
				MemorySegment h = lib.open(json, seed, -64, 1088);
				if (h.address() == 0) {
					results.add(new Failed(gen, lib.lastError()));
					return;
				}
				if (handle != null) {
					lib.close(handle);
				}
				handle = h;
				opened = key;
			}
			float[] t = lib.travel(handle);
			if (t == null) {
				results.add(new Failed(gen, lib.lastError()));
				return;
			}
			float pitch = t[2];
			int span = SPANS[SPANS.length - 1];
			for (int s : SPANS) {
				if (s >= SPAN_PITCHES * pitch) {
					span = s;
					break;
				}
			}
			// The spawn continent (cell 0, 0) in the middle.
			int cx = 0, cz = 0;
			for (Native.Placed p : lib.layout(handle, -pitch, -pitch, pitch, pitch, 64)) {
				if (p.i() == 0 && p.j() == 0) {
					cx = p.x() + p.size() / 2;
					cz = p.z() + p.size() / 2;
				}
			}
			float h = span / 2f;
			List<Native.Placed> placed = lib.layout(handle, cx - h, cz - h, cx + h, cz + h, 400);
			List<int[]> partners = new java.util.ArrayList<>();
			for (Native.Placed p : placed) {
				partners.add(lib.partners(handle, p.i(), p.j()));
			}
			results.add(new Layout(gen, t[0], t[1], pitch, span, cx, cz, placed, partners));
			for (int n = 0; n < placed.size(); n++) {
				if (stale(gen)) {
					return;
				}
				Native.Placed p = placed.get(n);
				int w = Math.clamp(Math.round((float) p.size() / span * MAP_PX), 32, 192);
				String k = p.recipe() + ":" + p.seed() + ":" + scale + ":" + w + ":" + java.util.Arrays.toString(partners.get(n));
				byte[] rgba = thumbs.get(k);
				if (rgba == null) {
					rgba = lib.previewCell(handle, p.i(), p.j(), w);
					if (rgba == null) {
						continue;
					}
					thumbs.put(k, rgba);
				}
				results.add(new Thumb(gen, p, w, rgba));
			}
		} catch (RuntimeException e) {
			LOGGER.warn("SRTG preview failed", e);
			results.add(new Failed(gen, String.valueOf(e.getMessage())));
		}
	}

	/** Gives up the request in hand, closes the world open (on the worker, after it) and ends the worker. */
	@Override
	public void close() {
		generation.incrementAndGet();
		worker.execute(() -> {
			if (handle != null) {
				lib.close(handle);
				handle = null;
			}
		});
		worker.shutdown();
	}
}
