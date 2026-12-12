package dev.terraintool.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Development only, with {@link DevShots}: when a chat line says "WALK name yaw ticks", the
 * player runs (forward and sprint held) facing {@code yaw} for that many ticks, and the log
 * gets where it was stopped by something it couldn't step up (a hard horizontal collision),
 * where it lost its sprint, how long it was off the ground, and in all how far it got. For
 * checking that a smoothed slope is run up and down without jumping.
 *
 * <p>With a {@code devwalk.flag} file in the game directory, once a world is open it runs the
 * file's lines in turn: {@code /command} lines as commands, {@code name yaw ticks} lines as such
 * runs; then quits. Every hurt the player takes is logged ({@code DEVHURT}: what hurt it, where,
 * its fall distance, what its feet and eyes are in).
 */
final class DevWalk {
	/** A line asking for a run: its name (for the log), the yaw to face (degrees) and its length in ticks. */
	private static final Pattern WALK = Pattern.compile("WALK ([A-Za-z0-9_]+) (-?[0-9.]+) ([0-9]+)");
	/** The name and the yaw of the run under way, or of the last. */
	private static String name;
	private static float yaw;
	/**
	 * {@code left}: the ticks the run still has to go, 0 on the tick that logs its totals, -1 when
	 * none is under way. The others are the run's counts so far: ticks run, ticks stopped by a hard
	 * collision, times the sprint ended, ticks off the ground.
	 */
	private static int left = -1, ticks, stops, sprintLost, airborne;
	private static boolean wasSprinting;
	/** Where the run began (null until its first tick). */
	private static Vec3 start;
	/** The flag file's lines, without the blank ones and the {@code #} comments. */
	private static final List<String> script = new ArrayList<>();
	/**
	 * The script's place: client ticks counted in the world (it starts at the hundredth), the next
	 * line to run, and the ticks left to wait after a command (20) before the line after it.
	 */
	private static int scriptTick, line, pause;

	private DevWalk() {}

	/**
	 * Listens for "WALK" lines in chat and runs them on the client's ticks. With a
	 * {@code devwalk.flag} file it also reads the file, runs its lines once a world is open, and logs
	 * every hurt a player takes.
	 */
	static void register() {
		Path flag = dev.terraintool.platform.Platform.get().gameDir().resolve("devwalk.flag");
		if (Files.exists(flag)) {
			try {
				for (String l : Files.readAllLines(flag, StandardCharsets.UTF_8)) {
					if (!l.isBlank() && !l.trim().startsWith("#")) {
						script.add(l.trim());
					}
				}
			} catch (Exception e) {
				System.out.println("DEVWALK flag unreadable: " + e);
			}
			dev.terraintool.platform.ClientEvents.END_TICK.add(DevWalk::script);
			dev.terraintool.platform.Events.AFTER_DAMAGE.add((entity, source, taken) -> {
				if (entity instanceof ServerPlayer p) {
					System.out.printf("DEVHURT %s by %s %.1f at %.3f %.4f %.3f fall %.2f ground %b feet %s eye %s%n", name, source.getMsgId(), taken, p.getX(), p.getY(),
							p.getZ(), p.fallDistance, p.onGround(), p.level().getBlockState(p.blockPosition()), p.level().getBlockState(BlockPos.containing(p.getEyePosition())));
				}
			});
		}
		dev.terraintool.platform.ClientEvents.MESSAGE.add(message -> heard(message.getString()));
		dev.terraintool.platform.ClientEvents.START_TICK.add(DevWalk::press);
		dev.terraintool.platform.ClientEvents.END_TICK.add(DevWalk::record);
	}

	/** The flag's lines, one after another: a command, or a run once the last has finished. */
	private static void script(Minecraft mc) {
		if (mc.player == null || mc.gui.screen() != null || ++scriptTick < 100 || left >= 0) {
			return;
		}
		if (pause > 0) {
			pause--;
			return;
		}
		if (line >= script.size()) {
			System.out.println("DEVWALK script done");
			mc.stop();
			return;
		}
		String l = script.get(line++);
		if (l.startsWith("/")) {
			mc.player.connection.sendCommand(l.substring(1));
			pause = 20;
		} else {
			heard("WALK " + l);
		}
	}

	/** Starts a run if the line asks for one, dropping any under way. */
	private static void heard(String line) {
		Matcher m = WALK.matcher(line);
		if (m.find()) {
			name = m.group(1);
			yaw = Float.parseFloat(m.group(2));
			left = Integer.parseInt(m.group(3));
			ticks = stops = sprintLost = airborne = 0;
			wasSprinting = false;
			start = null;
		}
	}

	/**
	 * Before each client tick of a run: the player faced along the yaw, level, with forward and
	 * sprint held (let go on its last tick).
	 */
	private static void press(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (left < 0 || player == null) {
			return;
		}
		player.setYRot(yaw);
		player.setXRot(0);
		boolean on = left > 0;
		mc.options.keyUp.setDown(on);
		mc.options.keySprint.setDown(on);
	}

	/**
	 * After each client tick of a run: counts what happened to the player in it (a stop is logged
	 * too), or on the last logs the run's totals.
	 */
	private static void record(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (left < 0 || player == null) {
			return;
		}
		Vec3 p = player.position();
		if (start == null) {
			start = p;
		}
		if (left == 0) {
			double run = Math.hypot(p.x - start.x, p.z - start.z);
			System.out.printf("DEVWALK %s done: %d ticks, %.1f blocks, rose %.1f, %d stops, sprint lost %d times, airborne %d ticks%n", name, ticks,
					run, p.y - start.y, stops, sprintLost, airborne);
			left = -1;
			return;
		}
		left--;
		ticks++;
		if (player.horizontalCollision && !player.minorHorizontalCollision) {
			stops++;
			System.out.printf("DEVWALK %s stop at %.3f %.4f %.3f (ground %b)%n", name, p.x, p.y, p.z, player.onGround());
		}
		if (!player.onGround()) {
			airborne++;
		}
		if (wasSprinting && !player.isSprinting()) {
			sprintLost++;
		}
		wasSprinting = player.isSprinting();
	}
}
