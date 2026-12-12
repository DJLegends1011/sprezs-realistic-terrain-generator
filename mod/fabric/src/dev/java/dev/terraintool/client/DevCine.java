package dev.terraintool.client;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.sprezmods.farview.ui.FarKeys;

/**
 * Development only, with {@code -Dterraintool.devCine=script}: films camera moves for videos,
 * every frame read from the game's own framebuffer straight into ffmpeg (NVENC), with no HUD.
 * The script, a step a line ({@code #} comments):
 * <ul>
 * <li>{@code out dir}, {@code fps n} (60), {@code qp n} (14): where the shots go and how;
 * <li>{@code cmd text}: a command, as typed without its slash; {@code far action}: the far view's
 * tuning ({@code FarKeys.dev}: {@code distance=2048}, {@code fov=70});
 * <li>{@code tp x y z yaw pitch}: the camera (and the player, a spectator) there, held there until
 * a shot moves it; {@code wait s}; {@code fill [limit]}: until the far view is whole again;
 * <li>{@code zoom n}: the view n times narrower than the game's field of view from then on
 * (1: none), below the 30 degrees the option goes to;
 * <li>{@code shot name lock|real seconds [smooth]}, its {@code key t x y z yaw pitch [zoom]} lines (the
 * camera at those seconds into it, through a Catmull-Rom spline, the zoom too if every key has one;
 * {@code smooth} eases the whole
 * move in and out), {@code end}: films it into {@code out/name.mp4}. {@code lock} runs the game's
 * clock a frame at a time, however long a frame takes (every frame smooth: for views already
 * filled); {@code real} keeps real time, a frame each 1/fps s of it (repeated over a hitch), and
 * logs when the far view is whole again (for showing how fast it fills: start it with a teleport);
 * <li>{@code quit}.
 * </ul>
 */
public final class DevCine {
	/** The script's file ({@code -Dterraintool.devCine}), or null: nothing is filmed. */
	private static final String SCRIPT = System.getProperty("terraintool.devCine");
	/** The ffmpeg to run ({@code -Dterraintool.devCine.ffmpeg}): the one on the path unless one is named. */
	private static final String FFMPEG = System.getProperty("terraintool.devCine.ffmpeg", "ffmpeg");
	/**
	 * What is read from the far view's status line ({@code FarKeys.devStatus}): whether it runs, its
	 * levels and how many of them are whole, and how much of the band and of the trees is still to come.
	 */
	private static final Pattern STATUS = Pattern.compile("running=(\\w+).*levels=(\\d+), levelsWhole=(\\d+), bandMissing=(-?\\d+).*treesMissing=(-?\\d+)");

	/** A shot's key: the camera t seconds into it, and its zoom (NaN if the line gave none). */
	private record Key(double t, double x, double y, double z, double yaw, double pitch, double zoom) {
	}

	/** A step of the script: its first word, the words after it (a {@code cmd}'s as one), and a shot's keys. */
	private record Step(String verb, String[] args, List<Key> keys) {
	}

	/** A frame read back (RGBA) and how many of the video's frames it fills. */
	private record Frame(byte[] pixels, int copies) {
	}

	/** The script's steps in order. */
	private static final List<Step> steps = new ArrayList<>();
	/**
	 * The step under way (-1 before the first), the client ticks counted in the world, the tick a
	 * {@code wait} ends at or a {@code fill} gives up at, and the tick the {@code fill} began at.
	 */
	private static int at = -1, tick, waitUntil, fillSince;
	/** Whether the far view has been seen not whole since the {@code fill} began. */
	private static boolean fillSeenOpen;
	/**
	 * The folder the shots go to: {@code -Dterraintool.devCine.out} ({@code cine} if not given),
	 * until an {@code out} step names another.
	 */
	private static Path out;
	/** The video's frames a second, and the encoder's constant quantiser (lower keeps more). */
	private static int fps = 60, qp = 14;
	/** The zoom from the last {@code zoom} step, for shots whose keys have none. */
	private static double zoom = 1;

