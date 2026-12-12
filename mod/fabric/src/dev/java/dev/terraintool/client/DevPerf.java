package dev.terraintool.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.terraintool.compat.LodFeedStats;
import dev.terraintool.world.Profile;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.player.LocalPlayer;
import net.sprezmods.farview.ui.FarKeys;
import net.sprezmods.farview.FarView;

/**
 * Development only, with {@code -Dterraintool.devshots=true} and a {@code devperf.flag} file in the
 * game directory. Its text: seconds, the flying speed multiple and the render distance (60 4 12 if
 * empty), then any of
 * <ul>
 * <li>{@code mode=fly} (the default): flies straight east through new land at that speed, high over
 * it, and reports how smooth it was: its frames (how long each took to come; one over 50 ms is a
 * stutter the player sees), the client's ticks, frames a second, how far ahead the land had come in
 * (whether generation kept up), how many chunks came in a second and how many the client asked for
 * (it asks for as many as it can take in, by how long the last took), the server's tick times, and
 * where chunk generation's time went (with {@code -Dterraintool.profile=true});
 * <li>{@code mode=pan}: hovers and turns once round over the seconds, for what a far view costs to
 * draw with nothing coming in;
 * <li>{@code mode=fill}: hovers looking east until Distant Horizons has had no far terrain fed it for
 * {@code idle=} seconds (20), or the seconds are up, for how long its view takes to fill;
 * <li>{@code mode=pregen}: hovers while every chunk within {@code radius=} chunks (several, separated
 * by commas, for the time to each) is made and handed to Voxy ({@link DevPregen}), the seconds a limit.
 * </ul>
 * and {@code at=x,y,z} (to start above that ground rather than where the player is; {@code view=keep}
 * to stay where the save has the player, facing as they were), {@code height=}
 * blocks above it (80), {@code pitch=} degrees down (10), {@code settle=} seconds to hover before
 * measuring, {@code shots=} seconds into the run to save screenshots at ({@code screenshots/bench_<label>_<s>s.png}),
 * {@code label=} and {@code out=} (a file for the results as JSON, besides the log's lines). Every
 * mode also reports the GPU's time a frame, the heap, the memory committed, the garbage collectors'
 * work and the processors' load ({@link PerfProbe}), and which far-view mod drew ({@code lod=} for
 * its distance, as the harness set it: {@code tools/bench.py}). Then quits.
 */
public final class DevPerf {
	/** What a run does and measures: the flag's {@code mode=} (see the class comment). */
	private enum Mode { FLY, PAN, FILL, PREGEN }

