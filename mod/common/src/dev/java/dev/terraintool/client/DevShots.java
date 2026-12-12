package dev.terraintool.client;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.worldselection.ConfirmExperimentalFeaturesScreen;
import net.minecraft.client.input.KeyEvent;

/**
 * Development only, on with {@code -Dterraintool.devshots=true}: when a chat line says
 * "VIEW name" (a test datapack's camera tour), takes a screenshot a few seconds later, once the
 * view has loaded, as {@code screenshots/view_name.png}. Reads the game's own framebuffer, so
 * it works when nothing on screen can be captured. It also proceeds past the warning that a
 * world uses experimental settings (worlds taller than the default, with the height datapack),
 * so those can be toured unattended too. The HUD (and with it the chat) is hidden in a world, so
 * the shots show only the view.
 */
final class DevShots {
	/** "VIEW name": a screenshot of the view, {@link #DELAY} ticks later. */
	private static final Pattern VIEW = Pattern.compile("VIEW ([A-Za-z0-9_]+)");
	/** "LIGHT x y z": prints the client's light, block and biome there, and the server's sky light. */
	private static final Pattern LIGHT = Pattern.compile("LIGHT (-?[0-9]+) (-?[0-9]+) (-?[0-9]+)");
	/** "DHCOL x z": prints Distant Horizons' data for that column, if it is installed. */
	private static final Pattern DHCOL = Pattern.compile("DHCOL (-?[0-9]+) (-?[0-9]+)");
	/** "MOBS r": prints the mobs within r blocks (across) of the player, by kind, as the server has them. */
	private static final Pattern MOBS = Pattern.compile("MOBS ([0-9]+)");
	/** "SAVE": saves the world (a test that built something keeps it; tours end by killing the client). */
	private static final Pattern SAVE = Pattern.compile("\\bSAVE\\b");
	/** "SIGHT r": whether each skeleton within r blocks (across) of the player sees each armor stand there, as mobs judge it when they pick and shoot a target. */
	private static final Pattern SIGHT = Pattern.compile("SIGHT ([0-9]+)");
	/** "CLIP x y z x y z": what a ray between the two points hits, tested as mobs' sight and arrows test it (the blocks' collision). */
	private static final Pattern CLIP = Pattern.compile("CLIP (-?[0-9.]+) (-?[0-9.]+) (-?[0-9.]+) (-?[0-9.]+) (-?[0-9.]+) (-?[0-9.]+)");
	/** "SCALE x z half step": the ground and biomes over a square, for measuring a world's scale ({@link DevScale}). */
	private static final Pattern SCALE = Pattern.compile("SCALE (-?[0-9]+) (-?[0-9]+) ([0-9]+) ([0-9]+)");
	/** "STRUCTURES x0 z0 x1 z1": every structure block in Save mode over those columns saves its structure to disk, as its Save button does (a redstone signal saves it only in memory). For testing builds (structures/preview.py --builders). */
	private static final Pattern STRUCTURES = Pattern.compile("STRUCTURES (-?[0-9]+) (-?[0-9]+) (-?[0-9]+) (-?[0-9]+)");
	/** "QUIT": the game closes, so a test that has what it came for ends itself. */
	private static final Pattern QUIT = Pattern.compile("\\bQUIT\\b");
	/** Ticks to wait after the line: chunks load and their meshes build. */
	private static final int DELAY = 100;
	/** The name of the view waiting to be shot, and the ticks until it is (-1: none waits). */
	private static String pending;
	private static int countdown = -1;
	/** -Dterraintool.devshots.screen=Name: a screenshot of that screen 40 ticks after it opens (screenshots/screen_Name.png), then it closes. */
	private static final String SCREEN = System.getProperty("terraintool.devshots.screen");
	/** Ticks until that screen is shot (-1: no shot of it is due). */
	private static int screenCountdown = -1;

	private DevShots() {}

