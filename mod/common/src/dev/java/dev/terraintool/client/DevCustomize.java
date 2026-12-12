package dev.terraintool.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.PresetEditor;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Development only, with {@code -Dterraintool.devshots=true} and a {@code devcustomize.flag}
 * file in the game directory: goes through Customize for a new world of continents unattended,
 * taking screenshots ({@code customize*.png}) of the screen, a continent's page (one with pictures), the
 * structures' pages, The Arctic's plants and animals and the screen after changing things (one
 * continent, The Arctic only, with carrots and horses and no polar bears; vanilla's structures each
 * as chosen, igloos very common), then creates the world (named "Customize Test"), reports what its
 * generator and its kept definition got and what is round the spawn (carrots, horses, the nearest
 * igloo and village), and quits.
 *
 * <p>The flag file may instead say a spacing to set first ({@code sea=0.05}, km), vanilla's
 * structures on ({@code vanilla=on}), a terrain ({@code terrain=blocky} or {@code terrain=vanilla}:
 * its button pressed till it says so; Smooth when it says none), continents of mixed biomes ({@code biomes=mixed}: the
 * Biomes button pressed), and views ({@code view=name,x,y,z,yaw,pitch}, or
 * {@code view=name,visit,village,x,z} for the village, or structure by id, nearest (x, z), a line
 * each): then the map is shot, the world is made as it is ("Views Test"), and each view is shot
 * ({@code view_name.png}), at noon in clear weather, before it quits.
 *
 * <p>If the world isn't made (a jar without the generator for this computer: ClientWorldGuard),
 * the message it gets instead is shot ({@code customize_not_made.png}) and it quits. The flag
 * file's {@code open=name} opens that save instead of making a world, to see the same.
 *
 * <p>{@code terrainshots} in the flag file: Customize shot once with each terrain
 * ({@code customize_smooth.png}, {@code _blocky}, {@code _vanilla}) with nothing hovered or focused,
 * then once with the mouse on the Terrain button, its tooltip showing
 * ({@code customize_terrain_tooltip.png}), and it quits without making a world. Shoot it with the
 * window at the size wanted ({@code --width 1920 --height 1080}).
 */
final class DevCustomize {
	/**
	 * Where the run is (the cases of {@link #tick}: 0 the title screen, 1 Create World, 2 to 4 and 20
	 * to 33 Customize and its pages, 40 the terrain shots, 5 and 51 Create World again, 6 the world
	 * opening, 7 to 11 the world made, 80 to 84 the views, 97 the world not made, 99 over), and the
	 * client ticks to wait before its next step.
	 */
	private static int state, wait;
	/** The Customize screen, once it is open. */
	private static CustomizeContinentsScreen screen;
	/** The Arctic (the continent type the run picks and changes), and the type the world is to start on. */
	private static ContinentChoices.Entry arctic, start;
	/** From the flag file: a spacing to set first (km), and the views to shoot in the world made. */
	private static double sea = Double.NaN;
	/** {@code vanilla=on} in the flag: vanilla's structures all on. */
	private static boolean vanillaOn;
	/** The terrain the flag asks for ({@code terrain=}); if it asks for none, smooth (set in Customize). */
	private static String terrain;
	/** {@code biomes=mixed} in the flag: the Biomes button pressed till it says Mixed. */
	private static boolean mixedBiomes;
	/** Whether the map has been given time to be charted again since the Biomes button was pressed. */
	private static boolean shotMixed;
	/** "plain" in the flag: the world made with the world type chosen and Customize never opened, as most players make one. */
	private static boolean plain;
	/** A save to open instead of making a world ({@code open=name}): to see it refused without the generator. */
	private static String open;
	/** Set once a visit's search is done (it can take a while: biomes are checked far and wide). */
	private static volatile boolean visited;
	/**
	 * The flag's views, each split at its commas (name, x, y, z, yaw, pitch, or name, "visit", what,
	 * x, z), and the one whose turn it is.
	 */
	private static final java.util.List<String[]> views = new java.util.ArrayList<>();
	private static int view;
	/** "terrainshots" in the flag: the screen shot with each terrain, then quit (see the class comment). */
	private static boolean terrainShots;
	/** The next step of the terrain shots ({@link #terrainShots(Minecraft)}). */
	private static int terrainShot;
	/** Where the mouse is held while shooting (window pixels), or NaN. */
	private static double mouseX = Double.NaN, mouseY;

