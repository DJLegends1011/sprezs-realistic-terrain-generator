# Adding content

How to add a continent, a plant, a tree, an animal or a structure, and everything each one touches. Open a **Feature** issue first and say what you'd like to add.

Most content is data: an entry in a JSON file, read by the generator and the mod. [ARCHITECTURE.md](ARCHITECTURE.md#the-parts) says which file holds what. The textures are made by the generators in `mod/tools` for now. If you'd rather draw them yourself, [ART.md](ART.md) says how.

Three things apply to every kind:

* **New worlds change, old ones don't.** A world keeps its own definition, so new content only reaches new worlds. The fingerprint test will say the new worlds moved. Record them again as [CONTRIBUTING.md](../CONTRIBUTING.md#a-world-must-generate-the-same-forever) says, and say so in your pull request. If a fingerprint of the worlds players have moved, your change reaches old worlds too: stop and ask in the issue.
* **New ids stay forever.** A new block, item or animal gets an id that saves will hold. Choose it carefully: it can never be renamed or removed. When it's released it goes in `mod/ids.txt`.
* **Older Minecraft versions** get the content later, from their own branches ([PORTS.md](PORTS.md)). You don't need to do that part.

## A continent

A continent is a biome blueprint: `biomes/<id>.json`, with its landform, climate, rock, water, trees, plants and animals. [biomes/README.md](../biomes/README.md) explains them and lists the ones there are.

1. Start from the blueprint nearest to what you want, and copy it.
2. Name the new file in `crates/terrain-core/src/presets.rs`, beside the others.
3. Tune it in the tuner (`tuner/`), which shows the land as you change it.
4. Add it to the table in `biomes/README.md`.
5. Record the new worlds' fingerprints again.

Pictures for the Customize screen are optional. They come from screenshots (`showcase/`).

In a world of mixed biomes the new continent's biome is also mixed into others, and others into it, in regions laid out by its `placement` (coast or inland, frequency, size). A biome whose landform is shaped from the whole coast (`keys`, `lagoon`) is kept whole: it is never mixed.

## A plant

A ground plant is an entry in `plants/plants.json`: its block and the habitat it needs (light, moisture, temperatures, soils). It also needs a block.

1. Add the entry to `plants/plants.json`. Give it a `vanilla` stand-in, the vanilla block used in worlds of vanilla blocks.
2. Register its block in `ModBlocks.java`, as the plants beside it are.
3. Add it to `PLANTS` in `mod/tools/gen-resources.mjs`, and run `node tools/gen-resources.mjs` in `mod/`. That writes its models, name and loot.
4. Give it a texture: draw it into `art/` ([ART.md](ART.md)), or add it to `mod/tools/gen-textures.mjs` and run that.
5. Name it in a biome's `plants` so it grows somewhere.

## A tree species

A species is an entry in `trees/species.json`: its form, bark, foliage and shape in real units. [ARCHITECTURE.md](ARCHITECTURE.md) explains the fields.

1. Add the entry, and name the species in a biome's `trees`.
2. Add it to `SPECIES` in `ModBlocks.java`, which gives it a sapling.
3. Run `node tools/gen-resources.mjs` in `mod/` for the sapling's models, and `node tools/gen-textures.mjs`, which draws a sapling for every species. Or draw your own into `art/`.
4. Grow its sapling trees: `cargo run -p mc-export --release --example tree_library`.

Changing a species that exists changes that tree in every world, old ones too. Add a new species instead.

## An animal

The animals are in `fauna/fauna.json`. Some are vanilla mobs standing in for a real animal, and some are SRTG's own. [FAUNA.md](FAUNA.md) explains the catalogue and lists them.

1. Add the entry. SRTG's own animals have `"built": true` and a body: one of vanilla's (a bear, a goat...), a body plan of SRTG's own (`fauna/bodies.json`: a bird, a seal, a lizard...), or the deer's.
2. Name it in the `fauna` of the biomes it lives in, with a weight.
3. Run `node tools/gen-resources.mjs` in `mod/` for its spawn egg, name and sounds.
4. Give it a coat and a spawn egg: draw them into `art/` from a template ([ART.md](ART.md#animals)), or paint them with `mod/tools/fauna_textures.py`.
5. Run `node fauna/fauna_doc.mjs` to bring FAUNA.md up to date.

A new body plan is an entry in `fauna/bodies.json`, with boxes, pivots and how each part moves. Its `_doc` entry says how they're laid out.

## A structure

Structures are built by Python in `structures/` and compiled into the generator's library. [STRUCTURES.md](STRUCTURES.md) explains how they're made and placed. To rebuild one by hand in the game, see [BUILDING.md](BUILDING.md).

A new kind of structure takes room on continents that worlds have already begun, so it has to come with a new generation. Talk about it in the issue before you build it.

A kind named for a continent type stands only in that type's parts of a continent of mixed biomes ([STRUCTURES.md](STRUCTURES.md#how-theyre-made)).

Don't commit `library.bin`. Say in your pull request that it needs making again.