	/** The camera as the script holds it (null until a tp or shot), and the shot being filmed. */
	private static double[] hold;
	private static Step shot;
	/**
	 * The shot's: whether its clock is locked ({@code lock}) or real ({@code real}), and whether its
	 * move is eased in and out ({@code smooth}).
	 */
	private static boolean lockMode, smooth;
	/** The shot's length. */
	private static double seconds;
	/**
	 * The frames the shot's video has in all; in a real-time shot, the first of them not yet filled;
	 * the frames read back from the game so far; and the video's frames filled by repeating one of
	 * those (over a hitch).
	 */
	private static int frames, nextSlot, captured, repeated;
	/** When the shot's first frame was drawn ({@link System#nanoTime()}), 0 until it is. */
	private static long startNanos;
	/** The moment of the shot the frame being drawn shows, in seconds into it: where the camera is. */
	private static double poseTime;
	/** Whether the frame being drawn is filmed, and how many of the video's frames it fills. */
	private static boolean captureThis;
	private static int copiesThis;
	/**
	 * In a real-time shot: whether the far view has been seen not whole, and whether its being whole
	 * again has been logged.
	 */
	private static boolean openSeen, wholeLogged;

	/** The game's clock while locked: a frame each 1/fps s, whatever the time it took. */
	private static boolean locked;
	/**
	 * The clock's time (ms) when the lock began, the time last given to the game, and how far the
	 * real clock has got ahead of the game's over the locked shots (taken off it from then on, so the
	 * game's clock never jumps).
	 */
	private static long lockBase, lastClock, offset;

	/** The ffmpeg of the shot being filmed, or of the last (it may still be writing); null before the first. */
	private static Writer writer;

	private DevCine() {
	}

	/** Whether a script was named ({@code -Dterraintool.devCine}). */
	public static boolean wanted() {
		return SCRIPT != null;
	}