	private DevCustomize() {}

	/** Has the run go on the client's ticks, from the title screen. */
	static void register() {
		dev.terraintool.platform.ClientEvents.END_TICK.add(DevCustomize::tick);
	}

	/** Whether the flag file ({@code devcustomize.flag}) is in the game directory. Reads what it says if so. */
	static boolean wanted(Path gameDir) {
		Path flag = gameDir.resolve("devcustomize.flag");
		if (!Files.exists(flag)) {
			return false;
		}
		try {
			for (String line : Files.readAllLines(flag, StandardCharsets.UTF_8)) {
				if (line.startsWith("sea=")) {
					sea = Double.parseDouble(line.substring(4).trim());
				} else if (line.trim().equals("vanilla=on")) {
					vanillaOn = true;
				} else if (line.trim().startsWith("open=")) {
					open = line.trim().substring(5);
				} else if (line.trim().equals("plain")) {
					plain = true;
				} else if (line.trim().equals("terrainshots")) {
					terrainShots = true;
				} else if (line.trim().equals("biomes=mixed")) {
					mixedBiomes = true;
				} else if (line.trim().startsWith("terrain=")) {
					terrain = line.trim().substring(8);
				} else if (line.startsWith("view=")) {
					views.add(line.substring(5).trim().split(","));
				}
			}
		} catch (Exception e) {
			System.out.println("DEVCUSTOMIZE flag unreadable: " + e);
		}
		return true;
	}