	private static Mode mode = Mode.FLY;
	/**
	 * The flag's first three numbers: the seconds to measure for, the flying speed as a multiple of
	 * the game's, and the render distance in chunks.
	 */
	private static int seconds = 60, speed = 4, distance = 12;
	/**
	 * The flag's {@code settle=} (seconds), {@code height=} (blocks), {@code pitch=} (degrees down),
	 * {@code idle=} (seconds) and {@code lod=} (the far-view mod's distance in chunks, which is only
	 * reported).
	 */
	private static int settle, height = 80, pitch = 10, idle = 20, lod;
	/**
	 * The flag's {@code at=} (x, y, z; null to start where the player is), {@code radius=} (pregen's
	 * radii, chunks) and {@code shots=} (seconds into the run).
	 */
	private static int[] at, radii = { 256 }, shots = {};
	/** The far view's tuning steps (seconds, action), and the last done. */
	private static final java.util.List<String[]> TUNE = new java.util.ArrayList<>();
	private static int tuneDone;
	static {
		String steps = System.getProperty("sprezfarview.devTune", "");
		for (String step : steps.split(",")) {
			if (step.contains(":")) {
				TUNE.add(step.split(":", 2));
			}
		}
	}
	/**
	 * The flag's {@code label=} (it names the run in the log, the results and the screenshots) and
	 * {@code out=} (the results' file, from the game directory; null for none).
	 */
	private static String label = "run", out;
	/** Whether the player keeps the way the save has them facing (view=keep). */
	private static boolean keepView;
	/**
	 * Client ticks counted in the world (no screen open but the far view's tuning), the tick the
	 * measuring starts at (six seconds in, and the settling after that) and the tick it ends at, at
	 * the latest.
	 */
	private static int tick, start = 120, end;
	/** The time of the last client tick counted ({@link System#nanoTime()}). */
	private static long lastTick;
	/**
	 * While measuring, in nanoseconds: the time from each client tick to the next, from each frame
	 * to the next, and each server tick's length (added on the server's thread).
	 */
	private static final List<Long> gaps = new ArrayList<>(), frames = new ArrayList<>(), serverTicks = Collections.synchronizedList(new ArrayList<>());
	/** When the last frame's world was drawn ({@link System#nanoTime()}), 0 before the first. */
	private static long lastFrame;
	/** When frames over 25 ms ended (ms since the epoch) and how long they took (ns), for a profiler's samples. */
	private static final List<long[]> slow = new ArrayList<>();
	/**
	 * Each second's samples: the game's count of frames a second, and the chunks in ahead of the
	 * player ({@link #loadedAhead}).
	 */
	private static final List<Integer> fps = new ArrayList<>(), ahead = new ArrayList<>();
	/** Each second's sample of the chunks a tick the client asks the server for. */
	private static final List<Float> asked = new ArrayList<>();
	/** The screenshots saved, by file name. */
	private static final List<String> saved = new ArrayList<>();
	/** Chunks that came in to the client while measuring. */
	private static int chunksIn;
	/** When the server tick under way began ({@link System#nanoTime()}); written on the server's thread. */
	private static volatile long serverStart;
	/** Whether the run is being measured: read on the server's thread too. */
	private static volatile boolean measuring;
	/** The time of the first client tick counted, and of the measuring's start ({@link System#nanoTime()}). */
	private static long joinNanos, startNanos;
	/** The render distance and the inactivity frame limit the options had, put back at the end. */
	private static int oldDistance;
	private static net.minecraft.client.InactivityFpsLimit oldInactivity;

	private DevPerf() {
	}

	/** Whether the flag file ({@code devperf.flag}) is in the game directory. Reads its settings if so. */
	public static boolean wanted(Path gameDir) {
		Path flag = gameDir.resolve("devperf.flag");
		if (!Files.exists(flag)) {
			return false;
		}
		try {
			int positional = 0;
			for (String t : Files.readString(flag).trim().split("\\s+")) {
				if (t.isEmpty()) {
					continue;
				}
				int eq = t.indexOf('=');
				if (eq < 0) {
					int v = Integer.parseInt(t);
					switch (positional++) {
						case 0 -> seconds = v;
						case 1 -> speed = v;
						case 2 -> distance = v;
						default -> { }
					}
					continue;
				}
				String key = t.substring(0, eq), value = t.substring(eq + 1);
				switch (key) {
					case "mode" -> mode = Mode.valueOf(value.toUpperCase(java.util.Locale.ROOT));
					case "at" -> at = ints(value);
					case "height" -> height = Integer.parseInt(value);
					case "pitch" -> pitch = Integer.parseInt(value);
					case "settle" -> settle = Integer.parseInt(value);
					case "idle" -> idle = Integer.parseInt(value);
					case "lod" -> lod = Integer.parseInt(value);
					case "radius" -> radii = ints(value);
					case "shots" -> shots = ints(value);
					case "label" -> label = value;
					case "out" -> out = value;
					case "view" -> keepView = value.equals("keep");
					default -> System.out.println("DEVPERF unknown setting " + t);
				}
			}
		} catch (Exception e) {
			System.out.println("DEVPERF flag unreadable, using what was read: " + e);
		}
		start = 120 + settle * 20;
		end = start + seconds * 20;
		return true;
	}

