package net.sprezmods.farview;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.sprezmods.farview.ui.FarKeys;
import net.sprezmods.farview.ui.OtherFarViews;
import org.slf4j.LoggerFactory;

/**
 * Development only, with {@code -Dsprezfarview.devShot=name}: a run of the far view with no other
 * mod to drive it (tools/bench.py alone). In the world, the HUD hidden, the player hovers
 * {@code -Dsprezfarview.devUp} blocks up (80; or at {@code -Dsprezfarview.devAt}) at noon (the
 * time and weather held), facing east {@code -Dsprezfarview.devPitch} degrees down (10); once the
 * far view has filled (or {@code -Dsprezfarview.devLimit} seconds on, 300), a screenshot
 * (screenshots/name.png; with {@code -Dsprezfarview.devShots=n}, n of them
 * {@code -Dsprezfarview.devShotGap} seconds apart, 30, name-2.png and on), and the game quits. On a
 * server (one streaming the far land, the player an operator) as in singleplayer. A world opened
 * by quick play whose generator is a mod's opens past the game's question about it (experimental
 * settings), loaded as it is.
 *
 * <p>With {@code -Dsprezfarview.devRecord=n} too, from the moment the player is up, a frame every
 * n ticks into screenshots/name/, each named by the milliseconds since the world opened (for
 * videos of it filling), and the moment the far view filled in the log.
 *
 * <p>With {@code -Dsprezfarview.devFrames=s}: after the shots, the player turns once round over s
 * seconds, and the frames' times are logged ("Far view: dev frames": their mean and standard
 * deviation, p50, p99, the slowest), then the game quits; with Distant Horizons installed (the far
 * view standing aside) the same, its view taken as filled once SRTG has fed it nothing for
 * {@code -Dsprezfarview.devIdle} seconds (20; SRTG's LodFeedStats), its fill time the last feed's.
 * The same harness on every Minecraft version and loader (mod/tools/port_test.py's far stage).
 */
public final class FarDev {
	/** {@code -Dsprezfarview.devShot}: the screenshot's name (unset, null: the harness does nothing). */
	private static final String SHOT = System.getProperty("sprezfarview.devShot");
	/**
	 * {@code -Dsprezfarview.devUp}, {@code devPitch}, {@code devLimit} and {@code devRecord}: blocks
	 * up, degrees down, the most seconds to wait for the far view to fill, and ticks between the
	 * frames recorded (0: none are).
	 */
	private static final int UP = Integer.getInteger("sprezfarview.devUp", 80), PITCH = Integer.getInteger("sprezfarview.devPitch", 10),
			LIMIT = Integer.getInteger("sprezfarview.devLimit", 300), RECORD = Integer.getInteger("sprezfarview.devRecord", 0);
	/** {@code -Dsprezfarview.devRecordFast=s}: every tick for the first s seconds (then every devRecord ticks). */
	private static final int RECORD_FAST = Integer.getInteger("sprezfarview.devRecordFast", 0);
	/** {@code -Dsprezfarview.devAt=x,y,z}: there instead, from the world's first ticks (for both of a comparison to fill from the same place). */
	private static final String AT = System.getProperty("sprezfarview.devAt");
	/** {@code -Dsprezfarview.devShots}, {@code devShotGap}: how many screenshots (1 at least), seconds apart. */
	private static final int SHOTS = Math.max(1, Integer.getInteger("sprezfarview.devShots", 1)), GAP = Integer.getInteger("sprezfarview.devShotGap", 30);
	/** Seconds of turning round, its frames timed (0 for none). */
	public static final int FRAMES = SHOT == null ? 0 : Integer.getInteger("sprezfarview.devFrames", 0);
	/**
	 * {@code -Dsprezfarview.devNewWorld=name,seed} (with devShot): from the title screen, a new world
	 * of the game's own at its default settings (commands allowed) made first, then the run as
	 * usual in it: for the far view of vanilla worlds on versions whose test worlds can't be copied
	 * from a newer game's.
	 */
	private static final String NEW_WORLD = System.getProperty("sprezfarview.devNewWorld");
	/**
	 * {@code -Dsprezfarview.devResize=width,height}: the window made that size once the player is set
	 * up, as going fullscreen or maximising it does (the game's buffers made again at the new size).
	 */
	private static final String RESIZE = System.getProperty("sprezfarview.devResize");
	/** Where making the new world is (0 the title screen, 1 Create World open, 2 asked to create). */
	private static int making;
	/** {@code -Dsprezfarview.devIdle}: seconds of nothing fed to Distant Horizons for it to count as filled. */
	private static final int IDLE = Integer.getInteger("sprezfarview.devIdle", 20);
	/** When the turn started (0 not yet), the last frame's start, and the frames' lengths (ns). */
	private static long panStart, lastFrame;
	/** The player's yaw as the turn started (degrees). */
	private static float panYaw;
	private static final java.util.List<Long> FRAME_NANOS = new java.util.ArrayList<>();
	/**
	 * Ticks counted in the world (with no screen open), the tick the first screenshot is taken at
	 * (0 until that is set), and how many screenshots have been taken.
	 */
	private static int tick, shotAt, taken;
	/** The question last answered. */
	private static Object answered;
	/** When the world opened: its first tick counted (System.nanoTime). */
	private static long openNanos;
	/** Whether the far land having filled has been logged. */
	private static boolean filledNoted;

