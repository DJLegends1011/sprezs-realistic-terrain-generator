package dev.terraintool.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Development only, with {@code -Dterraintool.devshots=true} and a {@code devtour.flag} file in the
 * game directory: in the world opened, runs the flag's {@code /command} lines (those starting
 * {@code !/} five seconds later, once the chunks the first ones went to have loaded), then goes to each
 * view ({@code name x y z yaw pitch}, a line each) as a spectator at noon in clear weather and
 * shoots it ({@code tour_<name>.png}) once its chunks have had time to come in ({@code cmd ...}
 * lines among them run a command at their turn instead); then quits. A {@code keepmode} line keeps
 * the player's game mode (a survival world stays survival) instead of a spectator's.
 */
final class DevTour {
	/** Ticks at a view before its shot: its chunks generated, lit and meshed. */
	private static final int SETTLE = 200;
	/** The flag's commands, without their slash: those run at the start, and the {@code !/} ones run later. */
	private static final List<String> commands = new ArrayList<>(), later = new ArrayList<>();
	/** The flag's other lines in order, split into words: a view (name x y z yaw pitch) or a {@code cmd}. */
	private static final List<String[]> views = new ArrayList<>();
	private static int tick, view;
	/** Whether the flag has a {@code keepmode} line: the player's game mode is left as it is. */
	private static boolean keepMode;

	private DevTour() {
	}

	/** Whether the tour's flag file ({@code devtour.flag}) is in the game directory. Reads its lines if so. */
	static boolean wanted(Path gameDir) {
		Path flag = gameDir.resolve("devtour.flag");
		if (!Files.exists(flag)) {
			return false;
		}
		try {
			for (String line : Files.readAllLines(flag, StandardCharsets.UTF_8)) {
				String l = line.trim();
				if (l.startsWith("!/")) {
					later.add(l.substring(2));
				} else if (l.startsWith("/")) {
					commands.add(l.substring(1));
				} else if (l.equals("keepmode")) {
					keepMode = true;
				} else if (!l.isEmpty() && !l.startsWith("#")) {
					views.add(l.split("\\s+"));
				}
			}
		} catch (Exception e) {
			System.out.println("DEVTOUR flag unreadable: " + e);
		}
		return true;
	}

	/** Has the tour run on the client's ticks. */
	static void register() {
		dev.terraintool.platform.ClientEvents.END_TICK.add(DevTour::tick);
	}

	/**
	 * The tour, a client tick at a time, counting only ticks in a world with no screen open: noon,
	 * clear weather and the flag's commands at 3 s, the later commands at 8 s, then each view in
	 * turn for {@link #SETTLE} ticks (gone to on the first, shot on the last), and the game quits
	 * after the last.
	 */
	private static void tick(Minecraft mc) {
		if (mc.player == null || mc.screen != null) {
			return;
		}
		tick++;
		if (tick == 60) {
			if (!keepMode) {
				mc.player.connection.sendCommand("gamemode spectator");
			}
			mc.player.connection.sendCommand("time set noon");
			mc.player.connection.sendCommand("weather clear");
			// (26.x's advance_time; this version's name for it.)
			mc.player.connection.sendCommand("gamerule doDaylightCycle false");
			for (String c : commands) {
				mc.player.connection.sendCommand(c);
			}
		}
		if (tick == 160) {
			for (String c : later) {
				mc.player.connection.sendCommand(c);
			}
		}
		int start = later.isEmpty() ? 80 : 200;
		if (tick < start) {
			return;
		}
		int t = tick - start;
		int k = t / SETTLE;
		if (k >= views.size()) {
			mc.stop();
			return;
		}
		String[] v = views.get(k);
		// "cmd ...": a command run at its turn among the views (a probe, a change).
		if (v[0].equals("cmd")) {
			if (t % SETTLE == 0) {
				mc.player.connection.sendCommand(String.join(" ", java.util.Arrays.copyOfRange(v, 1, v.length)));
			}
			return;
		}
		if (t % SETTLE == 0) {
			mc.player.connection.sendCommand("tp @s " + v[1] + " " + v[2] + " " + v[3] + " " + v[4] + " " + v[5]);
			System.out.println("DEVTOUR at " + String.join(" ", v));
		}
		if (t % SETTLE == SETTLE - 1) {
			Screenshot.grab(mc.gameDirectory, "tour_" + v[0] + ".png", mc.getMainRenderTarget(), c -> {});
			System.out.println("DEVTOUR shot " + v[0]);
		}
	}
}
