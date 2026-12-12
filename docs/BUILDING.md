# Building

Every structure in SRTG is built by code right now: the houses of the Mediterranean village, the lighthouses, the mine, the camps. The plan is to rebuild them by hand, the way the plants and animals are being drawn by people ([ART.md](ART.md)). This page says how to rebuild one in the game and get it into the mod.

A build here has to be made by a person, in the game. Don't copy someone else's build, or a schematic you downloaded. Real places are a good start: most of the structures stand for one.

Before you start, open a **Feature** issue and say which build you want to redo. That way two people don't build the same thing, and we can agree on the licence for your build up front.

## The builders' world

The builders' world has every structure on a plot of its own, ready to rebuild. [Download it](https://github.com/sprezmods/sprezs-realistic-terrain-generator/releases/download/builders%2F1%2B26.3/SRTG-Builders-World-26.3.zip), unzip it into your `saves` folder, and open it in Minecraft 26.3. You start on the first road in creative, facing the first row. Each plot has a sign on the road in front of it with the structure's name.

Nothing grows, melts or spawns in this world, so what you save is what you built.

To make it yourself instead, from the repository:

```bash
cargo run -p mc-native --release --example flat_world -- <your saves folder> Builds
python -I structures/preview.py "<your saves folder>/Builds" --builders
```

Open that world in the dev client (`./gradlew :fabric:runClient` in `mod/`) or in your own Minecraft 26.3 with SRTG, and run `/function showroom:start` once. It builds the plots a row at a time, which takes a minute or two. Running it again builds every plot again, over what you've built.

## Rebuilding a structure

The plot is the structure's box, and your build has to stay inside it. Nothing outside the box is saved, and the box can't change size.

* The road side of the plot is the front, where the door is. Keep the door on that side.
* The road is level with the ground floor. Anything lower goes into the ground wherever the structure ends up.
* A block is a block, and air clears the land away. Cells that are structure void keep the land as it is. That's how a build's edges meet the ground. Structure void is invisible: tick "Show invisible blocks" in a structure block to see it.
* Grass, dirt, sand and snow standing in a column from the bottom of the box become the land's own ground, with its own plants. A lawn or a terrace's fill is just grass and dirt.
* Stilts and piles are carried down to the ground by the generator, wherever it is. Build them to the bottom of the box. To carry down a column the old build didn't have, put a structure block in Data mode under it with the text `pile`.
* The structure blocks in Data mode mark places. `door` is the cell in front of the door, where a road or a path meets it: move it if you move the door. Others are posts somebody could stand at, like `npc role=monk`. Keep them, and move them if your build needs them somewhere else.
* Chests and barrels keep their loot table, as long as nobody opens them: opening one rolls its loot, and the build would keep those items instead. To give a new chest a loot table, use `/data merge block <x> <y> <z> {LootTable:"minecraft:chests/village/village_plains_house"}`. Signs, lecterns with books, decorated pots and banners come along as they are, and so do animals and boats inside the box.
* Use Minecraft 26.3's blocks. The older versions of SRTG swap in blocks of their own where a block is missing.

## Saving it

Above the plot's north-west corner is a structure block in Save mode, already named for the plot (`builds:med_house_3`). Open it and press **Save**. The game writes `generated/builds/structure/med_house_3.nbt` inside your world's folder. Copy it into `builds/` at the root of the repository.

A few plots are wider than one structure block can save (48 blocks). They have a structure block for each part, named `builds:research_station/0_0`, `builds:research_station/0_1` and so on. Save each one, and copy the whole folder: `builds/research_station/0_0.nbt` and the rest.

Then say in `builds/builds.json` which world generation it comes in:

```json
{
  "med_house_3": {"since": 2}
}
```

## Why a generation

A world that players already have has to keep making the same structures in the chunks nobody has been to yet. If it didn't, a village there could come out half old and half new. So a new build goes only into worlds made from the next generation on, and older worlds keep the build made by code.

`since` is that next generation: one more than `NEWEST_GENERATION` in `crates/mc-export/src/lib.rs`. Your build comes into the game with the release that moves to it.

To see your build in a real world before then, set its `since` to the current generation in your own copy, build the library and make a new world. Put it back before you commit. The tests catch it if you forget, because it changes worlds players have.

## Checking it

```bash
python -I structures/builds.py builds/med_house_3.nbt med_house_3   # what it becomes, and what the checks notice
python -I structures/library.py                                     # the library, with it in
cargo test --release -p mc-native --test golden
```

The checks point out things like rooms nobody can walk to, or dark corners. They're there to help you. Whether a build goes in is decided by how it looks.

The golden test asks you to record your build's fingerprint (`SRTG_RECORD_NEW_WORLDS=1`, as it says). Don't commit `library.bin`: say in your pull request that it needs making again.

## A new building

A building that replaces nothing, like another house for a village, starts from a plot that's like it and keeps that plot's box. Build it on that plot, save it, and rename the file after your building. Then say which plot it's like:

```json
{
  "med_house_29": {"since": 2, "like": "med_house_3"}
}
```

Say in the issue which village it's for. Adding it to the village is a small change in `structures/pieces/`, which we'll make together.

## When you're done

Take screenshots in the game, in daylight and at dusk, from outside and inside. Then send a pull request as [CONTRIBUTING.md](../CONTRIBUTING.md) says, with the screenshots in it, and add a line for your work to [builds/CREDITS.md](../builds/CREDITS.md).