	private FarDev() {
	}

	/** Started by FarViewMod when the game is run for it ({@code -Dsprezfarview.devShot}). */
	public static void start() {
		if (SHOT != null) {
			FarEvents.CLIENT_TICK.add(FarDev::tick);
		}
		if (COMPARE != null) {
			FarEvents.CLIENT_TICK.add(mc -> compare());
		}
	}

	/**
	 * {@code -Dsprezfarview.devCompare=cx,cz}: chunk (cx, cz)'s columns as changed (EditedChunks)
	 * against the generator's alone for it, a block a column, in the log once the world is open:
	 * their ground, layers, tops and runs, and how many columns differ in each.
	 */
	private static final String COMPARE = System.getProperty("sprezfarview.devCompare");
	/** Whether the comparison has been started. */
	private static boolean compared;

	/** Each client tick till it has: the comparison started, on a thread of its own, once a world's changed chunks are open. */
	private static void compare() {
		var edits = net.sprezmods.farview.source.EditedChunks.current();
		if (compared || edits == null) {
			return;
		}
		compared = true;
		String[] p = COMPARE.split(",");
		int cx = Integer.parseInt(p[0].trim()), cz = Integer.parseInt(p[1].trim());
		Thread t = new Thread(() -> {
			var log = LoggerFactory.getLogger("sprezfarview");
			long key = net.minecraft.world.level.ChunkPos.asLong(cx, cz);
			net.sprezmods.farview.source.EditedColumns.Edit e = null;
			for (int i = 0; i < 300 && (e = edits.get(key)) == null; i++) {
				try {
					Thread.sleep(100);
				} catch (InterruptedException x) {
					return;
				}
			}
			var s = edits.source();
			var gen = s.inner.lod(cx * 16, cz * 16, 16, 1);
			log.info("Far view: dev compare {}, {}: the generator's: {}", cx, cz, describe(gen.columns(), gen.runs(), s));
			if (e == null) {
				log.info("Far view: dev compare {}, {}: not changed", cx, cz);
				return;
			}
			log.info("Far view: dev compare {}, {}: as changed: {}", cx, cz, describe(e.columns(), e.runs(), s));
			int w = net.sprezmods.farview.api.FarColumns.INTS;
			java.util.Map<String, Integer> diff = new java.util.TreeMap<>();
			for (int k = 0; k < 256; k++) {
				int o = k * w;
				int[] g = gen.columns(), c = e.columns();
				diff.merge("ground " + (c[o] - g[o]), 1, Integer::sum);
				diff.merge("cap " + (name(s, c[o + 1]).equals(name(s, g[o + 1])) ? "same" : name(s, g[o + 1]) + " -> " + name(s, c[o + 1])), 1, Integer::sum);
				diff.merge("surface " + (name(s, c[o + 4]).equals(name(s, g[o + 4])) ? "same" : name(s, g[o + 4]) + " -> " + name(s, c[o + 4])), 1, Integer::sum);
				diff.merge("runs " + (runs(g, gen.runs(), o, s).equals(runs(c, e.runs(), o, s)) ? "same" : "differ"), 1, Integer::sum);
				diff.merge("water " + (g[o + 2] == Integer.MIN_VALUE ? "none" : g[o + 2] - g[o]) + " -> " + (c[o + 2] == Integer.MIN_VALUE ? "none" : c[o + 2] - c[o]), 1, Integer::sum);
				diff.merge("marked " + e.changed(k), 1, Integer::sum);
			}
			log.info("Far view: dev compare {}, {}: columns by difference: {}", cx, cz, diff);
		}, "Far view dev compare");
		t.setDaemon(true);
		t.start();
	}

