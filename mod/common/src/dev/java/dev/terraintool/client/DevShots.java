package dev.terraintool.client;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.worldselection.ConfirmExperimentalFeaturesScreen;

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
				dev.terraintool.client.Widgets.of(screen).stream()
						.filter(w -> w instanceof Button && w.getMessage().getString().matches("(?i)proceed|yes|continue|i know what i'm doing!?"))
						.findFirst().ifPresent(w -> {
							System.out.println("DEVSHOT proceeding past " + title);
							// Pressed a moment later: 1.20.1 shows this warning before letting go of the
							// world's lock, and opening it again at once found it still locked.
							mc.tell(((Button) w)::onPress);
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
			// This version's ClipContext takes an entity for its collision context (it can't be none): a
			// marker stands in, and the blocks' shapes are read as for no entity, as the newer game's empty context reads them.
			var standIn = net.minecraft.world.entity.EntityType.MARKER.create(level);
			var hit = level.clip(new net.minecraft.world.level.ClipContext(from, to, net.minecraft.world.level.ClipContext.Block.COLLIDER,
					net.minecraft.world.level.ClipContext.Fluid.NONE, standIn) {
				@Override
				public net.minecraft.world.phys.shapes.VoxelShape getBlockShape(net.minecraft.world.level.block.state.BlockState state,
						net.minecraft.world.level.BlockGetter getter, net.minecraft.core.BlockPos pos) {
					return net.minecraft.world.level.ClipContext.Block.COLLIDER.get(state, getter, pos, net.minecraft.world.phys.shapes.CollisionContext.empty());
				}
			});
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
	private static void light(net.minecraft.core.BlockPos pos) {
		Minecraft mc = Minecraft.getInstance();
		StringBuilder s = new StringBuilder("DEVLIGHT " + pos.toShortString());
		if (mc.level != null) {
			s.append(" client sky ").append(mc.level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos))
					.append(" block ").append(mc.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos))
					.append(" above sky ").append(mc.level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos.above()))
					.append(" state ").append(mc.level.getBlockState(pos))
					.append(" biome ").append(mc.level.getBiome(pos).unwrapKey().map(k -> k.location().toString()).orElse("?"));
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
		if (mc.level != null && !mc.options.hideGui) {
			mc.options.hideGui = !mc.options.hideGui;
		}
		if (screenCountdown >= 0 && --screenCountdown == 0 && mc.screen != null) {
			Screenshot.grab(mc.gameDirectory, "screen_" + SCREEN + ".png", mc.getMainRenderTarget(), c -> {});
			System.out.println("DEVSHOT shot screen " + SCREEN);
			mc.screen.onClose();
		}
		if (countdown < 0 || --countdown > 0) {
			return;
		}
		countdown = -1;
		String name = "view_" + pending + ".png";
		Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), c -> {});
		System.out.println("DEVSHOT " + name);
	}
}