	private static int[] ints(String csv) {
		return java.util.Arrays.stream(csv.split(",")).mapToInt(Integer::parseInt).toArray();
	}

	/**
	 * Has the run go on the client's ticks, and listens for what it measures: chunks coming in to the
	 * client, each frame's world drawn, and the server's ticks (which also drive DevPregen in its mode).
	 */
	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(DevPerf::tick);
		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
			if (measuring) {
				chunksIn++;
			}
		});
		LevelRenderEvents.END_MAIN.register(context -> {
			long now = System.nanoTime();
			if (measuring && lastFrame != 0) {
				frames.add(now - lastFrame);
				if (now - lastFrame > 25_000_000L && slow.size() < 500) {
					slow.add(new long[] { System.currentTimeMillis(), now - lastFrame });
				}
			}
			lastFrame = now;
		});
		ServerTickEvents.START_SERVER_TICK.register(s -> serverStart = System.nanoTime());
		ServerTickEvents.END_SERVER_TICK.register(s -> {
			if (measuring) {
				serverTicks.add(System.nanoTime() - serverStart);
				if (mode == Mode.PREGEN) {
					DevPregen.tick(s);
				}
			}
		});
	}

	/**
	 * The run, a client tick at a time. Three seconds into the world it sets the render distance and
	 * the game up (creative, noon, clear) and puts the player in place; a second later the player
	 * flies; at {@code start} the measuring begins. While it runs it takes the tick's gap and each
	 * second's samples, saves the shots due, turns the player (pan), does the far view's tuning steps
	 * and holds forward and sprint (fly). When the run is over it puts the options back, reports and
	 * quits the game.
	 */
	private static void tick(Minecraft mc) {
		LocalPlayer p = mc.player;
		if (p == null || mc.gui.screen() != null && !FarKeys.tuning(mc.gui.screen())) {
			return;
		}
		tick++;
		long now = System.nanoTime();
		if (tick == 1) {
			joinNanos = now;
		}
		if (tick == 60) {
			oldDistance = mc.options.renderDistance().get();
			mc.options.renderDistance().set(distance);
			// Keys pressed from here aren't the player's input: the game would think them away
			// and hold itself to 30 frames a second.
			oldInactivity = mc.options.inactivityFpsLimit().get();
			mc.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
			// The server sends chunks as far as the client last said it sees: tell it.
			mc.options.broadcastOptions();
			p.connection.sendCommand("gamemode creative");
			p.connection.sendCommand("time set noon");
			p.connection.sendCommand("weather clear");
			if (keepView) {
				p.connection.sendCommand(String.format("tp @s ~ ~%d ~ ~ ~", height));
			} else if (at != null) {
				p.connection.sendCommand(String.format("tp @s %d %d %d -90 %d", at[0], at[1] + height, at[2], pitch));
			} else {
				p.connection.sendCommand(String.format("tp @s ~ ~%d ~ -90 %d", height, pitch));
			}
		}
		if (tick == 80) {
			p.getAbilities().flying = true;
			p.getAbilities().setFlyingSpeed(0.05F * speed);
			p.onUpdateAbilities();
		}
		if (tick == start) {
			lastTick = now;
			startNanos = now;
			PerfProbe.start();
			measuring = true;
			logSodiumPages();
			if (mode == Mode.PREGEN) {
				int x = p.chunkPosition().x(), z = p.chunkPosition().z();
				mc.getSingleplayerServer().execute(() -> DevPregen.start(mc.getSingleplayerServer(), x, z, radii));
			}
		}
		boolean running = measuring && tick > start;
		if (running) {
			gaps.add(now - lastTick);
			if (tick % 20 == 0) {
				fps.add(mc.getFps());
				ahead.add(loadedAhead(mc, p));
				asked.add(chunksAskedFor(mc));
				PerfProbe.sample();
			}
			int t = tick - start;
			for (int s : shots) {
				if (t == Math.max(1, s * 20)) {
					shoot(mc, s + "s");
				}
			}
			if (mode == Mode.PAN) {
				p.setYRot(-90 + 360f * t / (seconds * 20));
				p.setXRot(pitch);
			}
			// The far view's tuning, scripted (-Dsprezfarview.devTune=seconds:action,...;
			// shot=name saves a screenshot).
			for (String[] step : TUNE) {
				if (t == Math.max(1, Integer.parseInt(step[0]) * 20)) {
					if (step[1].startsWith("shot=")) {
						shoot(mc, step[1].substring(5));
					} else {
						FarKeys.dev(step[1]);
					}
					System.out.println("DEVPERF tune " + step[0] + " s " + step[1] + ": " + FarKeys.devStatus());
					tuneDone = Math.max(tuneDone, Integer.parseInt(step[0]));
				}
			}
		}
		lastTick = now;
		boolean flying = mode == Mode.FLY && running;
		mc.options.keyUp.setDown(flying);
		mc.options.keySprint.setDown(flying);
		if (running && finished(now)) {
			measuring = false;
			PerfProbe.stop();
			if (mode == Mode.FILL || mode == Mode.PREGEN) {
				shoot(mc, "end");
			}
			mc.options.renderDistance().set(oldDistance);
			mc.options.inactivityFpsLimit().set(oldInactivity);
			mc.options.broadcastOptions();
			report(p, (now - startNanos) / 1e9);
			mc.stop();
		}
	}

	/** Whether the run is over: its seconds are up, the far view has filled, or the chunks are made. */
	private static boolean finished(long now) {
		if (tick >= end) {
			return true;
		}
		return switch (mode) {
			case FILL -> {
				if (FarView.wanted()) {
					int last = TUNE.stream().mapToInt(step -> Integer.parseInt(step[0])).max().orElse(0);
					yield !Double.isNaN(FarView.filledSeconds()) && tuneDone >= last;
				}
				// Distant Horizons starts as the world loads: its feed counts from then.
				yield LodFeedStats.sections() > 0 && now - Math.max(LodFeedStats.last(), startNanos) > idle * 1_000_000_000L;
			}
			case PREGEN -> DevPregen.done() && DevPregen.voxyTasks() == 0;
			default -> false;
		};
	}

	/** The settings pages Sodium holds (to see the far view's is there), if Sodium is installed. */
	private static void logSodiumPages() {
		try {
			Object config = Class.forName("net.caffeinemc.mods.sodium.client.config.ConfigManager").getField("CONFIG").get(null);
			java.util.List<?> mods = (java.util.List<?>) config.getClass().getMethod("getModOptions").invoke(config);
			java.util.List<String> names = new java.util.ArrayList<>();
			for (Object m : mods) {
				names.add((String) m.getClass().getMethod("name").invoke(m));
			}
			System.out.println("DEVPERF Sodium settings pages: " + names);
		} catch (ReflectiveOperationException | RuntimeException e) {
			System.out.println("DEVPERF no Sodium settings pages: " + e);
		}
	}

	/** Saves a screenshot ({@code bench_<label>_<when>.png}) and notes it for the results. */
	private static void shoot(Minecraft mc, String when) {
		String name = "bench_" + label + "_" + when + ".png";
		Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, c -> {});
		saved.add(name);
	}

	/**
	 * How many chunks east of the player's have come in, along each of the five rows round its
	 * (the fewest), up to the render distance.
	 */
	private static int loadedAhead(Minecraft mc, LocalPlayer p) {
		int cx = p.chunkPosition().x(), cz = p.chunkPosition().z();
		int fewest = distance;
		for (int dz = -2; dz <= 2; dz++) {
			int n = 0;
			while (n < distance && mc.level.getChunkSource().hasChunk(cx + n + 1, cz + dz)) {
				n++;
			}
			fewest = Math.min(fewest, n);
		}
		return fewest;
	}

	/** The chunks a tick the client asks the server for (NaN if it can't be read). */
	private static float chunksAskedFor(Minecraft mc) {
		try {
			java.lang.reflect.Field f = net.minecraft.client.multiplayer.ClientPacketListener.class.getDeclaredField("chunkBatchSizeCalculator");
			f.setAccessible(true);
			return ((net.minecraft.client.multiplayer.ChunkBatchSizeCalculator) f.get(mc.getConnection())).getDesiredChunksPerTick();
		} catch (ReflectiveOperationException | RuntimeException e) {
			return Float.NaN;
		}
	}

	/** Which far view draws: Distant Horizons, Voxy, Sprez's Far View (FarView) or none. */
	private static String lodMod() {
		FabricLoader f = FabricLoader.getInstance();
		return f.isModLoaded("distanthorizons") ? "dh" : f.isModLoaded("voxy") ? "voxy" : FarView.wanted() ? "far" : "none";
	}

	/**
	 * The run's results, {@code took} seconds of measuring: to the log in words (the {@code DEVPERF}
	 * lines) and whole as JSON on one line ({@code DEVPERF-JSON}), and the JSON to the {@code out=}
	 * file if one was named.
	 */
	private static void report(LocalPlayer p, double took) {
		JsonObject json = new JsonObject();
		json.addProperty("label", label);
		json.addProperty("mode", mode.name().toLowerCase(java.util.Locale.ROOT));
		json.addProperty("lodMod", lodMod());
		json.addProperty("lodDistance", lod);
		json.addProperty("renderDistance", distance);
		json.addProperty("speed", speed);
		json.addProperty("seconds", took);
		json.addProperty("endX", (int) p.getX());
		json.addProperty("endZ", (int) p.getZ());
		System.out.println(String.format("DEVPERF %s %s with %s (far view %d) took %.1f s at render distance %d, ending at %d %d", label, json.get("mode").getAsString(),
				lodMod(), lod, took, distance, (int) p.getX(), (int) p.getZ()));
		List<Long> g = new ArrayList<>(gaps);
		Collections.sort(g);
		long hitches = g.stream().filter(v -> v > 100_000_000L).count();
		List<Long> s;
		synchronized (serverTicks) {
			s = new ArrayList<>(serverTicks);
		}
		Collections.sort(s);
		double avgFps = fps.stream().mapToInt(Integer::intValue).average().orElse(0);
		int minFps = fps.stream().mapToInt(Integer::intValue).min().orElse(0);
		json.add("clientTickMs", PerfProbe.percentiles(gaps, 1e6));
		json.addProperty("hitches", hitches);
		json.addProperty("fpsAvg", avgFps);
		json.addProperty("fpsMin", minFps);
		if (!g.isEmpty()) {
			System.out.println(String.format("DEVPERF client ticks p50 %.1f ms, p99 %.1f ms, max %.1f ms, %d hitches over 100 ms; fps avg %.0f, min %d",
					g.get(g.size() / 2) / 1e6, g.get(g.size() * 99 / 100) / 1e6, g.get(g.size() - 1) / 1e6, hitches, avgFps, minFps));
		}
		List<Long> fr = new ArrayList<>(frames);
		Collections.sort(fr);
		JsonObject fj = PerfProbe.percentiles(fr, 1e6);
		if (!fr.isEmpty()) {
			long n = fr.size(), over25 = fr.stream().filter(v -> v > 25_000_000L).count(), over50 = fr.stream().filter(v -> v > 50_000_000L).count(),
					over100 = fr.stream().filter(v -> v > 100_000_000L).count();
			// The 1% low: frames a second over the slowest hundredth of the frames.
			List<Long> slowest = fr.subList((int) (n * 99 / 100), (int) n);
			double low = 1e9 / slowest.stream().mapToLong(Long::longValue).average().orElse(1);
			fj.addProperty("over25", over25);
			fj.addProperty("over50", over50);
			fj.addProperty("over100", over100);
			fj.addProperty("low1Fps", low);
			System.out.println(String.format("DEVPERF frames %d: p50 %.1f ms, p99 %.1f ms, p99.9 %.1f ms, max %.1f ms; %d over 50 ms, %d over 100 ms; 1%% low %.0f fps",
					n, fr.get((int) (n / 2)) / 1e6, fr.get((int) (n * 99 / 100)) / 1e6, fr.get((int) (n * 999 / 1000)) / 1e6, fr.get((int) n - 1) / 1e6, over50, over100, low));
		}
		json.add("frameMs", fj);
		if (!slow.isEmpty()) {
			StringBuilder b = new StringBuilder("DEVPERF slow frames (end ms, length ms):");
			for (long[] f : slow) {
				b.append(' ').append(f[0]).append(',').append(f[1] / 1_000_000);
			}
			System.out.println(b);
		}
		json.addProperty("chunksInPerSecond", chunksIn / Math.max(took, 1e-3));
		if (!asked.isEmpty()) {
			System.out.println(String.format("DEVPERF chunks in: %.0f a second; the client asked for %.1f a tick on average (%.0f a second), %.1f at the fewest",
					chunksIn / took, asked.stream().mapToDouble(Float::doubleValue).average().orElse(0),
					20 * asked.stream().mapToDouble(Float::doubleValue).average().orElse(0), asked.stream().mapToDouble(Float::doubleValue).min().orElse(0)));
		}
		if (!ahead.isEmpty()) {
			double avgAhead = ahead.stream().mapToInt(Integer::intValue).average().orElse(0);
			int minAhead = ahead.stream().mapToInt(Integer::intValue).min().orElse(0);
			json.addProperty("landAheadAvg", avgAhead);
			json.addProperty("landAheadMin", minAhead);
			System.out.println(String.format("DEVPERF land ahead: %.1f chunks on average, %d at the fewest (of %d)", avgAhead, minAhead, distance));
		}
		JsonObject sj = PerfProbe.percentiles(s, 1e6);
		json.add("serverTickMs", sj);
		if (!s.isEmpty()) {
			long over = s.stream().filter(v -> v > 50_000_000L).count();
			sj.addProperty("over50", over);
			System.out.println(String.format("DEVPERF server ticks p50 %.1f ms, p95 %.1f ms, max %.1f ms, %d over 50 ms of %d", s.get(s.size() / 2) / 1e6,
					s.get(s.size() * 95 / 100) / 1e6, s.get(s.size() - 1) / 1e6, over, s.size()));
		}
		if (mode == Mode.FILL) {
			// From the player's arrival: Distant Horizons starts as the world loads (ours with it).
			long last = LodFeedStats.last();
			double filled = FarView.wanted() ? FarView.filledSeconds() : last > joinNanos ? (last - joinNanos) / 1e9 : Double.NaN;
			JsonObject f = new JsonObject();
			f.addProperty("sections", LodFeedStats.sections());
			f.addProperty("lastFedSeconds", filled);
			f.addProperty("complete", tick < end);
			json.add("fill", f);
			System.out.println(String.format("DEVPERF fill: %d sections fed, the last %.1f s after the player arrived; %s", LodFeedStats.sections(), filled,
					tick < end ? "then none for " + idle + " s" : "still feeding when the time was up"));
		}
		if (mode == Mode.PREGEN) {
			DevPregen.report(json);
		}
		PerfProbe.report(json);
		json.add("shots", new com.google.gson.Gson().toJsonTree(saved));
		System.out.println("DEVPERF " + Profile.summary());
		String text = new GsonBuilder().setPrettyPrinting().serializeSpecialFloatingPointValues().create().toJson(json);
		System.out.println("DEVPERF-JSON " + new GsonBuilder().serializeSpecialFloatingPointValues().create().toJson(json));
		if (out != null) {
			try {
				Path file = FabricLoader.getInstance().getGameDir().resolve(out);
				Files.createDirectories(file.getParent());
				Files.writeString(file, text);
			} catch (java.io.IOException e) {
				System.out.println("DEVPERF couldn't write " + out + ": " + e);
			}
		}
	}
}
