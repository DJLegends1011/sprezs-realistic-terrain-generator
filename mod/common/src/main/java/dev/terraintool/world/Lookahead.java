package dev.terraintool.world;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds continents before their first chunks are asked for: a build takes a second or two, and
 * a player sailing toward one would otherwise wait at its shelf. Every two seconds, for each
 * player in a world of continents, the continents near them and those where they are heading
 * (their last two seconds' way, a minute and a half on, a kilometre and a half at most) are
 * built on a thread of their own, nearest first, one or two at a time.
 */
public final class Lookahead {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");
	/** Ticks between looks. */
	private static final int EVERY = 40;
	/** How far from a point continents are built (blocks), and how far ahead it may be. */
	private static final int NEAR = 768, AHEAD = 1536;
	/** Seconds of a player's way looked ahead. */
	private static final double SECONDS = 90;

	/** Where each player was at the last look (x, z in blocks), by their id: the server thread's alone. */
	private static final Map<UUID, double[]> last = new HashMap<>();
	/** Server ticks counted, to look every {@link #EVERY}th. */
	private static int ticks;
	/** One build at a time, the newest request only: an old one is of no use once the player moved on. */
	private static final ThreadPoolExecutor builder = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1), r -> {
		Thread t = new Thread(r, "SRTG lookahead");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	}, new ThreadPoolExecutor.DiscardOldestPolicy());

	private Lookahead() {}

	/**
	 * At the end of every server tick (on the server thread): every {@link #EVERY} ticks, hands the
	 * builder the spots to build round, each player's own and, if they move 2 to 200 blocks a second,
	 * the one they are heading for.
	 */
	public static void tick(MinecraftServer server) {
		if (++ticks % EVERY != 0) {
			return;
		}
		ServerLevel level = server.getLevel(Level.OVERWORLD);
		TerrainWorld w = TerrainWorld.current();
		if (level == null || w == null || !(level.getChunkSource().getGenerator() instanceof ContinentsChunkGenerator)) {
			last.clear();
			return;
		}
		Map<UUID, double[]> now = new HashMap<>();
		java.util.List<int[]> points = new java.util.ArrayList<>();
		for (ServerPlayer p : level.players()) {
			double x = p.getX(), z = p.getZ();
			now.put(p.getUUID(), new double[] { x, z });
			double[] was = last.get(p.getUUID());
			if (was != null) {
				double dx = x - was[0], dz = z - was[1];
				double perSecond = Math.sqrt(dx * dx + dz * dz) * 20.0 / EVERY;
				if (perSecond > 2 && perSecond < 200) {
					double k = Math.min(SECONDS * 20.0 / EVERY, AHEAD / Math.sqrt(dx * dx + dz * dz));
					points.add(new int[] { (int) (x + dx * k), (int) (z + dz * k) });
				}
			}
			points.add(new int[] { (int) x, (int) z });
		}
		last.clear();
		last.putAll(now);
		if (points.isEmpty()) {
			return;
		}
		builder.execute(() -> {
			long t0 = System.nanoTime();
			int built = 0;
			for (int[] at : points) {
				built += w.prepare(at[0], at[1], NEAR, 1);
			}
			if (built > 0) {
				LOGGER.info("SRTG built {} continent(s) ahead in {} ms", built, (System.nanoTime() - t0) / 1_000_000);
			}
		});
	}
}
