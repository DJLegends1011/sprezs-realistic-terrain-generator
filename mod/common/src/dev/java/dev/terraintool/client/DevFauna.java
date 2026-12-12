package dev.terraintool.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Development only, with {@code -Dterraintool.devshots=true} and a {@code devfauna.flag} file in
 * the game directory (its text: the seconds to run, 600 if empty, and "old" for pathfinding as
 * before its fix): in the world it is opened in,
 * sends the animals round the player (those the game ticks: within its simulation distance), again and again, where their own wandering would (a spot
 * the game picks, up to 10 blocks off) and reports how they fare: how many found a path,
 * got there, or stopped short and stood (stuck); how many were in the ground when first seen;
 * how often they jumped; and every hurt animal, by what and on what. Then quits.
 */
final class DevFauna {
	/**
	 * The animals sent are those within RADIUS blocks of the player east to west and north to south
	 * (128 up and down); a trip is given up after TRIAL_TICKS ticks.
	 */
	private static final int RADIUS = 150, TRIAL_TICKS = 400;

	/**
	 * The seconds to run, the server ticks so far (with a player in), and the counts the report
	 * gives: trips begun, those with nowhere to go, with no path there, given up for time
	 * ({@code partial}), arrived and stuck; animals in the ground when first seen; jumps; hurts.
	 */
	private static int seconds = 600, tick, trials, noTarget, noPath, partial, arrived, stuck, embedded, jumps, hurts;
	/** The trip each animal is on. */
	private static final Map<UUID, Trial> active = new HashMap<>();
	/** The animals seen so far (a set: the values say nothing). */
	private static final Map<UUID, Boolean> seen = new HashMap<>();
	/** Whether each animal was rising off the ground a tick ago, so a jump counts once. */
	private static final Map<UUID, Boolean> airborne = new HashMap<>();
	/** Hurts by what did them (the damage's message id). */
	private static final Map<String, Integer> hurtBy = new TreeMap<>();
	/** By species: trips, without a path, arrived. */
	private static final Map<String, int[]> bySpecies = new TreeMap<>();
	/** Thins the log of trips without a path, after the first 30. */
	private static final RandomSource random = RandomSource.create(1907);

	/**
	 * A trip under way: where to, the tick it began at (as {@code tick} counts them), where the
	 * animal was when it last moved on (half a block or more), and the ticks it has stood there
	 * since. The last two are arrays of one, to be written to.
	 */
	private record Trial(Vec3 goal, int started, Vec3[] last, int[] still) {
	}

	private DevFauna() {
	}

	/**
	 * Whether the flag file ({@code devfauna.flag}) is in the game directory. Reads its seconds if
	 * so, and sets pathfinding to as it was before its fix if it says "old" (as fixed if not).
	 */
	static boolean wanted(Path gameDir) {
		Path flag = gameDir.resolve("devfauna.flag");
		if (!Files.exists(flag)) {
			return false;
		}
		try {
			String[] t = Files.readString(flag).trim().split("\s+");
			if (!t[0].isEmpty()) {
				seconds = Integer.parseInt(t[0]);
			}
			// "old" after the seconds: pathfinding as before its fix, to compare.
			dev.terraintool.block.SmoothGround.legacyPaths = t.length > 1 && t[1].equals("old");
			System.out.println("DEVFAUNA pathfinding " + (dev.terraintool.block.SmoothGround.legacyPaths ? "as before" : "fixed"));
		} catch (Exception e) {
			// The default.
		}
		return true;
	}

	/** Has it run on the server's ticks, and logs and counts every hurt an animal takes. */
	static void register() {
		dev.terraintool.platform.Events.END_SERVER_TICK.add(DevFauna::tick);
		dev.terraintool.platform.Events.AFTER_DAMAGE.add((entity, source, taken) -> {
			if (entity instanceof PathfinderMob mob && mob.getType().getCategory() == MobCategory.CREATURE) {
				hurts++;
				String by = source.getMsgId();
				hurtBy.merge(by, 1, Integer::sum);
				BlockPos at = mob.blockPosition();
				ServerLevel level = (ServerLevel) mob.level();
				System.out.println("DEVFAUNA hurt " + mob.getType().builtInRegistryHolder().key().identifier() + " by " + by + " " + taken + " at " + at.getX() + " "
						+ String.format("%.2f", mob.getY()) + " " + at.getZ() + " feet " + level.getBlockState(at) + " below " + level.getBlockState(at.below()) + " fall "
						+ String.format("%.1f", mob.fallDistance) + " eye in " + level.getBlockState(BlockPos.containing(mob.getEyePosition())));
			}
		});
	}

