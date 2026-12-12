package dev.terraintool.client;

import java.lang.management.BufferPoolMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

/**
 * Development only (DevPerf): what a run costs besides its frame times. The GPU's span of each frame
 * (driver timestamps as it reaches the start and the end of the game's frame, read back several
 * frames later so nothing waits on them: the time the GPU took, or the CPU took to give it the frame
 * if that was longer), and once a second the Java heap in use, the memory the process has committed
 * (the heap and everything off it: native buffers, the driver's), Java's direct buffers and how busy
 * the process kept the processors; and over the run, each garbage collector's collections and time
 * (for ZGC its "Pauses" are the threads stopped, its "Cycles" the concurrent work).
 */
public final class PerfProbe {
	/** How many frames later a frame's timestamps are read: the GPU is long past it, so no read waits. */
	private static final int RING = 8;
	/** The timestamp queries (OpenGL's names) of the last RING frames' starts and ends; null at first. */
	private static int[] starts, ends;
	/** By slot: its frame's start is stamped and its end not yet; both are stamped and not yet read. */
	private static final boolean[] open = new boolean[RING], pending = new boolean[RING];
	/** The slot of the frame being drawn. */
	private static int slot;
	private static volatile boolean measuring;
	/** Each frame's GPU span, nanoseconds. */
	private static final List<Long> gpu = new ArrayList<>();
	/** Each second's sample, bytes: the heap in use, the process's committed memory, the direct buffers. */
	private static final List<Long> heap = new ArrayList<>(), committed = new ArrayList<>(), direct = new ArrayList<>();
	/** Each second's share (0..1) of all the processors' time that the process used. */
	private static final List<Double> cpu = new ArrayList<>();
	/** Each garbage collector's count of collections and their time (ms) when the run started, by its name. */
	private static final Map<String, long[]> gcAtStart = new LinkedHashMap<>();
	/**
	 * The run's start and end (ms since the epoch), and for the processors' share the last sample's
	 * reading: the process's processor time and when it was taken (both ns; {@code cpuAt} 0 before
	 * the first).
	 */
	private static long startMillis, endMillis, cpuNanos, cpuAt;

	private PerfProbe() {
	}