	/** Saves a screenshot of what the game shows under that file name, and logs it. */
	private static void shot(Minecraft mc, String name) {
		Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, c -> {});
		System.out.println("DEVCUSTOMIZE shot " + name);
	}

	/** Customize's Terrain button, found by its label. */
	private static java.util.Optional<Button> terrainButton() {
		return Widgets.of(screen).stream().filter(w -> w instanceof Button && w.getMessage().getString().startsWith("Terrain:"))
				.map(w -> (Button) w).findFirst();
	}

	/** As a player would: the terrain button, pressed till it says so. */
	private static void pressTerrainTill(String wanted) {
		for (int k = 0; k < 3 && !screen.choices.terrain.equals(wanted); k++) {
			terrainButton().ifPresent(b -> b.onPress(new KeyEvent(257, 0, 0)));
		}
	}

	/** The terrain shots, a step a call: each terrain set and, once the screen has drawn it, shot; then the tooltip; then quit. */
	private static void terrainShots(Minecraft mc) {
		String[] order = {"smooth", "blocky", "vanilla"};
		int step = terrainShot++;
		if (step < order.length * 2) {
			if (step % 2 == 0) {
				pressTerrainTill(order[step / 2]);
				screen.setFocused(null);
				// The top-left corner: over nothing, so no tooltip.
				mouseX = 4;
				mouseY = 4;
				wait = 20;
			} else {
				System.out.println("DEVCUSTOMIZE terrain: " + screen.choices.terrain);
				shot(mc, "customize_" + order[step / 2] + ".png");
				wait = 5;
			}
		} else if (step == order.length * 2) {
			pressTerrainTill("blocky");
			screen.setFocused(null);
			double scale = (double) mc.getWindow().getScreenWidth() / mc.getWindow().getGuiScaledWidth();
			terrainButton().ifPresent(b -> {
				mouseX = (b.getX() + b.getWidth() * 0.5) * scale;
				mouseY = (b.getY() + b.getHeight() * 0.5) * scale;
			});
			wait = 30;
		} else if (step == order.length * 2 + 1) {
			shot(mc, "customize_terrain_tooltip.png");
			wait = 20;
		} else {
			mc.stop();
			state = 99;
		}
	}

	/** A row of a list in or out, at a rate. */
	private static void set(java.util.List<ChoiceListScreen.Row> rows, String id, boolean on, int rate) {
		rows.stream().filter(r -> r.id.equals(id)).forEach(r -> {
			r.on = on;
			r.rate = rate;
		});
	}

	/** Where the nearest of some structures is, or null (26.2 finds none by a set of them, only its generator does). */
	private static net.minecraft.core.BlockPos nearest(net.minecraft.server.level.ServerLevel level,
			net.minecraft.core.HolderSet<net.minecraft.world.level.levelgen.structure.Structure> set, net.minecraft.core.BlockPos from, int radius, boolean skip) {
		var found = level.getChunkSource().getGenerator().findNearestMapStructure(level, set, from, radius, skip);
		return found == null ? null : found.getFirst();
	}

	/** Takes the player above the nearest vanilla village or igloo, looking down on it. */
	private static void visit(Minecraft mc, String what) {
		var server = mc.getSingleplayerServer();
		server.execute(() -> {
			var level = server.overworld();
			net.minecraft.core.BlockPos from = server.getPlayerList().getPlayers().get(0).blockPosition();
			var structures = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE);
			net.minecraft.core.BlockPos at = what.equals("village")
					? level.findNearestMapStructure(net.minecraft.tags.StructureTags.VILLAGE, from, 100, false)
					: nearest(level, net.minecraft.core.HolderSet.direct(what.equals("igloo")
							? structures.getOrThrow(net.minecraft.world.level.levelgen.structure.BuiltinStructures.IGLOO)
							: structures.getOrThrow(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE,
									net.minecraft.resources.Identifier.parse(what)))), from, 100, false);
			if (at == null) {
				System.out.println("DEVCUSTOMIZE no " + what + " near");
				visited = true;
				return;
			}
			level.getChunk(at.getX() >> 4, at.getZ() >> 4);
			int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, at.getX(), at.getZ());
			System.out.println("DEVCUSTOMIZE " + what + " at " + at.getX() + " " + y + " " + at.getZ());
			String tp = "tp @p " + (at.getX() - 18) + " " + (y + 22) + " " + (at.getZ() - 18) + " -45 40";
			server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "gamemode spectator @p");
			server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), tp);
			visited = true;
		});
	}

	/** How many times part occurs in text. */
	private static int count(String text, String part) {
		int n = 0;
		for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) {
			n++;
		}
		return n;
	}

	/** The blocks other than vanilla's in the loaded chunks within 96 blocks of a point (none in a world of vanilla blocks alone). */
	private static void countNotVanilla(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at) {
		java.util.Map<String, Integer> modded = new java.util.TreeMap<>();
		for (int cx = (at.getX() - 96) >> 4; cx <= (at.getX() + 96) >> 4; cx++) {
			for (int cz = (at.getZ() - 96) >> 4; cz <= (at.getZ() + 96) >> 4; cz++) {
				if (level.hasChunk(cx, cz)) {
					for (var section : level.getChunk(cx, cz).getSections()) {
						section.getStates().count((s, n) -> {
							var key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock());
							if (!key.getNamespace().equals("minecraft")) {
								modded.merge(key.toString(), n, Integer::sum);
							}
						});
					}
				}
			}
		}
		System.out.println("DEVCUSTOMIZE blocks not vanilla's round " + at.getX() + " " + at.getZ() + ": " + modded.size() + " kinds " + modded);
	}

	/**
	 * The run, a step each client tick once the wait since the last is over: what {@code state} says
	 * is done (or waited for, where the game has yet to show a screen or open the world), and the
	 * state and the wait are set for the next.
	 */
	private static void tick(Minecraft mc) {
		if (!Double.isNaN(mouseX)) {
			// Held there each tick, whatever the real mouse does.
			((dev.terraintool.client.mixin.dev.MouseHandlerInvoker) mc.mouseHandler).terraintool$onMove(mc.getWindow().handle(), mouseX, mouseY);
		}
		if (wait > 0) {
			wait--;
			return;
		}
		switch (state) {
			case 0 -> {
				if (mc.gui.screen() instanceof TitleScreen && open != null) {
					System.out.println("DEVCUSTOMIZE opening " + open);
					mc.createWorldOpenFlows().openWorld(open, () -> mc.gui.setScreen(new TitleScreen()));
					state = 6;
					wait = 20;
				} else if (mc.gui.screen() instanceof TitleScreen) {
					CreateWorldScreen.openFresh(mc, () -> mc.gui.setScreen(new TitleScreen()));
					state = 1;
					wait = 40;
				}
			}
			case 1 -> {
				if (mc.gui.screen() instanceof CreateWorldScreen c) {
					WorldCreationUiState ui = c.getUiState();
					ui.setName(views.isEmpty() ? "Customize Test" : "Views Test");
					ui.setSeed("1907");
					ui.getNormalPresetList().stream().filter(t -> t.preset() != null && t.preset().is(CustomizeContinentsScreen.PRESET)).findFirst().ifPresent(ui::setWorldType);
					if (plain) {
						System.out.println("DEVCUSTOMIZE plain: Customize not opened");
						state = 5;
						wait = 40;
						return;
					}
					PresetEditor editor = ui.getPresetEditor();
					System.out.println("DEVCUSTOMIZE editor " + editor);
					if (editor == null) {
						state = 99;
						return;
					}
					mc.gui.setScreen(editor.createEditScreen(c, ui.getSettings()));
					state = 2;
					wait = 240;
				}
			}
			case 2 -> {
				screen = (CustomizeContinentsScreen) mc.gui.screen();
				if (!Double.isNaN(sea) && screen.choices.oceanKm != sea) {
					screen.choices.oceanKm = sea;
					screen.changed();
					wait = 400;
					return;
				}
				if (vanillaOn && !screen.choices.vanillaMode.equals("on")) {
					screen.choices.vanillaMode = "on";
					screen.changed();
				}
				if (terrainShots) {
					state = 40;
					return;
				}
				// Smooth unless the flag says (the tests' worlds as before Blocky became the default).
				System.out.println("DEVCUSTOMIZE terrain starts at " + screen.choices.terrain);
				if (terrain == null) {
					terrain = "smooth";
				}
				{
					// As a player would: the terrain button, pressed till it says so.
					for (int k = 0; k < 3 && !screen.choices.terrain.equals(terrain); k++) {
						Widgets.of(screen).stream().filter(w -> w instanceof Button && w.getMessage().getString().startsWith("Terrain:"))
								.findFirst().ifPresent(w -> ((Button) w).onPress(new KeyEvent(257, 0, 0)));
					}
					System.out.println("DEVCUSTOMIZE terrain: " + screen.choices.terrain);
				}
				if (mixedBiomes) {
					// As a player would: the Biomes button, pressed till it says Mixed; the map follows.
					for (int k = 0; k < 2 && !screen.choices.mixed; k++) {
						Widgets.of(screen).stream().filter(w -> w instanceof Button && w.getMessage().getString().startsWith("Biomes:"))
								.findFirst().ifPresent(w -> ((Button) w).onPress(new KeyEvent(257, 0, 0)));
					}
					System.out.println("DEVCUSTOMIZE biomes mixed: " + screen.choices.mixed);
					if (!shotMixed) {
						shotMixed = true;
						wait = 400;
						return;
					}
				}
				shot(mc, "customize.png");
				if (!views.isEmpty()) {
					screen.finish(true);
					state = 5;
					wait = 20;
					return;
				}
				// A continent with pictures, if any has.
				screen.openDetail(screen.choices.entries.stream().filter(e -> !e.shots(mc).isEmpty()).findFirst().orElse(screen.choices.entries.get(0)));
				state = 3;
				wait = 60;
			}
			case 3 -> {
				shot(mc, "customize_detail.png");
				mc.gui.screen().onClose();
				// Continents without end, starting on the Dolomites: the map's spawn continent follows.
				start = screen.choices.entries.stream().filter(e -> e.name.equals("Dolomites")).findFirst().orElse(screen.choices.entries.get(1));
				screen.startOn(start);
				state = 20;
				wait = 240;
			}
			case 20 -> {
				shot(mc, "customize_start.png");
				String at = screen.layout == null ? "no layout" : screen.layout.placed().stream().filter(p -> p.i() == 0 && p.j() == 0)
						.map(p -> screen.choices.entries.get(p.recipe()).name).findFirst().orElse("no spawn cell");
				System.out.println("DEVCUSTOMIZE start asked " + start.name + ", the map's spawn continent " + at);
				// One continent keeps just the start on; another picked replaces it; back to procedural brings all back.
				long before = screen.choices.entries.stream().filter(e -> e.on).count();
				screen.setOneContinent(true);
				String kept = screen.choices.entries.stream().filter(e -> e.on).map(e -> e.name).toList().toString();
				arctic = screen.choices.entries.stream().filter(e -> e.name.equals("The Arctic")).findFirst().orElse(screen.choices.entries.get(0));
				screen.toggle(arctic);
				String picked = screen.choices.entries.stream().filter(e -> e.on).map(e -> e.name).toList().toString();
				screen.setOneContinent(false);
				long after = screen.choices.entries.stream().filter(e -> e.on).count();
				System.out.println("DEVCUSTOMIZE modes: " + before + " on, single keeps " + kept + ", picking the Arctic " + picked + ", procedural again " + after + " on");
				// One continent, a bigger one: The Arctic only, with carrots and horses and no polar bears.
				screen.choices.scale = 1.5;
				screen.setOneContinent(true);
				screen.toggle(arctic);
				set(screen.choices.plantRows(arctic), "wild_carrot", true, 3);
				set(screen.choices.animalRows(arctic), "horse", true, 4);
				set(screen.choices.animalRows(arctic), "polar_bear", false, 2);
				// Vanilla's structures each as chosen: igloos very common, no shipwrecks.
				screen.choices.vanillaMode = "custom";
				set(screen.choices.vanillaSets, "minecraft:igloos", true, 4);
				set(screen.choices.vanillaSets, "minecraft:shipwrecks", false, 2);
				System.out.println("DEVCUSTOMIZE vanilla sets " + screen.choices.vanillaSets.stream().map(r -> r.id).toList());
				// Structures: lighthouses left out, mines very common.
				for (ContinentChoices.Kind k : screen.choices.structureKinds) {
					if (k.id.equals("lighthouse")) {
						k.on = false;
					} else if (k.id.equals("abandoned_mine")) {
						k.rate = 4;
					}
				}
				System.out.println("DEVCUSTOMIZE structure kinds " + screen.choices.structureKinds.size());
				mc.gui.setScreen(screen.structuresScreen());
				state = 30;
				wait = 40;
			}
			case 40 -> terrainShots(mc);
			case 30 -> {
				shot(mc, "customize_structures.png");
				mc.gui.setScreen(screen.vanillaScreen());
				state = 31;
				wait = 40;
			}
			case 31 -> {
				shot(mc, "customize_vanilla.png");
				mc.gui.setScreen(new ChoiceListScreen(screen, arctic.name + ": plants", "", screen.choices.plantRows(arctic), null, "", screen::changed));
				state = 32;
				wait = 40;
			}
			case 32 -> {
				shot(mc, "customize_plants.png");
				mc.gui.setScreen(new ChoiceListScreen(screen, arctic.name + ": animals", "", screen.choices.animalRows(arctic), null, "", screen::changed));
				state = 33;
				wait = 40;
			}
			case 33 -> {
				shot(mc, "customize_animals.png");
				mc.gui.screen().onClose();
				screen.changed();
				state = 4;
				wait = 240;
			}
			case 4 -> {
				shot(mc, "customize_changed.png");
				screen.finish(true);
				state = 5;
				wait = 20;
			}
			case 5 -> {
				if (mc.gui.screen() instanceof CreateWorldScreen c) {
					System.out.println("DEVCUSTOMIZE generator " + c.getUiState().getSettings().selectedDimensions().overworld());
					c.getUiState().getSettings().selectedDimensions().get(net.minecraft.world.level.dimension.LevelStem.OVERWORLD)
							.ifPresent(s -> System.out.println("DEVCUSTOMIZE overworld height " + s.type().value().height()));
					if (c.getUiState().getSettings().selectedDimensions().overworld() instanceof dev.terraintool.world.ContinentsChunkGenerator g) {
						System.out.println("DEVCUSTOMIZE settings " + g.settings());
					}
					shot(mc, "customize_create.png");
					// The World tab, where the world type shows.
					c.children().stream().filter(e -> e instanceof net.minecraft.client.gui.components.tabs.TabNavigationBar).findFirst()
							.ifPresent(e -> ((net.minecraft.client.gui.components.tabs.TabNavigationBar) e).selectTab(1, false));
					state = 51;
					wait = 20;
				}
			}
			case 51 -> {
				if (mc.gui.screen() instanceof CreateWorldScreen c) {
					shot(mc, "customize_create_world.png");
					Widgets.of(c).stream()
							.filter(w -> w instanceof Button && w.getMessage().getString().equalsIgnoreCase("Create New World"))
							.findFirst().ifPresent(w -> ((Button) w).onPress(new KeyEvent(257, 0, 0)));
					state = 6;
					wait = 20;
				}
			}
			case 6 -> {
				if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.AlertScreen a) {
					// The world couldn't be made here (no generator: ClientWorldGuard): its message shot, then quit.
					System.out.println("DEVCUSTOMIZE world not made: " + a.getTitle().getString());
					state = 97;
					wait = 20;
					return;
				}
				if (mc.level != null && mc.getSingleplayerServer() != null) {
					state = views.isEmpty() ? 7 : 80;
					wait = 200;
				}
			}
			case 80 -> {
				if (view >= views.size()) {
					// What the world is made of round the last view (nothing of the mod's in a world of vanilla blocks).
					var counting = mc.getSingleplayerServer();
					net.minecraft.core.BlockPos last = mc.player.blockPosition();
					counting.execute(() -> countNotVanilla(counting.overworld(), last));
					state = 84;
					wait = 40;
					return;
				}
				String[] v = views.get(view);
				var server = mc.getSingleplayerServer();
				boolean find = v[1].equals("visit");
				server.execute(() -> {
					for (String c : new String[] { "gamemode spectator @a", "time set noon", "weather clear", "gamerule advance_time false",
							find ? "tp @a " + v[3] + " 250 " + v[4] : "tp @a " + v[1] + " " + v[2] + " " + v[3] + " " + v[4] + " " + v[5] }) {
						server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), c);
					}
				});
				state = find ? 82 : 81;
				wait = find ? 60 : 600;
			}
			case 84 -> {
				System.out.println("DEVCUSTOMIZE views done");
				mc.stop();
				state = 99;
			}
			case 82 -> {
				visited = false;
				visit(mc, views.get(view)[2]);
				state = 83;
			}
			case 83 -> {
				if (visited) {
					state = 81;
					wait = 600;
				}
			}
			case 81 -> {
				shot(mc, "view_" + views.get(view)[0] + ".png");
				view++;
				state = 80;
				wait = 10;
			}
			case 7 -> {
				shot(mc, "customize_world.png");
				Path kept = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).resolve("terraintool").resolve("world.json");
				try {
					JsonObject def = JsonParser.parseString(Files.readString(kept, StandardCharsets.UTF_8)).getAsJsonObject();
					System.out.println("DEVCUSTOMIZE kept rules " + def.get("rules"));
					StringBuilder w = new StringBuilder();
					for (JsonElement r : def.getAsJsonArray("recipes")) {
						JsonObject o = r.getAsJsonObject();
						w.append(o.get("name").getAsString()).append('=').append(o.get("weight")).append("; ");
					}
					System.out.println("DEVCUSTOMIZE kept weights " + w);
					System.out.println("DEVCUSTOMIZE kept structures " + def.get("structures"));
					System.out.println("DEVCUSTOMIZE kept vanilla " + def.get("vanilla_structures"));
					System.out.println("DEVCUSTOMIZE kept terrain " + def.get("terrain") + ", trees " + def.get("vanilla_trees")
							+ "; smooth ground off " + dev.terraintool.block.SmoothGround.blockyWorld);
					String text = def.toString();
					System.out.println("DEVCUSTOMIZE kept tuning: hardy carrots " + count(text, "\"hardy\":true") + ", anywhere horses "
							+ count(text, "\"anywhere\":true") + ", polar bears at 0 " + count(text, "{\"animal\":\"polar_bear\",\"weight\":0.0"));
				} catch (Exception e) {
					System.out.println("DEVCUSTOMIZE kept definition unreadable: " + e);
				}
				System.out.println("DEVCUSTOMIZE player at " + mc.player.blockPosition());
				// What is round the spawn: carrots on the ground, horses, bears; the nearest igloo and village.
				var server = mc.getSingleplayerServer();
				net.minecraft.core.BlockPos at = mc.player.blockPosition();
				server.execute(() -> {
					var level = server.overworld();
					int carrots = 0;
					var carrot = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.parse("terraintool:wild_carrot"));
					for (int x = at.getX() - 96; x <= at.getX() + 96; x++) {
						for (int z = at.getZ() - 96; z <= at.getZ() + 96; z++) {
							if (!level.hasChunk(x >> 4, z >> 4)) {
								continue;
							}
							int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z);
							for (int dy = -2; dy <= 0; dy++) {
								if (level.getBlockState(new net.minecraft.core.BlockPos(x, y + dy, z)).is(carrot)) {
									carrots++;
								}
							}
						}
					}
					var box = new net.minecraft.world.phys.AABB(at).inflate(160, 200, 160);
					System.out.println("DEVCUSTOMIZE round the spawn: carrots " + carrots + ", horses "
							+ level.getEntities(net.minecraft.world.entity.EntityTypes.HORSE, box, e -> true).size() + ", polar bears "
							+ level.getEntities(net.minecraft.world.entity.EntityTypes.POLAR_BEAR, box, e -> true).size());
					for (String c : new String[] { "locate structure minecraft:igloo", "locate structure #minecraft:village", "locate structure minecraft:shipwreck" }) {
						System.out.println("DEVCUSTOMIZE " + c);
						server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), c);
					}
				});
				state = 8;
				wait = 100;
			}
			case 8 -> {
				// The nearest village, then the nearest igloo, from above.
				visit(mc, "village");
				state = 9;
				wait = 240;
			}
			case 9 -> {
				shot(mc, "customize_village.png");
				visit(mc, "igloo");
				state = 10;
				wait = 240;
			}
			case 10 -> {
				shot(mc, "customize_igloo.png");
				state = 11;
				wait = 20;
			}
			case 11 -> {
				System.out.println("DEVCUSTOMIZE done");
				mc.stop();
				state = 99;
			}
			case 97 -> {
				shot(mc, "customize_not_made.png");
				state = 11;
				wait = 20;
			}
			default -> {
			}
		}
	}
}
