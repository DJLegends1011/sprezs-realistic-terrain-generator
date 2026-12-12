# Art

Every plant and animal texture in SRTG is drawn by code right now (the generators in `mod/tools`). The plan is to replace all of them with art drawn by people. This page says how to add yours.

Art here has to be made by a person. Don't trace or copy Minecraft's textures, or anyone else's.

Before you start, open a **Feature** issue and say which textures you want to draw. That way two people don't draw the same thing, and we can agree on the licence for your art up front.

## Where it goes

Put your files in `art/` at the root of the repository, at the same path they have in the jar. A texture for heather goes here:

```
art/assets/terraintool/textures/block/heather.png
```

The build puts everything in `art/` into the jars. When `art/` has a file, the generators leave it alone and don't make their own.

After adding a file, run the generator that made the old one, so it takes its copy out:

```bash
cd mod
node tools/gen-textures.mjs              # plants and trees
python -I tools/fauna_textures.py        # animals and spawn eggs
```

If you forget, the build stops with "is a duplicate". That's on purpose: it never has to guess which one you meant.

Don't edit the textures in `mod/common/src/main/resources`. The generators write over them. The lists in `mod/tools/written/` say which files each generator makes.

Add a line for your work to [art/CREDITS.md](../art/CREDITS.md).

## Plants and trees

The names are in `mod/tools/written/gen-textures.txt`. Every one of them can be replaced.

* Ground plants are 16×16.
* Tall plants are 16×32 in one piece, or two 16×16 halves named `_top` and `_bottom`.
* Some plants come in a few versions, numbered `_0`, `_1`, `_2`. The game picks one for each plant, so a patch doesn't look copied and pasted. Draw them as the same plant, a little different each time.
* Tree foliage is 32×32, drawn on planes two blocks across.
* Pixels are either fully see-through or fully solid. Half-transparent pixels don't blend: they show as solid, or not at all.
* Foliage textures have a `.png.mcmeta` next to them that keeps their edges from going grey in the distance. If you replace a foliage texture, copy its `.mcmeta` into `art/` too, or write your own.

Colours:

* Meadow grass and tall meadow grass are tinted by the biome's grass colour, like vanilla grass. Draw them in greys.
* Tree foliage is drawn in its own colours. The game makes each tree a little cooler, warmer or darker, so neighbouring trees don't look identical. Draw it in the colour you want it to have.
* Everything else shows exactly as you draw it.

To see your work, start the dev client (`./gradlew :fabric:runClient` in `mod/`). Press F3+T in game to reload textures after a change.

## Animals

Each animal has:

* its coat, `textures/entity/fauna/<id>.png`
* its young's coat, `textures/entity/fauna/<id>_baby.png`, where the young have a body of their own
* its spawn egg, `textures/item/<id>_spawn_egg.png`, 16×16

The ids are in `fauna/fauna.json`.

A coat has to fit the body it's wrapped around. Make a template for each animal first:

```bash
cd mod
./gradlew :common:bodyShapes
python -I tools/fauna_textures.py --templates <a folder outside the repository>
```

For each animal you get two pictures:

* `<id>.png` is the coat's real size. Each face of each box is filled in its part's colour, lighter on top and darker underneath. Paint over it.
* `<id>_guide.png` is the same, eight times bigger, with every face outlined and named ("head front", "body top").

Keep each face's colours inside its rectangle. Anything outside the rectangles is never seen.

Some things to know:

* Several animals share a body. All the bears use the same layout, for example. A template is per animal anyway, so you don't need to know which.
* Where two faces overlap in a template, they share the same pixels. Whatever you paint there shows on both.
* Some bodies have parts only some species show, like a hump or tusks. The template has all of them.
* The templates for animals on Minecraft's own bodies come from the game's models. Keep them on your computer and don't commit them.
* On the 1.21.1 and 1.20.1 versions, cows, pigs and chickens have older bodies with a different layout. Each version's branch has its own `art/`. Make the templates on that branch.

## When you're done

Play with it in the dev client and take screenshots, in daylight and at dusk. Then send a pull request as [CONTRIBUTING.md](../CONTRIBUTING.md) says, with the screenshots in it.