	/**
	 * Reads the script; if it can't be read, nothing more. Otherwise takes the camera, the clock and
	 * the frames ({@link DevHooks}), runs the script on the client's ticks, and proceeds past a
	 * save's "missing content" warning.
	 */
	public static void register() {
		try {
			parse(Files.readAllLines(Path.of(SCRIPT)));
		} catch (IOException | RuntimeException e) {
			System.out.println("DEVCINE script unreadable: " + e);
			return;
		}
		out = Path.of(System.getProperty("terraintool.devCine.out", "cine"));
		// The client's mixins (common to both loaders) ask through DevHooks.
		DevHooks.cine = new DevHooks.Cine() {
			@Override
			public double[] camera() {
				return DevCine.camera();
			}

			@Override
			public long clock(long ms) {
				return DevCine.clock(ms);
			}

			@Override
			public double fov(double fov) {
				return DevCine.fov(fov);
			}

			@Override
			public void frameStart() {
				DevCine.frameStart();
			}

			@Override
			public void frameEnd() {
				DevCine.frameEnd();
			}
		};
		ClientTickEvents.END_CLIENT_TICK.register(DevCine::tick);
		// A copied save played with mods not loaded here: opened without what they added (the copy only).
		net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
			if (!screen.getTitle().getString().toLowerCase(Locale.ROOT).contains("missing content")) {
				return;
			}
			var buttons = net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen).stream()
					.filter(w -> w instanceof net.minecraft.client.gui.components.Button).map(w -> (net.minecraft.client.gui.components.Button) w).toList();
			System.out.println("DEVCINE missing content; buttons: " + buttons.stream().map(b -> b.getMessage().getString()).toList());
			buttons.stream().filter(b -> b.getMessage().getString().matches("(?i)i know what i.m doing!?")).findFirst()
					.ifPresent(b -> b.onPress(new net.minecraft.client.input.KeyEvent(257, 0, 0)));
		});
		System.out.println("DEVCINE " + steps.size() + " steps from " + SCRIPT);
	}

	/**
	 * The script's lines into {@link #steps}: a {@code shot} line, its {@code key} lines and its
	 * {@code end} make one step. Throws IllegalArgumentException for a shot without keys or without
	 * its end, and for any other line inside one.
	 */
	private static void parse(List<String> lines) {
		Step open = null;
		for (String raw : lines) {
			String line = raw.strip();
			int hash = line.indexOf('#');
			if (hash >= 0) {
				line = line.substring(0, hash).strip();
			}
			if (line.isEmpty()) {
				continue;
			}
			String[] parts = line.split("\\s+", 2);
			String verb = parts[0].toLowerCase(Locale.ROOT);
			String rest = parts.length > 1 ? parts[1] : "";
			if (open != null) {
				if (verb.equals("key")) {
					double[] v = java.util.Arrays.stream(rest.split("\\s+")).mapToDouble(Double::parseDouble).toArray();
					open.keys.add(new Key(v[0], v[1], v[2], v[3], v[4], v[5], v.length > 6 ? v[6] : Double.NaN));
				} else if (verb.equals("end")) {
					if (open.keys.isEmpty()) {
						throw new IllegalArgumentException("shot with no keys: " + String.join(" ", open.args));
					}
					steps.add(open);
					open = null;
				} else {
					throw new IllegalArgumentException("in a shot: " + line);
				}
				continue;
			}
			// (cmd keeps its text whole; the rest are words.)
			String[] args = verb.equals("cmd") ? new String[] { rest } : rest.isEmpty() ? new String[0] : rest.split("\\s+");
			if (verb.equals("shot")) {
				open = new Step(verb, args, new ArrayList<>());
			} else {
				steps.add(new Step(verb, args, List.of()));
			}
		}
		if (open != null) {
			throw new IllegalArgumentException("shot with no end");
		}
	}

	// ------------------------------------------------------------------ the script, tick by tick

	/**
	 * Each client tick in a world with no screen open: the HUD hidden and the player made a spectator
	 * at the start, the player kept where the camera is, and from two seconds in the next step
	 * begun once the one under way is done (none while a shot is being filmed).
	 */
	private static void tick(Minecraft mc) {
		if (mc.player == null || mc.gui.screen() != null) {
			return;
		}
		tick++;
		if (tick == 2) {
			if (!mc.gui.hud.isHidden()) {
				mc.gui.hud.toggle();
			}
			mc.player.connection.sendCommand("gamemode spectator");
		}
		if (tick < 40) {
			return;
		}
		// The player follows the camera (the server loads chunks round them).
		double[] cam = shot != null ? pose(poseTime) : hold;
		if (cam != null) {
			mc.player.setPos(cam[0], cam[1] - mc.player.getEyeHeight(), cam[2]);
			mc.player.setDeltaMovement(Vec3.ZERO);
			mc.player.setYRot((float) cam[3]);
			mc.player.setXRot((float) cam[4]);
		}
		if (shot != null) {
			if (!lockMode) {
				noteFill();
			}
			return;
		}
		if (at >= steps.size()) {
			return;
		}
		if (at < 0 || done(mc)) {
			at++;
			if (at >= steps.size()) {
				System.out.println("DEVCINE script done");
				return;
			}
			begin(mc, steps.get(at));
		}
	}

	/** Whether the step under way is done. */
	private static boolean done(Minecraft mc) {
		Step s = steps.get(at);
		return switch (s.verb) {
			case "wait" -> tick >= waitUntil;
			case "fill" -> {
				boolean whole = whole();
				if (!whole) {
					fillSeenOpen = true;
				}
				// (Whole again after a move, or whole for 3 s: the far view may not have noticed a move at once.)
				boolean over = tick >= waitUntil;
				if (whole && (fillSeenOpen || tick >= fillSince + 60) || over) {
					System.out.printf(Locale.ROOT, "DEVCINE fill %s after %.1f s%n", whole ? "whole" : "cut off", (tick - fillSince) / 20.0);
					yield true;
				}
				yield false;
			}
			case "shot" -> shot == null && (writer == null || writer.finished());
			case "quit" -> {
				if (writer == null || writer.finished()) {
					mc.stop();
				}
				yield false;
			}
			default -> true;
		};
	}

	/** Begins a step: does it, if it is done at once, or sets what {@link #done} waits for. */
	private static void begin(Minecraft mc, Step s) {
		String[] a = s.args;
		switch (s.verb) {
			case "out" -> out = Path.of(a[0]);
			case "fps" -> fps = Integer.parseInt(a[0]);
			case "qp" -> qp = Integer.parseInt(a[0]);
			case "cmd" -> mc.player.connection.sendCommand(a[0]);
			case "far" -> FarKeys.dev(a[0]);
			case "tp" -> {
				hold = new double[] { d(a[0]), d(a[1]), d(a[2]), d(a[3]), d(a[4]), zoom };
				mc.player.connection.sendCommand(String.format(Locale.ROOT, "tp @s %.2f %.2f %.2f %.1f %.1f", hold[0], hold[1] - 1.62, hold[2], hold[3], hold[4]));
			}
			case "wait" -> waitUntil = tick + (int) Math.round(d(a[0]) * 20);
			case "zoom" -> {
				zoom = d(a[0]);
				if (hold != null) {
					hold = new double[] { hold[0], hold[1], hold[2], hold[3], hold[4], zoom };
				}
			}
			case "fill" -> {
				fillSince = tick;
				fillSeenOpen = false;
				waitUntil = tick + (int) Math.round((a.length > 0 ? d(a[0]) : 120) * 20);
			}
			case "shot" -> startShot(mc, s);
			case "quit" -> System.out.println("DEVCINE quitting once the last shot is written");
			default -> System.out.println("DEVCINE unknown step " + s.verb);
		}
	}

	/** A number of the script's. */
	private static double d(String s) {
		return Double.parseDouble(s);
	}

	// ------------------------------------------------------------------ the far view's progress

	/** Whether the far view is whole (every level, the band and the trees), or isn't running. */
	private static boolean whole() {
		Matcher m = STATUS.matcher(FarKeys.devStatus());
		if (!m.find() || !m.group(1).equals("true")) {
			return true;
		}
		return m.group(2).equals(m.group(3)) && Integer.parseInt(m.group(4)) <= 0 && Integer.parseInt(m.group(5)) <= 0;
	}

	/** In a real-time shot: logs when the far view is whole again after the shot's move. */
	private static void noteFill() {
		if (wholeLogged) {
			return;
		}
		boolean whole = whole();
		double t = (System.nanoTime() - startNanos) / 1e9;
		if (!whole) {
			openSeen = true;
		} else if (openSeen) {
			wholeLogged = true;
			System.out.printf(Locale.ROOT, "DEVCINE %s: whole again at %.2f s (%s)%n", shot.args[0], t, FarKeys.devStatus());
		}
	}

	// ------------------------------------------------------------------ shots

	/**
	 * Begins filming a shot: its mode and length taken from the step, the player sent to its first
	 * key if that is far off (over 256 blocks, or nowhere is held yet), its ffmpeg started and, for a
	 * locked shot, the clock locked. If ffmpeg can't be started the shot is skipped.
	 */
	private static void startShot(Minecraft mc, Step s) {
		String name = s.args[0];
		lockMode = s.args[1].equals("lock");
		seconds = d(s.args[2]);
		smooth = s.args.length > 3 && s.args[3].equals("smooth");
		shot = s;
		frames = (int) Math.round(seconds * fps);
		nextSlot = 0;
		captured = 0;
		repeated = 0;
		startNanos = 0;
		poseTime = 0;
		openSeen = false;
		wholeLogged = false;
		double[] first = pose(0);
		// A long way to go: the server moves the player at once (chunks load there).
		if (hold == null || Math.hypot(first[0] - hold[0], first[2] - hold[2]) > 256) {
			mc.player.connection.sendCommand(String.format(Locale.ROOT, "tp @s %.2f %.2f %.2f %.1f %.1f", first[0], first[1] - 1.62, first[2], first[3], first[4]));
		}
		RenderTarget target = mc.gameRenderer.mainRenderTarget();
		try {
			Files.createDirectories(out);
			writer = new Writer(out.resolve(name + ".mp4"), target.width, target.height);
		} catch (IOException e) {
			System.out.println("DEVCINE no ffmpeg: " + e);
			shot = null;
			return;
		}
		if (lockMode) {
			lockBase = lastClock;
			locked = true;
		}
		System.out.printf(Locale.ROOT, "DEVCINE shot %s: %s, %.2f s, %d frames at %dx%d%n", name, lockMode ? "locked" : "real time", seconds, frames, target.width, target.height);
	}

	/**
	 * Ends the shot after its last frame: the camera held where it ended, the clock let go, and its
	 * ffmpeg left to write what it still has.
	 */
	private static void endShot() {
		String name = shot.args[0];
		hold = pose(seconds);
		if (locked) {
			locked = false;
			offset = net.minecraft.util.Util.getMillis() - lastClock;
		}
		writer.close();
		double wall = (System.nanoTime() - startNanos) / 1e9;
		System.out.printf(Locale.ROOT, "DEVCINE shot %s filmed: %d frames (%d repeats over hitches) in %.1f s%n", name, captured + repeated, repeated, wall);
		shot = null;
	}

	/** The camera at t seconds into the shot: x, y, z, yaw, pitch, zoom. */
	private static double[] pose(double t) {
		List<Key> k = shot.keys;
		boolean keyed = k.stream().noneMatch(a -> Double.isNaN(a.zoom));
		if (k.size() == 1) {
			Key a = k.get(0);
			return new double[] { a.x, a.y, a.z, a.yaw, a.pitch, keyed ? a.zoom : zoom };
		}
		double t0 = k.get(0).t, t1 = k.get(k.size() - 1).t;
		double u = Math.max(0, Math.min(1, (t - t0) / Math.max(1e-9, t1 - t0)));
		if (smooth) {
			u = u * u * (3 - 2 * u);
		}
		double time = t0 + u * (t1 - t0);
		int i = 0;
		while (i < k.size() - 2 && time > k.get(i + 1).t) {
			i++;
		}
		Key p0 = k.get(Math.max(0, i - 1)), p1 = k.get(i), p2 = k.get(i + 1), p3 = k.get(Math.min(k.size() - 1, i + 2));
		double s = (time - p1.t) / Math.max(1e-9, p2.t - p1.t);
		if (k.size() == 2) {
			return new double[] { lerp(p1.x, p2.x, s), lerp(p1.y, p2.y, s), lerp(p1.z, p2.z, s), lerp(p1.yaw, p2.yaw, s), lerp(p1.pitch, p2.pitch, s),
					keyed ? lerp(p1.zoom, p2.zoom, s) : zoom };
		}
		return new double[] { cr(p0.x, p1.x, p2.x, p3.x, s), cr(p0.y, p1.y, p2.y, p3.y, s), cr(p0.z, p1.z, p2.z, p3.z, s), cr(p0.yaw, p1.yaw, p2.yaw, p3.yaw, s),
				cr(p0.pitch, p1.pitch, p2.pitch, p3.pitch, s), keyed ? cr(p0.zoom, p1.zoom, p2.zoom, p3.zoom, s) : zoom };
	}

	private static double lerp(double a, double b, double s) {
		return a + (b - a) * s;
	}

	/** Catmull-Rom between b and c. */
	private static double cr(double a, double b, double c, double d, double s) {
		double s2 = s * s, s3 = s2 * s;
		return 0.5 * (2 * b + (c - a) * s + (2 * a - 5 * b + 4 * c - d) * s2 + (3 * b - a - 3 * c + d) * s3);
	}

	// ------------------------------------------------------------------ hooks (mixins)

	/** The camera this frame, if the script holds it: x, y, z, yaw, pitch, zoom (CineCameraMixin). */
	public static double[] camera() {
		if (shot != null) {
			return pose(poseTime);
		}
		return hold;
	}

	/** The world's field of view this frame, narrowed by the zoom the script holds (CineCameraMixin). */
	public static double fov(double fov) {
		double[] cam = camera();
		return cam == null || cam.length < 6 || !(cam[5] > 0) ? fov : fov / cam[5];
	}

	/** The game's clock (DeltaTrackerMixin): a frame's worth at a time in a locked shot. */
	public static long clock(long ms) {
		lastClock = locked ? lockBase + Math.round(lockFrame * 1000.0 / fps) : ms - offset;
		return lastClock;
	}

	/** The frames of a locked shot filmed so far: how far its clock has been moved on. */
	private static int lockFrame;

	/** Before a frame is drawn (GameRendererMixin): which moment of the shot it shows, and whether it is filmed. */
	public static void frameStart() {
		captureThis = false;
		if (shot == null) {
			return;
		}
		if (startNanos == 0) {
			startNanos = System.nanoTime();
			lockFrame = 0;
		}
		if (lockMode) {
			poseTime = (double) captured / fps;
			captureThis = true;
			copiesThis = 1;
			return;
		}
		double t = (System.nanoTime() - startNanos) / 1e9;
		// The latest frame of the video due by now (a couple of milliseconds early is near enough).
		int due = Math.min(frames - 1, (int) Math.floor((t + 0.002) * fps));
		if (due >= nextSlot) {
			copiesThis = due - nextSlot + 1;
			poseTime = (double) due / fps;
			captureThis = true;
			nextSlot = due + 1;
		} else {
			poseTime = t;
		}
	}

	/** After the frame is drawn: read back if filmed. */
	public static void frameEnd() {
		if (shot == null || !captureThis) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		writer.capture(mc.gameRenderer.mainRenderTarget(), copiesThis);
		captured++;
		repeated += copiesThis - 1;
		if (lockMode) {
			lockFrame++;
		}
		if (captured + repeated >= frames) {
			endShot();
		}
	}

	// ------------------------------------------------------------------ frames into ffmpeg

	/** One shot's ffmpeg, fed the frames on a thread of its own. */
	private static final class Writer {
		private final Process process;
		/** Frames read back and waiting to be written (reading back waits while it is full). */
		private final BlockingQueue<Frame> queue = new ArrayBlockingQueue<>(32);
		/** Written frames' arrays, to be used again. */
		private final BlockingQueue<byte[]> free = new ArrayBlockingQueue<>(48);
		/** Frames asked of the GPU and not yet read back, and the video's frames written to ffmpeg. */
		private final AtomicInteger pending = new AtomicInteger(), made = new AtomicInteger();
		private final Thread thread;
		/** A frame's size in bytes (four a pixel). */
		private final int bytes;
		/** No more frames will be asked for (the thread ends once the rest is written); ffmpeg has ended. */
		private volatile boolean closing, finished;
		/** Whether the framebuffer's size and format have been logged. */
		private boolean formatNoted;

		/**
		 * Starts ffmpeg, which takes raw frames w by h on its input and writes {@code file} as HEVC
		 * (NVENC) at the script's frames a second and quality, with what it says in a
		 * {@code .ffmpeg.log} beside it; and the thread that feeds it.
		 */
		Writer(Path file, int w, int h) throws IOException {
			bytes = w * h * 4;
			List<String> cmd = List.of(FFMPEG, "-hide_banner", "-loglevel", "warning", "-y", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", w + "x" + h, "-framerate", Integer.toString(fps), "-i", "-",
					"-vf", "vflip,scale=out_color_matrix=bt709:out_range=tv,format=yuv420p", "-c:v", "hevc_nvenc", "-preset", "p6", "-tune", "hq", "-rc", "constqp", "-qp", Integer.toString(qp),
					"-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv", file.toString());
			File log = new File(file.toString().replaceAll("\\.mp4$", ".ffmpeg.log"));
			process = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log).start();
			thread = new Thread(this::run, "DevCine writer");
			thread.setDaemon(true);
			thread.start();
		}

		/**
		 * Reads the frame just drawn back from the GPU, to be written {@code copies} times. The read
		 * isn't waited for: the pixels are copied to a buffer and queued when the GPU has done it. A
		 * frame of another size than the shot began with is left out.
		 */
		void capture(RenderTarget target, int copies) {
			GpuTexture texture = target.getColorTexture();
			if (!formatNoted) {
				formatNoted = true;
				System.out.println("DEVCINE framebuffer " + target.width + "x" + target.height + " " + texture.getFormat());
			}
			long size = (long) target.width * target.height * texture.getFormat().blockSize();
			if (size != bytes) {
				System.out.println("DEVCINE framebuffer changed size: " + size + " bytes, not " + bytes);
				return;
			}
			GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "DevCine frame", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, size);
			pending.incrementAndGet();
			RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture, buffer, 0L, () -> {
				byte[] pixels = free.poll();
				if (pixels == null) {
					pixels = new byte[bytes];
				}
				try (var view = buffer.map(true, false)) {
					view.data().get(0, pixels, 0, bytes);
				}
				buffer.close();
				try {
					queue.put(new Frame(pixels, copies));
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				pending.decrementAndGet();
			}, 0);
		}

		/**
		 * The writer's thread: writes each queued frame to ffmpeg as many times as it counts for,
		 * until the writer is closed and nothing is left to come; then closes ffmpeg's input and
		 * waits for it to end.
		 */
		private void run() {
			try (OutputStream os = process.getOutputStream()) {
				while (true) {
					Frame f = queue.poll(50, java.util.concurrent.TimeUnit.MILLISECONDS);
					if (f == null) {
						if (closing && pending.get() == 0 && queue.isEmpty()) {
							break;
						}
						continue;
					}
					for (int i = 0; i < f.copies; i++) {
						os.write(f.pixels);
						made.incrementAndGet();
					}
					free.offer(f.pixels);
				}
			} catch (IOException | InterruptedException e) {
				System.out.println("DEVCINE writer: " + e);
			}
			try {
				int code = process.waitFor();
				System.out.println("DEVCINE written: " + made.get() + " frames, ffmpeg exit " + code);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			finished = true;
		}

		/** No more frames are coming: the thread writes what is left and lets ffmpeg end. Returns at once. */
		void close() {
			closing = true;
		}

		/** Whether ffmpeg has ended: the video is written (or as much of it as there will be). */
		boolean finished() {
			return finished;
		}
	}
}