	/**
	 * Listens for the chat lines above and shoots on the client's ticks. Every screen is logged as
	 * it is set up; the warning of experimental settings is proceeded past, and the screen named
	 * for a shot starts its countdown.
	 */
	static void register() {
		dev.terraintool.platform.ClientEvents.MESSAGE.add(message -> heard(message.getString()));
		// /say from a function arrives as chat from the server.
		dev.terraintool.platform.ClientEvents.END_TICK.add(DevShots::tick);
		dev.terraintool.platform.ClientEvents.SCREEN_INIT.add((mc, screen) -> {
			String title = screen.getTitle().getString();
			System.out.println("DEVSHOT screen " + screen.getClass().getSimpleName() + ": " + title);
			if (screen.getClass().getSimpleName().equals(SCREEN) && screenCountdown < 0) {
				screenCountdown = 40;
			}
			if (screen instanceof ConfirmExperimentalFeaturesScreen || title.toLowerCase().contains("experimental")) {
				Widgets.of(screen).stream()
						.filter(w -> w instanceof Button && w.getMessage().getString().matches("(?i)proceed|yes|continue|i know what i'm doing!?"))
						.findFirst().ifPresent(w -> {
							System.out.println("DEVSHOT proceeding past " + title);
							((Button) w).onPress(new KeyEvent(257, 0, 0));
						});
			}
		});
	}

	/** Does what a message asks, if it holds any of the lines above (it may hold several). */
	private static void heard(String line) {
		Matcher l = LIGHT.matcher(line);
		if (l.find()) {
			light(new net.minecraft.core.BlockPos(Integer.parseInt(l.group(1)), Integer.parseInt(l.group(2)), Integer.parseInt(l.group(3))));
		}
		Matcher d = DHCOL.matcher(line);
		if (d.find()) {
			dhColumn(Integer.parseInt(d.group(1)), Integer.parseInt(d.group(2)));
		}
		if (SAVE.matcher(line).find()) {
			var server = Minecraft.getInstance().getSingleplayerServer();
			System.out.println("DEVSAVE asked, server " + (server != null));
			if (server != null) {
				server.execute(() -> {
					try {
						System.out.println("DEVSAVE " + server.saveEverything(false, true, true));
					} catch (RuntimeException e) {
						System.out.println("DEVSAVE failed: " + e);
					}
				});
			}
		}
		Matcher structures = STRUCTURES.matcher(line);
		if (structures.find()) {
			var server = Minecraft.getInstance().getSingleplayerServer();
			if (server != null) {
				int x0 = Integer.parseInt(structures.group(1)), z0 = Integer.parseInt(structures.group(2));
				int x1 = Integer.parseInt(structures.group(3)), z1 = Integer.parseInt(structures.group(4));
				server.execute(() -> saveStructures(server.overworld(), x0, z0, x1, z1));
			}
		}
		if (QUIT.matcher(line).find()) {
			Minecraft mc = Minecraft.getInstance();
			mc.execute(mc::stop);
		}
		Matcher scale = SCALE.matcher(line);
		if (scale.find()) {
			var server = Minecraft.getInstance().getSingleplayerServer();
			if (server != null) {
				int x = Integer.parseInt(scale.group(1)), z = Integer.parseInt(scale.group(2)), half = Integer.parseInt(scale.group(3)), step = Integer.parseInt(scale.group(4));
				server.execute(() -> DevScale.run(server, x, z, half, step));
			}
		}
		Matcher sight = SIGHT.matcher(line);
		if (sight.find()) {
			sight(Integer.parseInt(sight.group(1)));
		}
		Matcher clip = CLIP.matcher(line);
		if (clip.find()) {
			double[] v = new double[6];
			for (int i = 0; i < 6; i++) {
				v[i] = Double.parseDouble(clip.group(i + 1));
			}
			clip(new net.minecraft.world.phys.Vec3(v[0], v[1], v[2]), new net.minecraft.world.phys.Vec3(v[3], v[4], v[5]));
		}
		Matcher mobs = MOBS.matcher(line);
		if (mobs.find()) {
			mobs(Integer.parseInt(mobs.group(1)));
		}
		Matcher m = VIEW.matcher(line);
		if (m.find()) {
			pending = m.group(1);
			countdown = DELAY;
		}
	}