	/** Starts measuring a run, forgetting what the last one gathered. */
	static void start() {
		gpu.clear();
		heap.clear();
		committed.clear();
		direct.clear();
		cpu.clear();
		cpuAt = 0;
		gcAtStart.clear();
		for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) {
			gcAtStart.put(b.getName(), new long[] { b.getCollectionCount(), b.getCollectionTime() });
		}
		startMillis = System.currentTimeMillis();
		measuring = true;
	}

	/** Ends the run: no more frames are stamped or samples taken. */
	static void stop() {
		measuring = false;
		endMillis = System.currentTimeMillis();
	}

	/** At the start of the game's frame, on the render thread. */
	public static void frameStart() {
		if (!measuring) {
			return;
		}
		if (starts == null) {
			starts = new int[RING];
			ends = new int[RING];
			for (int i = 0; i < RING; i++) {
				starts[i] = GL15.glGenQueries();
				ends[i] = GL15.glGenQueries();
			}
		}
		// The slot's last frame is RING frames old: the GPU is long past it.
		if (pending[slot]) {
			long a = GL33.glGetQueryObjectui64(starts[slot], GL15.GL_QUERY_RESULT), b = GL33.glGetQueryObjectui64(ends[slot], GL15.GL_QUERY_RESULT);
			gpu.add(b - a);
			pending[slot] = false;
		}
		GL33.glQueryCounter(starts[slot], GL33.GL_TIMESTAMP);
		open[slot] = true;
	}

	/** At the end of the game's frame. */
	public static void frameEnd() {
		if (starts == null || !open[slot]) {
			return;
		}
		GL33.glQueryCounter(ends[slot], GL33.GL_TIMESTAMP);
		open[slot] = false;
		pending[slot] = true;
		slot = (slot + 1) % RING;
	}

	/** Once a second while measuring, on the client's thread. */
	static void sample() {
		if (!measuring) {
			return;
		}
		heap.add(ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
		if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
			committed.add(os.getCommittedVirtualMemorySize());
			// The process's processor time since the last sample over all the processors' time.
			// (Not getProcessCpuLoad: on Windows it asks the performance counters, which held a
			// frame up for 70 ms every second.)
			long used = os.getProcessCpuTime(), at = System.nanoTime();
			if (cpuAt != 0 && used >= 0 && at > cpuAt) {
				cpu.add((used - cpuNanos) / (double) (at - cpuAt) / Runtime.getRuntime().availableProcessors());
			}
			cpuNanos = used;
			cpuAt = at;
		}
		for (BufferPoolMXBean b : ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)) {
			if (b.getName().equals("direct")) {
				direct.add(b.getMemoryUsed());
			}
		}
	}

	/** What was measured, into a run's results. */
	static void report(JsonObject json) {
		json.addProperty("startMillis", startMillis);
		json.addProperty("endMillis", endMillis);
		json.add("gpuMs", percentiles(gpu, 1e6));
		System.out.println(String.format("DEVPERF gpu frame %s", summary(json.getAsJsonObject("gpuMs"))));
		JsonObject mem = new JsonObject();
		mem.add("heapMb", stats(heap));
		mem.add("committedMb", stats(committed));
		mem.add("directMb", stats(direct));
		json.add("memory", mem);
		double avgCpu = cpu.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
		json.addProperty("cpuPercent", 100 * avgCpu);
		JsonObject gc = new JsonObject();
		StringBuilder b = new StringBuilder("DEVPERF gc:");
		for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
			long[] s = gcAtStart.getOrDefault(bean.getName(), new long[2]);
			JsonObject g = new JsonObject();
			long n = bean.getCollectionCount() - s[0], ms = bean.getCollectionTime() - s[1];
			g.addProperty("count", n);
			g.addProperty("ms", ms);
			gc.add(bean.getName(), g);
			b.append(String.format(" %s %d (%d ms);", bean.getName(), n, ms));
		}
		json.add("gc", gc);
		System.out.println(b);
		System.out.println(String.format("DEVPERF memory: heap avg %.0f MB, max %.0f MB; committed avg %.0f MB, max %.0f MB; direct max %.0f MB; cpu %.0f%% of all processors",
				mem.getAsJsonObject("heapMb").get("avg").getAsDouble(), mem.getAsJsonObject("heapMb").get("max").getAsDouble(),
				mem.getAsJsonObject("committedMb").get("avg").getAsDouble(), mem.getAsJsonObject("committedMb").get("max").getAsDouble(),
				mem.getAsJsonObject("directMb").get("max").getAsDouble(), 100 * avgCpu));
	}

	/** Count, p50, p90, p99, p99.9, max, mean and standard deviation of values (nanoseconds and the like, divided by unit). */
	static JsonObject percentiles(List<Long> values, double unit) {
		List<Long> v = new ArrayList<>(values);
		Collections.sort(v);
		JsonObject o = new JsonObject();
		int n = v.size();
		o.addProperty("n", n);
		if (n > 0) {
			o.addProperty("p50", v.get(n / 2) / unit);
			o.addProperty("p90", v.get(n * 90 / 100) / unit);
			o.addProperty("p99", v.get(n * 99 / 100) / unit);
			o.addProperty("p999", v.get(Math.min(n - 1, n * 999 / 1000)) / unit);
			o.addProperty("max", v.get(n - 1) / unit);
			double mean = v.stream().mapToLong(Long::longValue).average().orElse(0);
			o.addProperty("avg", mean / unit);
			// The standard deviation, for telling runs apart.
			double sq = 0;
			for (long x : v) {
				sq += (x - mean) * (x - mean);
			}
			o.addProperty("sd", Math.sqrt(sq / n) / unit);
		}
		return o;
	}

	/** Frame times' percentiles (as {@link #percentiles} gives them, in ms) in a line for the log. */
	static String summary(JsonObject p) {
		if (p.get("n").getAsInt() == 0) {
			return "none measured";
		}
		return String.format("p50 %.1f ms, p90 %.1f ms, p99 %.1f ms, max %.1f ms (%d frames)", p.get("p50").getAsDouble(), p.get("p90").getAsDouble(),
				p.get("p99").getAsDouble(), p.get("max").getAsDouble(), p.get("n").getAsInt());
	}

	/** Average, least and most of byte counts, in MB. */
	private static JsonObject stats(List<Long> bytes) {
		JsonObject o = new JsonObject();
		o.addProperty("avg", bytes.stream().mapToLong(Long::longValue).average().orElse(0) / 1048576.0);
		o.addProperty("min", bytes.stream().mapToLong(Long::longValue).min().orElse(0) / 1048576.0);
		o.addProperty("max", bytes.stream().mapToLong(Long::longValue).max().orElse(0) / 1048576.0);
		return o;
	}

	/** The values as a JSON array. */
	static JsonArray array(int[] values) {
		JsonArray a = new JsonArray();
		for (int v : values) {
			a.add(v);
		}
		return a;
	}
}
