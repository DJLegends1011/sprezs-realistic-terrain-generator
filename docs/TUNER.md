# Sprez's Terrain Tuner

The tuner is the app I shape SRTG's continents in. It shows a continent in 3D and changes it as you move sliders: how big it is, how tall its mountains are, how much it rains, which trees grow where. It runs the same generator as the game, so the land it shows is the land you get in Minecraft.

You can start from any continent that comes with SRTG, change it, and keep it as one of your own. Then there are two ways to play it. You can export part of it as a world of its own, or send a whole world of your continents to the game, so that new SRTG worlds are made of them.

![The tuner, with the Dolomites open](images/tuner/main.png)

## Getting it

The tuner runs on Windows 10 and 11, 64-bit.

1. Open the [releases page](https://github.com/sprezmods/sprezs-realistic-terrain-generator/releases) and find the newest release called Sprez's Terrain Tuner. Its tag starts with `tuner/`, and the mods' releases are on the same page.
2. Download `Sprez-Terrain-Tuner-<version>-windows.zip` from it and unzip it anywhere. You get a folder with the program and its licence files. There is nothing to install.
3. Run `Sprez's Terrain Tuner.exe` from that folder.

The program isn't signed, so the first time you run it Windows may stop it with "Windows protected your PC". Choose **More info**, then **Run anyway**. If the tuner doesn't open at all, install Microsoft's WebView2 Runtime, which a few older copies of Windows 10 lack.

While it starts, it shows the Sprez mark.

![The tuner starting](images/tuner/splash.png)

The tuner draws Minecraft's blocks with the textures of your own copy of the game, so install Minecraft with the official launcher and run it once before you start. Without it the tuner draws flat colours, and it can't export or send worlds to the game, because it has nowhere to put them. The line under the tuner's name says which it found.

The tuner looks for the game in the official launcher's folder, `%APPDATA%\.minecraft`. If you play through another launcher with folders of its own for each instance, the tuner still reads and writes that folder: move an exported world from its `saves` folder into your instance's, and copy `config\terraintool\world.json` from it into your instance's `config\terraintool` folder.

Your continents, tree species, reference photos and your last session are kept in `%APPDATA%\dev.terraintool.tuner`, with up to 20 copies of earlier sessions in `backups`. To remove the tuner, delete its folder, and that one too if you don't want them any more.

## Finding your way round

The window has the 3D view on the left and the panel on the right. Everything you can change is in the panel, and the view shows the result. The tuner's colours follow Windows' light or dark mode.

In the view:

* Drag with the left mouse button to turn round, drag with the right button to slide across the land, and scroll to zoom.
* Double-click a spot on the land to look there. A single click leaves the view where it is.
* **Orbit** is the camera you start with. **Walk** puts you on the ground: click in the view to look round with the mouse, then WASD to move, Shift to sprint, F to fly, Space and C to go up and down while flying, and Esc to let go of the mouse.
* **Whole continent** frames all of it, and **Close up** closes in on where the view looks.
* **Chunk grid** draws Minecraft's chunk borders on the land.
* **World** opens the world view, [further down](#the-world-view).

The box at the top left has the continent's name, and says when it has unsaved changes. While the tuner is working on the view, a note at the top right says what it's doing.

The map at the bottom left shows the whole continent from above. The red dot is where the view looks, and the white square is the area drawn in real blocks around it. Click the map to look somewhere else. **Relief** shows the land in its own colours, and **Biomes** tints it in the biome's colour.

![The map, in Relief and in Biomes](images/tuner/map.png)

The box at the bottom right has numbers about what you're looking at: the heights around you, the continent's highest point, how steep it is, its rivers and lakes. It also says when something came out differently from what the settings ask, like lakes made smaller to fit the ground, or a continent too dry for rivers. A line in red is a problem to fix: land higher than the top of the world, which the game would cut off, or slopes steeper than real mountains have.

The panel opens with the continent: its name, the buttons to save it, the continents you've saved and the ones you can start from. Below that are its sections. Click a section's name to open or close it.

![The panel's sections](images/tuner/panel-sections.png)

## Shaping a continent

### Starting one

The quickest start is one of SRTG's own continents. Under **New continent from a built-in biome**, pick one and press **Start**. The list has the starter continents, the Natural Wonders, and plain biomes. The starter continents and the Natural Wonders start on a continent shape of their own. A plain biome starts on the shape you had open.

What you had open is set aside, and a **Back to** button under the list brings it back.

### The sliders

Every setting is a slider with a line under it saying what it does. A change applies when you let go of the slider, and the view is drawn again (a big change can take a few seconds). Double-click a slider to put it back to its default.

* **Shape** is the continent itself. **Continent size** is the width of the square it's built in, and the continent fills roughly the middle of it. **Land** is how much of that square is land. **Coast shape** at 0 makes one compact landmass with a smooth outline, and higher breaks the coast into bays, sounds, headlands, inland seas and islands. **Simulation cell** is how fine the simulation is: a smaller cell is finer and slower. Under **Scale** are the metres per block, the sea level and the top of the world.
* **Terrain** starts with the **Landform**: ridges and valleys, canyons, dunes, savanna, peatland, chalk coast, fjords, keys, a lagoon or a plateau. Each landform has sliders of its own. Then come the ones every continent has, like **Relief** (how high the summits rise), **Valley spacing** (with relief, how steep the slopes are), rock hardness, volcanoes, glaciation, temperature, rain and wind.
* **Water** has the rivers, lakes, glaciers, icebergs and salt flats.
* **Forest** has how much of the land is under trees, how close they stand, the clearings and the size of the trees. The curve under **Tree height by altitude** says how tall trees grow from the continent's lowest land on the left to its highest on the right: drag its points up and down, and double-click one to put it back to 100%. Under **Species**, each tree species has a share.
* **Ground plants** has how much ground is covered, and a share for each plant.
* **Caves** has the tunnels, caverns and lava lakes. They don't change the land, so the 3D view doesn't show them, but the game and exports have them.
* **Physics** has the constants the biome was tuned with. You can leave them alone.

The view shows the continent at the world's continent scale, ×0.85 unless you change it in the world view, and the box at the top left says so. The sizes you save don't change with it.

![The Forest section, with the tree height curve](images/tuner/forest.png)

### Ranges and rerolling

A continent you save is a recipe. Every setting in it is either one value or a range. Press **↔** beside a slider to give it a range, and drag the two handles to its lowest and highest values. Press **↔** again to go back to one value: it keeps the value drawn for the continent on screen.

In a world, every continent made from your recipe draws each ranged setting from within its range, using a seed of its own, so no two come out quite alike. The view shows one of them. Its seed is under **Permutation shown**, and the line under it says what each ranged setting came out as. **Reroll** shows another, **Previous** goes back to the one before, and you can type a seed to see that one. Rerolling doesn't change the recipe.

![The Shape section, with ranges on three settings](images/tuner/shape.png)

On a slider with a range, the number beside it is the value drawn for the continent you see ("here"), and the line under the slider is the range.

### The view

The **View** section changes only how the continent is drawn:

* **Detail**: **Normal** draws real blocks within 256 blocks of where the view looks, **High** within 512. High takes longer after each change and works the graphics card harder.
* **Time of day** moves the sun, and the light, shadows, sky and haze follow it.
* **Show trees, plants and structures** draws them where the real blocks are.
* **Look at the main river** takes you to the continent's biggest river.

### Tree lab

Open the **Tree lab** section and the 3D view shows a tree species instead, grown block by block the way exports grow it. Pick a species, then change its form, bark, foliage and shape, and see it young, half-grown or grown, in a forest or in the open. Close the section to go back to the land.

![The Tree lab](images/tuner/tree-lab.png)

**Save** keeps your changes. Saving one of SRTG's species changes it on every continent that plants it, and **Back to the built-in species** undoes that. **Save as new species** makes a species of your own: give it a share under **Forest** to plant it.

Species you make or change here are planted in the 3D view, in exports and in the game: **Use in Minecraft** sends them with the continents, and SRTG 1.0.1 or later plants them.

### Reference photos

If you're after a real place, add photos of it in **Reference photos**, with **Add photos…** or by pasting one with Ctrl+V while the section is open. They stay on your computer, in the tuner's data folder. Click a photo to lay it over the view, turn the camera until the land lines up, and press **Keep this view with the photo** to come back to that view whenever you show it again. **View angle** matches the camera to the photo's lens: a phone photo is about 50°.

### Pipeline stages

**Pipeline stages** lets you switch off steps of the generation, like erosion, rivers or lakes, so you can see what each one adds. An export is made with them as they are, so switch them all back on before you export. They aren't saved with a continent.

## Saving and opening your continents

![The continent card](images/tuner/continent-card.png)

The first time you save a continent, **Save…** asks for a name. After that the button says **Save** and the continent's name, and saves over it. It's faded while there's nothing new to save. **Save as…** keeps it under another name, and the one you had stays as it was last saved.

If you save under the name of another continent you have, the tuner asks before it replaces it: **Replace** it, or **Cancel** and pick another name. Names that differ only in capitals or punctuation, like Glen Etive and glen-etive, count as the same name.

A saved continent keeps every section above **View**, and its ranges. It also keeps the seed of the permutation shown, so it opens on the same one.

Your saved continents are listed under **Your continents**. Click **open** beside one to open it. What you had open is set aside, and **Back to** brings it back. To delete one, click its **×**, then click **delete?** within a couple of seconds. That can't be undone.

When you close the tuner, what you had open stays for next time, unsaved changes too.

Each saved continent is one file in the `presets` folder in `%APPDATA%\dev.terraintool.tuner`. To give one to a friend, send them the file and have them put it in their own `presets` folder.

## The world view

Press **World** above the view to see the world the game would make from your saved continents. Each continent in it is rolled from one of them, with a seed of its own, so a continent with ranges comes out a little different every time it turns up. Only saved continents are in the world, so save a continent before you look for it here.

![The world view](images/tuner/world.png)

Drag to move round, scroll to zoom, and click a continent to see its details in the panel. Double-click one, or press **Open in the continent view**, to open it in 3D on its own seed. **← Back to the continent** goes back to the 3D view.

The world's settings:

* **World seed** decides which continent goes where and what each one's seed is. **New seed** picks another, and **Spawn** takes you back to the continent you would start on. The seed is for looking: in Minecraft, the world uses the seed you give it.
* **Continent scale** makes every continent bigger or smaller without changing your recipes.
* **Distance between continents** is how much sea there is between neighbours.
* **One continent**, **Lower land on small continents**, **Spaced by their coasts** and **Mixed biomes** are switches: tick one to turn it on. The line under each says what it does on and off.
* **Mixed biomes** keeps each continent's own size, coast and type, and mixes one or two of the world's other types into it, in regions a few kilometres across. Keys and lagoons are never mixed, and small continents get fewer biomes.

![Part of the same world with Mixed biomes off (left) and on (right)](images/tuner/mixed-biomes.png)

Under the settings, a note says how big a typical continent is, and how long it takes to cross on foot and to sail to the next one.

**Continents in the world** lists your saved continents. Untick one to leave it out. Its rate says how often it turns up: Common is twice as often as Normal, Very common four times, Uncommon half as often and Rare a quarter.

![The world panel, with a continent picked](images/tuner/world-panel.png)

## Playing what you made

### Export to Minecraft

**Export to Minecraft** in the panel writes part or all of the continent on screen as a new world in your `saves` folder. It's a world of its own: past the exported area there's only flat ocean.

![The Export to Minecraft section](images/tuner/export.png)

* **World name** is the name the world gets in Minecraft. An export never writes over a world you have: if the name is taken, it adds a number.
* **Area** is a square of 1k, 2k, 4k or 8k blocks, centred where the view looks, or **Whole world**, the whole square the continent is built in. The map shows the square as a dashed yellow line. The line under the buttons says roughly how big the world will be and how long the export takes.
* **Game mode** is Creative or Survival.

![The area an export will write, on the map](images/tuner/export-area.png)

Press **Export world**. When it's done, the panel says what it wrote and where you'll spawn. Open Minecraft and find the world under Singleplayer.

The world is made for the newest Minecraft release you have installed, and the top of the section says which. It has to be 1.21.5 or newer: if every version you have is older, the section says so and there's nothing to export to. With SRTG in your `mods` folder (for Fabric or NeoForge) and Minecraft 26.3, the world gets SRTG's smooth ground, trees and ground plants, and then it needs the mod to play. Without the mod, the ground is whole blocks and there are no trees.

The export is the permutation on screen, with your tree species and the pipeline stages as they are set. If the land rises above Y 320, the world comes with a data pack that makes it taller. If Minecraft ever offers to open it in Safe Mode, cancel: Safe Mode leaves the data pack out and cuts off everything above Y 320 for good.

### Use in Minecraft

**Use in Minecraft**, in the world view, sends the world's settings, every continent ticked under **Continents in the world** and the tree species you made or changed in the Tree lab to the game, as `config\terraintool\world.json` in your `.minecraft` folder. From then on, new worlds of the Sprez's Realistic Terrain Generator type (**World Type** on the **World** tab when you make a world) are made of your continents instead of the built-in ones, with whatever seed you give them. The Customize screen starts from your settings.

Worlds you've already made keep their own continents. To go back to the built-in continents for new worlds, delete that `world.json`.

## The About box

**About**, at the top of the panel, has the tuner's version, its licence, where its source code is, and the published papers the generator's methods come from. Click **Close** at the bottom, or anywhere outside the box, to close it.

![The About box](images/tuner/about.png)