	/**
	 * A server tick with a player in the world. From ten seconds in, for each animal round the first
	 * player: notes it if it is new (in the ground or not) and if it jumps, starts it on a trip if
	 * it has none (each animal is looked at for one once a second), and ends its trip when it has
	 * arrived (within 1.6 blocks), stood still for 5 s (stuck) or run out of time. Reports each
	 * minute, and at the end, when the game quits.
	 */
	private static void tick(MinecraftServer server) {
		ServerPlayer player = server.getPlayerList().getPlayers().isEmpty() ? null : server.getPlayerList().getPlayers().get(0);
		if (player == null) {
			return;
		}
		tick++;
		if (tick == 20) {
			server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "gamemode spectator @a");
			System.out.println("DEVFAUNA start at " + player.blockPosition() + " for " + seconds + " s");
		}
		if (tick < 200) {
			return;
		}
		ServerLevel level = (ServerLevel) player.level();
		var mobs = level.getEntitiesOfClass(PathfinderMob.class, new AABB(player.blockPosition()).inflate(RADIUS, 128, RADIUS),
				m -> m.getType().getCategory() == MobCategory.CREATURE && level.isPositionEntityTicking(m.blockPosition()));
		for (PathfinderMob mob : mobs) {
			UUID id = mob.getUUID();
			if (seen.putIfAbsent(id, true) == null && !level.noCollision(mob, mob.getBoundingBox().deflate(0.02))) {
				embedded++;
				System.out.println("DEVFAUNA embedded " + mob.getType().builtInRegistryHolder().key().identifier() + " at " + String.format("%.2f %.2f %.2f", mob.getX(), mob.getY(), mob.getZ())
						+ " in " + level.getBlockState(mob.blockPosition()));
			}
			boolean up = !mob.onGround() && mob.getDeltaMovement().y > 0.2;
			if (up && !airborne.getOrDefault(id, false)) {
				jumps++;
			}
			airborne.put(id, up);
			Trial t = active.get(id);
			if (t == null) {
				if (tick % 20 == mob.getId() % 20) {
					start(level, mob);
				}
				continue;
			}
			double left = Math.hypot(mob.getX() - t.goal.x, mob.getZ() - t.goal.z);
			if (left < 1.6) {
				arrived++;
				bySpecies.computeIfAbsent(mob.getType().builtInRegistryHolder().key().identifier().getPath() + " " + mob.getBbWidth(), k -> new int[3])[2]++;
				active.remove(id);
				continue;
			}
			// Stood still for 5 s (moved under half a block) while it still has somewhere to go: stuck.
			if (tick % 20 == 0) {
				if (mob.position().distanceTo(t.last[0]) < 0.5) {
					t.still[0] += 20;
				} else {
					t.still[0] = 0;
					t.last[0] = mob.position();
				}
				if (t.still[0] >= 100 || tick - t.started > TRIAL_TICKS) {
					if (t.still[0] >= 100) {
						stuck++;
						if (stuck <= 40) {
							BlockPos at = mob.blockPosition();
							System.out.println("DEVFAUNA stuck " + mob.getType().builtInRegistryHolder().key().identifier() + " at " + String.format("%.2f %.2f %.2f", mob.getX(), mob.getY(), mob.getZ())
									+ " feet " + level.getBlockState(at) + " below " + level.getBlockState(at.below()) + " " + String.format("%.1f", left) + " short, path "
									+ (mob.getNavigation().getPath() == null ? "none" : mob.getNavigation().getPath().getNextNodeIndex() + "/" + mob.getNavigation().getPath().getNodeCount())
									+ detail(level, mob));
						}
					} else {
						partial++;
					}
					mob.getNavigation().stop();
					active.remove(id);
				}
			}
		}
		if (tick >= 200 + seconds * 20) {
			report();
			bySpecies.forEach((k, v) -> System.out.println("DEVFAUNA species " + k + ": " + v[0] + " trips, " + v[1] + " without a path, " + v[2] + " arrived"));
			Minecraft.getInstance().execute(() -> Minecraft.getInstance().stop());
			tick = Integer.MIN_VALUE;
		} else if (tick % 1200 == 0) {
			report();
		}
	}

	/** Where a stuck mob is headed and what's in its way: its next node, what it aims for, the floors pathfinding sees. */
	private static String detail(ServerLevel level, PathfinderMob mob) {
		var path = mob.getNavigation().getPath();
		StringBuilder b = new StringBuilder(" | step " + mob.maxUpStep() + " width " + mob.getBbWidth() + " hcoll " + mob.horizontalCollision + " onGround " + mob.onGround());
		if (path != null && !path.isDone()) {
			var n = path.getNextNode();
			BlockPos np = n.asBlockPos();
			b.append(" next ").append(np.getX()).append(' ').append(np.getY()).append(' ').append(np.getZ()).append(' ').append(n.type)
					.append(" floor ").append(String.format("%.2f", net.minecraft.world.level.pathfinder.WalkNodeEvaluator.getFloorLevel(level, np)))
					.append(" at ").append(level.getBlockState(np)).append(" under ").append(level.getBlockState(np.below()));
		}
		var mc = mob.getMoveControl();
		b.append(" wants ").append(mc.hasWanted() ? String.format("%.2f %.2f %.2f", mc.getWantedX(), mc.getWantedY(), mc.getWantedZ()) : "nothing");
		BlockPos at = mob.blockPosition();
		b.append(" own floor ").append(String.format("%.2f", net.minecraft.world.level.pathfinder.WalkNodeEvaluator.getFloorLevel(level, at)));
		return b.toString();
	}

	/** Sends a mob where its own wandering would: a spot the game picks for it, up to 10 blocks off. */
	private static void start(ServerLevel level, PathfinderMob mob) {
		Vec3 to = net.minecraft.world.entity.ai.util.LandRandomPos.getPos(mob, 10, 7);
		trials++;
		int[] sp = bySpecies.computeIfAbsent(mob.getType().builtInRegistryHolder().key().identifier().getPath() + " " + mob.getBbWidth(), k -> new int[3]);
		sp[0]++;
		if (to == null) {
			noTarget++;
			return;
		}
		net.minecraft.world.level.pathfinder.Path path = mob.getNavigation().createPath(to.x, to.y, to.z, 1);
		if (path == null || !path.canReach()) {
			noPath++;
			sp[1]++;
			if (noPath <= 30 || mob.getType().builtInRegistryHolder().key().identifier().getPath().matches("grouse|wolf") && random.nextInt(8) == 0) {
				BlockPos t = BlockPos.containing(to);
				System.out.println("DEVFAUNA nopath " + mob.getType().builtInRegistryHolder().key().identifier().getPath() + " from " + String.format("%.2f %.2f %.2f", mob.getX(), mob.getY(), mob.getZ())
						+ " to " + String.format("%.1f %.1f %.1f", to.x, to.y, to.z) + " at " + level.getBlockState(t) + " under " + level.getBlockState(t.below())
						+ (path == null ? " no path" : " ends " + path.getEndNode().asBlockPos() + " " + path.getEndNode().type + " after " + path.getNodeCount() + " nodes, " + String.format("%.1f", Math.sqrt(path.getEndNode().asBlockPos().distSqr(t))) + " short"));
			}
			return;
		}
		mob.getNavigation().moveTo(path, 1.0);
		active.put(mob.getUUID(), new Trial(to, tick, new Vec3[] { mob.position() }, new int[1]));
	}

	/** The counts so far, in a line of the log. */
	private static void report() {
		System.out.println("DEVFAUNA after " + (tick - 200) / 20 + " s: " + seen.size() + " animals, " + trials + " trips, " + noTarget + " with nowhere to go, " + noPath + " without a path, " + arrived + " arrived, "
				+ stuck + " stuck, " + partial + " ran out of time, " + embedded + " in the ground, " + jumps + " jumps, " + hurts + " hurts " + hurtBy);
	}
}