	/** State i's block's name and its properties, in short (none for -1). */
	private static String name(net.sprezmods.farview.source.EditedSource s, int i) {
		if (i < 0) {
			return "none";
		}
		String n = net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(s.state(i));
		return n.replace("minecraft:", "").replace("terraintool:", "").replace(",waterlogged=false", "").replace(",snowy=false", "");
	}

	/** A column's runs at o, in short. */
	private static String runs(int[] c, int[] runs, int o, net.sprezmods.farview.source.EditedSource s) {
		StringBuilder b = new StringBuilder();
		for (int r = c[o + 14]; r < c[o + 14] + c[o + 15]; r++) {
			b.append(runs[3 * r]).append('-').append(runs[3 * r + 1]).append(name(s, runs[3 * r + 2]).replaceAll("\\[.*", "")).append(' ');
		}
		return b.toString();
	}

	/** Columns in short: ground's range, the commonest caps, tops and run blocks, crowns and trunks. */
	private static String describe(int[] c, int[] runs, net.sprezmods.farview.source.EditedSource s) {
		int w = net.sprezmods.farview.api.FarColumns.INTS, lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE, crowns = 0, trunks = 0, total = 0;
		java.util.Map<String, Integer> caps = new java.util.HashMap<>(), tops = new java.util.HashMap<>(), blocks = new java.util.HashMap<>();
		for (int k = 0; k < 256; k++) {
			int o = k * w;
			lo = Math.min(lo, c[o]);
			hi = Math.max(hi, c[o]);
			caps.merge(name(s, c[o + 1]), 1, Integer::sum);
			tops.merge(name(s, c[o + 4]), 1, Integer::sum);
			crowns += c[o + 10] != Integer.MIN_VALUE ? 1 : 0;
			trunks += c[o + 12] >= 0 ? 1 : 0;
			for (int r = c[o + 14]; r < c[o + 14] + c[o + 15]; r++) {
				blocks.merge(name(s, runs[3 * r + 2]).replaceAll("\\[.*", ""), 1, Integer::sum);
				total++;
			}
		}
		return String.format("ground %d..%d; caps %s; tops %s; %d runs %s; %d crowns, %d trunks", lo, hi, most(caps), most(tops), total, most(blocks), crowns, trunks);
	}

	/** The five commonest of counts. */
	private static String most(java.util.Map<String, Integer> counts) {
		return counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(5).map(e -> e.getKey() + "=" + e.getValue()).toList().toString();
	}

	/** On the title screen, then in Create World: the new world asked for (NEW_WORLD) named, seeded and made. */
	private static void newWorld(Minecraft mc) {
		var screen = mc.screen;
		// (A fresh game directory's first-run screen, which older versions show whatever options.txt says: closed as its Continue would.)
		if (screen != null && screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen")) {
			screen.onClose();
			return;
		}
		if (making == 0 && screen instanceof net.minecraft.client.gui.screens.TitleScreen) {
			net.minecraft.client.gui.screens.worldselection.CreateWorldScreen.openFresh(mc, screen);
			making = 1;
		} else if (making == 1 && screen instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen c) {
			String[] parts = NEW_WORLD.split(",");
			var ui = c.getUiState();
			ui.setName(parts[0]);
			if (parts.length > 1) {
				ui.setSeed(parts[1]);
			}
			ui.setAllowCommands(true);
			for (var w : c.children()) {
				if (w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equalsIgnoreCase("Create New World")) {
					b.onPress();
					making = 2;
					LoggerFactory.getLogger("sprezfarview").info("Far view: dev: making the world {}", NEW_WORLD);
				}
			}
		}
	}

	/** Each frame as it starts (FarDevFrameMixin): while turning, its length timed and the view turned on. */
	public static void frame() {
		long now = System.nanoTime();
		if (panStart != 0) {
			if (lastFrame != 0) {
				FRAME_NANOS.add(now - lastFrame);
			}
			Minecraft mc = Minecraft.getInstance();
			if (mc.player != null) {
				float t = Math.min(1.0F, (now - panStart) / (FRAMES * 1e9F));
				mc.player.setYRot(panYaw + 360.0F * t);
				mc.player.yRotO = mc.player.getYRot();
			}
		}
		lastFrame = now;
	}