	/**
	 * "DHCOL": logs (DEVDH) what Distant Horizons holds for the column at (x, z) of the single-player
	 * level, asked through its API by name: the mod isn't built against it, and without it only a
	 * failure is logged.
	 */
	private static void dhColumn(int x, int z) {
		try {
			Class<?> delayed = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed");
			Object repo = delayed.getField("terrainRepo").get(null);
			Object proxy = delayed.getField("worldProxy").get(null);
			Class<?> proxyType = Class.forName("com.seibel.distanthorizons.api.interfaces.world.IDhApiWorldProxy");
			Object level = proxyType.getMethod("getSinglePlayerLevel").invoke(proxy);
			Class<?> repoType = Class.forName("com.seibel.distanthorizons.api.interfaces.data.IDhApiTerrainDataRepo");
			java.lang.reflect.Method column = null;
			for (java.lang.reflect.Method m : repoType.getMethods()) {
				if (m.getName().equals("getColumnDataAtBlockPos") && m.getParameterCount() == 4) {
					column = m;
				}
			}
			Object cache = repoType.getMethod("createSoftCache").invoke(repo);
			Object result = column.invoke(repo, level, x, z, cache);
			Object payload = result.getClass().getField("payload").get(result);
			StringBuilder s = new StringBuilder("DEVDH " + x + ", " + z + ": " + result.getClass().getField("success").get(result) + " " + result.getClass().getField("message").get(result));
			if (payload instanceof Object[] points) {
				for (Object p : points) {
					s.append(" | ").append(p);
				}
			}
			System.out.println(s);
		} catch (ReflectiveOperationException | RuntimeException e) {
			System.out.println("DEVDH " + x + ", " + z + " failed: " + e);
		}
	}

	/**
	 * "SIGHT": logs (DEVSIGHT), for each skeleton and each armor stand within r blocks (across) of
	 * the player in the overworld, whether the skeleton has a line of sight to the stand. Asked on
	 * the integrated server's thread; nothing without one.
	 */
	private static void sight(int r) {
		Minecraft mc = Minecraft.getInstance();
		var server = mc.getSingleplayerServer();
		if (server == null || mc.player == null) {
			return;
		}
		var at = mc.player.position();
		server.execute(() -> {
			java.util.List<net.minecraft.world.entity.LivingEntity> eyes = new java.util.ArrayList<>(), stands = new java.util.ArrayList<>();
			for (var e : server.overworld().getAllEntities()) {
				if (Math.hypot(e.getX() - at.x, e.getZ() - at.z) > r || !(e instanceof net.minecraft.world.entity.LivingEntity living)) {
					continue;
				}
				String kind = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
				if (kind.equals("skeleton")) {
					eyes.add(living);
				} else if (kind.equals("armor_stand")) {
					stands.add(living);
				}
			}
			java.util.Comparator<net.minecraft.world.entity.LivingEntity> order = java.util.Comparator
					.comparingDouble((net.minecraft.world.entity.LivingEntity e) -> e.getZ()).thenComparingDouble(e -> e.getX());
			eyes.sort(order);
			stands.sort(order);
			for (var s : eyes) {
				for (var t : stands) {
					System.out.printf(java.util.Locale.ROOT, "DEVSIGHT skeleton %.2f %.3f %.2f -> stand %.2f %.3f %.2f: %s%n", s.getX(), s.getY(), s.getZ(), t.getX(), t.getY(), t.getZ(),
							s.hasLineOfSight(t) ? "SEES" : "blocked");
				}
			}
		});
	}

