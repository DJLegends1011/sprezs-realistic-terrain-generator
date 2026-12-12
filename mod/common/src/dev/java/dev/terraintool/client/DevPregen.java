package dev.terraintool.client;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.terraintool.client.mixin.ServerChunkCacheInvoker;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Development only (DevPerf's pregen mode): makes every chunk within a radius of a point on the
 * integrated server, as a pre-generator (Chunky) would, and hands each to Voxy if it is installed
 * (as Voxy has Chunky do): Voxy draws only chunks it has been given, so its far view of new land
 * needs them made first. Radius by radius (the inner disc, then each ring out to the next), each in
 * the order of a Hilbert curve over its square: a ring swept round the spawn would pass every
 * continent in turn each time round and rebuild them over and over (the generator keeps eight).
 * Reports the time to each radius.
 */
final class DevPregen {
	/** Chunks asked for and not yet made, at most. */
	private static final int IN_FLIGHT = Math.max(16, Runtime.getRuntime().availableProcessors() * 2);
	/**
	 * Sections Voxy may have waiting before no more chunks are asked for: it keeps each waiting
	 * chunk's sections, so a backlog would fill the heap; and the time to a radius is then the time
	 * until Voxy has it.
	 */
	private static final int VOXY_BACKLOG = 20_000;
	/** The share of the heap in use above which no more chunks are asked for, until it falls. */
	private static final double HEAP_LIMIT = 0.75;
	/** Chunks asked for in one tick at most, so a tick stays short. */
	private static final int PER_TICK = 4 * IN_FLIGHT;
	/**
	 * The chunk at the centre, which of the radii is being made (an index into {@link #radii}), and
	 * the side of the square its curve runs over, in chunks: the least power of two above twice the
	 * radius (0 for a radius of 0, which makes nothing).
	 */
	private static int cx, cz, phase, side;
	/** How far along the radius's curve the asking has got: the next cell to look at. */
	private static long d;
	/** The radii to make, in chunks, the least first. */
	private static int[] radii = {};
	/** Chunks asked for and not yet back (made or not). */
	private static final AtomicInteger inFlight = new AtomicInteger();
	/** Chunks made so far, and those asked for that came back as none. */
	private static final AtomicLong made = new AtomicLong(), failed = new AtomicLong();
	/** Started with radii still to make; every radius made (read by DevPerf on the client's thread). */
	private static volatile boolean running, complete;
	/** Whether every chunk of the radius being made has been asked for. */
	private static boolean issuedPhase;
	/** Server ticks in which nothing was asked for, the heap or Voxy's backlog being too full. */
	private static long held;
	/** When it started and when progress was last logged (every 10 s), by {@link System#nanoTime()}. */
	private static long startNanos, lastLog;
	/** Each radius finished: the radius (chunks), the milliseconds from the start, the chunks made by then. */
	private static final List<long[]> milestones = new ArrayList<>();
	/**
	 * Voxy's methods, found by name if it is installed: the one a made chunk is handed to, and the
	 * three that lead to how much it has still to take in. {@code voxyIngest} and
	 * {@code voxyTaskCount} are null without Voxy.
	 */
	private static Method voxyIngest, voxyInstance, voxyIngestService, voxyTaskCount;

	private DevPregen() {
	}

	/** Starts on the server's thread, about chunk (x, z). */
	static void start(MinecraftServer server, int chunkX, int chunkZ, int[] radiiChunks) {
		cx = chunkX;
		cz = chunkZ;
		radii = radiiChunks.clone();
		java.util.Arrays.sort(radii);
		phase = 0;
		startPhase();
		findVoxy();
		startNanos = lastLog = System.nanoTime();
		running = true;
	}

	/** Whether every radius has been made (false until started). */
	static boolean done() {
		return complete;
	}

	/** Sets up the radius {@code phase} says: its curve's square, from the curve's start. */
	private static void startPhase() {
		int r = radii[phase];
		side = Integer.highestOneBit(Math.max(1, 2 * r + 1) - 1) << 1;
		d = 0;
		issuedPhase = false;
	}

	/** Each server tick: asks for more chunks while there is room, and notes radii finished. */
	static void tick(MinecraftServer server) {
		if (!running) {
			return;
		}
		ServerLevel level = server.overworld();
		int r = radii[phase], inner = phase == 0 ? -1 : radii[phase - 1];
		long r2 = (long) r * r, inner2 = inner < 0 ? -1 : (long) inner * inner;
		long cells = (long) side * side;
		Runtime rt = Runtime.getRuntime();
		boolean full = rt.totalMemory() - rt.freeMemory() > HEAP_LIMIT * rt.maxMemory();
		boolean hold = full || voxyTasks() > VOXY_BACKLOG;
		if (hold) {
			held++;
		}
		int asked = 0;
		while (!issuedPhase && !hold && inFlight.get() < IN_FLIGHT && asked < PER_TICK) {
			if (d >= cells) {
				issuedPhase = true;
				break;
			}
			int[] xy = hilbert(side, d++);
			int dx = xy[0] - side / 2, dz = xy[1] - side / 2;
			long d2 = (long) dx * dx + (long) dz * dz;
			if (d2 > r2 || d2 <= inner2) {
				continue;
			}
			inFlight.incrementAndGet();
			asked++;
			// The chunk's own ticket: a timed one that only starts timing once the chunk is made, so
			// it is kept until then and let go a tick later. (The ticket asking for it adds lasts a
			// tick whether or not the chunk is made: most were dropped half made.)
			level.getChunkSource().addTicketWithRadius(TicketType.SPAWN_SEARCH, new ChunkPos(cx + dx, cz + dz), 0);
			// Not getChunkFuture: on this thread it waits for the chunk (ServerChunkCacheInvoker).
			((ServerChunkCacheInvoker) level.getChunkSource()).terraintool$getChunkFutureMainThread(cx + dx, cz + dz, ChunkStatus.FULL, true).whenComplete((result, error) -> {
				LevelChunk chunk = error == null && result != null && result.orElse(null) instanceof LevelChunk c ? c : null;
				if (chunk != null) {
					made.incrementAndGet();
					ingest(chunk);
				} else {
					failed.incrementAndGet();
				}
				inFlight.decrementAndGet();
			});
		}
		long now = System.nanoTime();
		if (now - lastLog > 10_000_000_000L) {
			lastLog = now;
			double s = (now - startNanos) / 1e9;
			System.out.println(String.format("DEVPERF pregen %.0f s: %d chunks (%.0f a second), radius %d, %d sections waiting for Voxy, heap %d MB, held back %d ticks",
					s, made.get(), made.get() / s, r, voxyTasks(), (rt.totalMemory() - rt.freeMemory()) >> 20, held));
		}
		if (issuedPhase && inFlight.get() == 0 && voxyTasks() == 0) {
			long ms = (now - startNanos) / 1_000_000;
			milestones.add(new long[] { r, ms, made.get() });
			System.out.println(String.format("DEVPERF pregen radius %d done after %.1f s: %d chunks made, %d failed", r, ms / 1000.0, made.get(), failed.get()));
			if (++phase < radii.length) {
				startPhase();
			} else {
				running = false;
				complete = true;
			}
		}
	}

	/** Voxy's ingest tasks still to do, the sections {@link #VOXY_BACKLOG} counts (0 without Voxy). */
	static int voxyTasks() {
		if (voxyTaskCount == null) {
			return 0;
		}
		try {
			Object instance = voxyInstance.invoke(null);
			return instance == null ? 0 : (int) voxyTaskCount.invoke(voxyIngestService.invoke(instance));
		} catch (ReflectiveOperationException | RuntimeException e) {
			return 0;
		}
	}

	/**
	 * What was made, into a run's results (as "pregen"): the time to each radius, the chunks made
	 * and failed, whether Voxy was given them, and the ticks held back.
	 */
	static void report(JsonObject json) {
		JsonArray a = new JsonArray();
		for (long[] m : milestones) {
			JsonObject o = new JsonObject();
			o.addProperty("radius", m[0]);
			o.addProperty("seconds", m[1] / 1000.0);
			o.addProperty("chunks", m[2]);
			a.add(o);
		}
		JsonObject p = new JsonObject();
		p.add("milestones", a);
		p.addProperty("made", made.get());
		p.addProperty("failed", failed.get());
		p.addProperty("voxy", voxyIngest != null);
		p.addProperty("ticksHeldBack", held);
		json.add("pregen", p);
	}

	/** Hands a made chunk to Voxy, if it is installed. If Voxy refuses one, it is given no more. */
	private static void ingest(LevelChunk chunk) {
		if (voxyIngest != null) {
			try {
				voxyIngest.invoke(null, chunk);
			} catch (ReflectiveOperationException | RuntimeException e) {
				System.out.println("DEVPERF Voxy refused a chunk: " + e);
				voxyIngest = null;
			}
		}
	}

	/** Looks up Voxy's methods by name (the mod isn't built against it); without Voxy there are none. */
	private static void findVoxy() {
		try {
			voxyIngest = Class.forName("me.cortex.voxy.common.world.service.VoxelIngestService").getMethod("tryAutoIngestChunk", LevelChunk.class);
			voxyInstance = Class.forName("me.cortex.voxy.commonImpl.VoxyCommon").getMethod("getInstance");
			voxyIngestService = Class.forName("me.cortex.voxy.commonImpl.VoxyInstance").getMethod("getIngestService");
			voxyTaskCount = Class.forName("me.cortex.voxy.common.world.service.VoxelIngestService").getMethod("getTaskCount");
			System.out.println("DEVPERF pregen hands each chunk to Voxy");
		} catch (ReflectiveOperationException e) {
			voxyIngest = null;
			voxyTaskCount = null;
		}
	}

	/** The d'th cell of a Hilbert curve over a square n cells across (n a power of two). */
	private static int[] hilbert(int n, long d) {
		int x = 0, y = 0;
		long t = d;
		for (int s = 1; s < n; s *= 2) {
			int rx = (int) (1 & (t / 2)), ry = (int) (1 & (t ^ rx));
			if (ry == 0) {
				if (rx == 1) {
					x = s - 1 - x;
					y = s - 1 - y;
				}
				int k = x;
				x = y;
				y = k;
			}
			x += s * rx;
			y += s * ry;
			t /= 4;
		}
		return new int[] { x, y };
	}
}