	/**
	 * Seconds from the world opening to the far land filled: the far view's, or with Distant Horizons
	 * drawing it, the last feed SRTG gave it once none has come for IDLE seconds; NaN until then.
	 */
	private static double filled() {
		if (OtherFarViews.installed() == null) {
			return FarView.filledSeconds();
		}
		try {
			Class<?> stats = Class.forName("dev.terraintool.compat.LodFeedStats");
			long sections = (long) stats.getMethod("sections").invoke(null), last = (long) stats.getMethod("last").invoke(null);
			if (sections > 0 && System.nanoTime() - last > IDLE * 1_000_000_000L) {
				return Math.max(0, last - openNanos) / 1e9;
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			// (Without SRTG: only the limit ends the wait.)
		}
		return Double.NaN;
	}

	/** Before a world is open: the game's question about opening it (a world of a mod's generator, or one to back up first) answered yes, without a backup. */
	private static void pastQuestion(Minecraft mc) {
		var screen = mc.screen;
		// NeoForge's mods' warnings (another mod's old metadata, say): past them, as the player's Proceed.
		if (screen != null && screen != answered && screen.getClass().getSimpleName().equals("LoadingErrorScreen")) {
			for (var child : screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().toLowerCase(java.util.Locale.ROOT).contains("proceed")) {
					answered = screen;
					LoggerFactory.getLogger("sprezfarview").info("Far view: dev run: past the mods' warnings");
					// (Pressed through its action: a press itself wants an input event, which differs by version.)
					try {
						for (var f : net.minecraft.client.gui.components.Button.class.getDeclaredFields()) {
							if (f.getType() == net.minecraft.client.gui.components.Button.OnPress.class) {
								f.setAccessible(true);
								((net.minecraft.client.gui.components.Button.OnPress) f.get(b)).onPress(b);
							}
						}
					} catch (ReflectiveOperationException e) {
						LoggerFactory.getLogger("sprezfarview").warn("Far view: dev run: couldn't proceed", e);
					}
					return;
				}
			}
		}
		if (screen == answered || !(screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen) && !(screen instanceof net.minecraft.client.gui.screens.ConfirmScreen)) {
			return;
		}
		// (Once: it stays up a moment after it is answered, and answered again the world would open twice.)
		answered = screen;
		try {
			for (Class<?> c = screen.getClass(); c != null; c = c.getSuperclass()) {
				for (var f : c.getDeclaredFields()) {
					f.setAccessible(true);
					if (f.get(screen) instanceof net.minecraft.client.gui.screens.BackupConfirmScreen.Listener l) {
						LoggerFactory.getLogger("sprezfarview").info("Far view: dev run: past \"{}\"", screen.getTitle().getString());
						l.proceed(false, false);
						return;
					}
					if (f.get(screen) instanceof it.unimi.dsi.fastutil.booleans.BooleanConsumer b) {
						LoggerFactory.getLogger("sprezfarview").info("Far view: dev run: past \"{}\"", screen.getTitle().getString());
						b.accept(true);
						return;
					}
				}
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			LoggerFactory.getLogger("sprezfarview").warn("Far view: dev run: couldn't answer {}", screen.getClass().getName(), e);
		}
	}

	/** The turn's frames, in the log. */
	private static void frames() {
		long[] f = FRAME_NANOS.stream().mapToLong(Long::longValue).sorted().toArray();
		panStart = 0;
		if (f.length == 0) {
			return;
		}
		double mean = java.util.Arrays.stream(f).average().orElse(0) / 1e6, sd = 0;
		for (long n : f) {
			sd += (n / 1e6 - mean) * (n / 1e6 - mean);
		}
		sd = Math.sqrt(sd / f.length);
		LoggerFactory.getLogger("sprezfarview").info(String.format("Far view: dev frames %d over %d s: mean %.2f ms, sd %.2f ms, p50 %.2f ms, p99 %.2f ms, max %.1f ms, %.0f fps",
				f.length, FRAMES, mean, sd, f[f.length / 2] / 1e6, f[Math.min(f.length - 1, (int) (f.length * 0.99))] / 1e6, f[f.length - 1] / 1e6, 1000.0 / mean));
	}

	/**
	 * Each client tick. Before the player is in a world, the game's questions answered; then, on
	 * the ticks with no screen open: the player set up and sent up, frames recorded if asked,
	 * the screenshots taken once the far view has filled (or the limit has passed), the turn
	 * started and its frames logged if asked, and the game quit.
	 */
	private static void tick(Minecraft mc) {
		if (NEW_WORLD != null && making == 0) {
			// (Older versions read none of a fresh game directory's options.txt: kept from pausing whatever it says.)
			mc.options.pauseOnLostFocus = false;
		}
		if (mc.player == null) {
			if (NEW_WORLD != null) {
				newWorld(mc);
			}
			pastQuestion(mc);
			return;
		}
		if (mc.screen != null) {
			return;
		}
		tick++;
		if (tick == 1) {
			openNanos = System.nanoTime();
		}
		// (With a place to be, at once: else when the world has settled.)
		int setup = AT != null ? 2 : 40;
		if (tick == setup) {
			mc.options.hideGui = true;
			mc.player.connection.sendCommand("gamemode creative");
			mc.player.connection.sendCommand("gamerule doDaylightCycle false");
			mc.player.connection.sendCommand("gamerule doWeatherCycle false");
			mc.player.connection.sendCommand("time set noon");
			mc.player.connection.sendCommand("weather clear");
			mc.player.connection.sendCommand(AT != null ? String.format("tp @s %s -90 %d", AT.replace(',', ' '), PITCH) : String.format("tp @s ~ ~%d ~ -90 %d", UP, PITCH));
		}
		if (RESIZE != null && tick == setup + 10) {
			String[] size = RESIZE.split(",");
			org.lwjgl.glfw.GLFW.glfwSetWindowSize(mc.getWindow().getWindow(), Integer.parseInt(size[0].trim()), Integer.parseInt(size[1].trim()));
		}
		// Flying as soon as the game mode allows it (on a busy server that takes a few ticks more).
		if (tick >= setup + 2 && tick < setup + 200 && !mc.player.getAbilities().flying && mc.player.getAbilities().mayfly) {
			mc.player.getAbilities().flying = true;
			mc.player.onUpdateAbilities();
		}
		long ms = (System.nanoTime() - openNanos) / 1_000_000;
		int every = ms < RECORD_FAST * 1000L ? 1 : RECORD;
		if (RECORD > 0 && tick >= setup + 4 && (tick - setup - 4) % every == 0 && (shotAt == 0 || tick < shotAt)) {
			java.io.File dir = new java.io.File(new java.io.File(mc.gameDirectory, Screenshot.SCREENSHOT_DIR), SHOT);
			dir.mkdirs();
			Screenshot.grab(mc.gameDirectory, SHOT + "/" + String.format("%09d", ms) + ".png", mc.getMainRenderTarget(), c -> {});
		}
		double filled = filled();
		if (!filledNoted && !Double.isNaN(filled)) {
			filledNoted = true;
			LoggerFactory.getLogger("sprezfarview").info("Far view: dev record: whole at {} ms after the world opened", ms);
		}
		// A few seconds after it has filled, for its last tiles to be drawn.
		if (shotAt == 0 && tick > 60 && (!Double.isNaN(filled) || tick > LIMIT * 20)) {
			shotAt = tick + 60;
		}
		if (shotAt != 0 && taken < SHOTS && tick == shotAt + taken * GAP * 20) {
			String name = taken == 0 ? SHOT : SHOT + "-" + (taken + 1);
			Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), c -> {});
			LoggerFactory.getLogger("sprezfarview").info("Far view: dev shot {} (filled in {} s; {})", name, String.format("%.1f", filled),
					OtherFarViews.installed() == null ? FarKeys.devStatus() : OtherFarViews.installed().name() + " drawing");
			taken++;
		}
		int lastShot = shotAt + (SHOTS - 1) * GAP * 20;
		if (FRAMES > 0 && shotAt != 0 && tick == lastShot + 20) {
			panYaw = mc.player.getYRot();
			panStart = System.nanoTime();
		}
		if (shotAt != 0 && tick == lastShot + 40 + (FRAMES > 0 ? FRAMES * 20 : 0)) {
			if (FRAMES > 0) {
				frames();
			}
			mc.stop();
		}
	}
}