	/**
	 * "CLIP": logs (DEVCLIP) the first block whose collision shape a ray from one point to the other
	 * hits in the integrated server's overworld (fluids don't count), or MISS.
	 */
	private static void clip(net.minecraft.world.phys.Vec3 from, net.minecraft.world.phys.Vec3 to) {
		var server = Minecraft.getInstance().getSingleplayerServer();
		if (server == null) {
			return;
		}
		server.execute(() -> {
			var level = server.overworld();
			var hit = level.clip(new net.minecraft.world.level.ClipContext(from, to, net.minecraft.world.level.ClipContext.Block.COLLIDER,
					net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
			System.out.printf(java.util.Locale.ROOT, "DEVCLIP %s -> %s: %s%n", from, to, hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? "MISS"
					: "HIT " + level.getBlockState(hit.getBlockPos()) + " at " + hit.getBlockPos().toShortString() + " " + hit.getLocation());
		});
	}

	/**
	 * "MOBS": logs (DEVMOBS) how many mobs of each kind the integrated server's overworld has within
	 * r blocks (across) of the player.
	 */
	private static void mobs(int r) {
		Minecraft mc = Minecraft.getInstance();
		var server = mc.getSingleplayerServer();
		if (server == null || mc.player == null) {
			return;
		}
		var at = mc.player.position();
		server.execute(() -> {
			var level = server.overworld();
			java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
			for (var e : level.getAllEntities()) {
				if (e instanceof net.minecraft.world.entity.Mob && Math.hypot(e.getX() - at.x, e.getZ() - at.z) <= r) {
					counts.merge(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(), 1, Integer::sum);
				}
			}
			System.out.println("DEVMOBS " + (int) at.x + " " + (int) at.z + " r " + r + ": " + counts);
		});
	}

	/**
	 * "LIGHT": logs (DEVLIGHT) the sky and block light at pos, the sky light above it, its block and
	 * its biome as the client has them, and the sky light there and above as the integrated server's
	 * overworld has it.
	 */
	/** Has every structure block in Save mode in the chunks over x0..x1, z0..z1 save to disk, and prints how many did ("DEVSTRUCTURES saved n, failed m"). On the server's thread. */
	private static void saveStructures(net.minecraft.server.level.ServerLevel level, int x0, int z0, int x1, int z1) {
		int saved = 0, failed = 0;
		for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
			for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
				for (var be : new java.util.ArrayList<>(level.getChunk(cx, cz).getBlockEntities().values())) {
					if (be instanceof net.minecraft.world.level.block.entity.StructureBlockEntity block
							&& block.getMode() == net.minecraft.world.level.block.state.properties.StructureMode.SAVE) {
						if (block.saveStructure()) {
							saved++;
						} else {
							failed++;
						}
					}
				}
			}
		}
		System.out.println("DEVSTRUCTURES saved " + saved + ", failed " + failed);
	}

	private static void light(net.minecraft.core.BlockPos pos) {
		Minecraft mc = Minecraft.getInstance();
		StringBuilder s = new StringBuilder("DEVLIGHT " + pos.toShortString());
		if (mc.level != null) {
			s.append(" client sky ").append(mc.level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos))
					.append(" block ").append(mc.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos))
					.append(" above sky ").append(mc.level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos.above()))
					.append(" state ").append(mc.level.getBlockState(pos))
					.append(" biome ").append(mc.level.getBiome(pos).unwrapKey().map(k -> k.identifier().toString()).orElse("?"));
		}
		var server = mc.getSingleplayerServer();
		if (server != null) {
			var level = server.overworld();
			s.append(" | server sky ").append(level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos))
					.append(" above ").append(level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos.above()));
		}
		System.out.println(s);
	}

	/**
	 * Each client tick: keeps the HUD hidden in a world, and takes the screen's shot or a view's when
	 * its countdown ends.
	 */
	private static void tick(Minecraft mc) {
		if (mc.level != null && !mc.gui.hud.isHidden()) {
			mc.gui.hud.toggle();
		}
		if (screenCountdown >= 0 && --screenCountdown == 0 && mc.gui.screen() != null) {
			Screenshot.grab(mc.gameDirectory, "screen_" + SCREEN + ".png", mc.gameRenderer.mainRenderTarget(), 1, c -> {});
			System.out.println("DEVSHOT shot screen " + SCREEN);
			mc.gui.screen().onClose();
		}
		if (countdown < 0 || --countdown > 0) {
			return;
		}
		countdown = -1;
		String name = "view_" + pending + ".png";
		Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, c -> {});
		System.out.println("DEVSHOT " + name);
	}
}
