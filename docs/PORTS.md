# Older Minecraft versions

SRTG is developed on `main` for the newest Minecraft version. Older ones have a branch each, which fixes are carried to ([BRANCHING.md](BRANCHING.md)).

| Minecraft | Loaders | Java | Branch |
|---|---|---|---|
| 26.3 | Fabric, NeoForge | 25 | `main` |
| 26.2 | Fabric, NeoForge | 25 | `mc/26.2` |
| 1.21.1 | Fabric, NeoForge | 21 | `mc/1.21.1` |
| 1.20.1 | Fabric, Forge | 17 | `mc/1.20.1` |

Gradle itself runs on JDK 25 on every branch. It fetches the older Java a branch compiles for.

* [How every branch is laid out](#how-every-branch-is-laid-out)
* [What every branch shares](#what-every-branch-shares)
* [What differs: 26.2](#262), [1.21.1](#1211), [1.20.1](#1201)
* [Far View on the older versions](#far-view-on-the-older-versions)
* [Carrying a change over](#carrying-a-change-over)
* [Testing a branch](#testing-a-branch)

## How every branch is laid out

* `mod/common` is SRTG itself, against vanilla Minecraft. It never touches a loader's API. What it needs from one goes through `dev.terraintool.platform`: `Platform` (folders, which mods are loaded, attributes and spawn rules, messages), `Events` and `ClientEvents` (plain lists of listeners that each loader fires), and `ClientRegistrar` (renderers, model layers, tints).
* `mod/fabric`, `mod/neoforge` and (on 1.20.1) `mod/forge` each compile common's sources into their own jar with their entry points and hooks.
* `farview/` is laid out the same way. It asks its loader for things through `FarPlatform`, and hears from it through `FarEvents`.

SRTG and Far View are separate jars on every loader, and neither needs the other. `-Pno_farview` runs SRTG's dev client without Far View.

Two things differ between the loaders themselves:

* **The smooth ground's models.** `client/GroundQuads` decides how each quad changes. Fabric reshapes quads as they are drawn (`FabricGroundModel`). NeoForge and Forge bake them again, reshaped.
* **When events come.** On NeoForge and Forge, an entity joining a level is announced while its chunk is still loading, and the mod's listener reads the ground around it, so those loaders pass it on at the end of the tick (the server would wait forever otherwise). Their "server started" event comes too late for a new world's definition to be kept in its save, so they pass on `ServerAboutToStartEvent`.

## What every branch shares

**The generator** (`crates/`) is the same code everywhere, and one built library serves every branch. On 26.x Java calls it through the foreign function API (`world/Native.java`). Java 17 has no such API and Java 21's is a preview players can't turn on, so 1.21.1 and 1.20.1 call it through JNI: `crates/mc-native/src/jni.rs` exports the same functions for `world/NativeJni.java`.

**Blocks a version doesn't have.** The generator writes 26.3's blocks. On an older branch, `world/Substitutes.java` swaps each one that version lacks for its nearest, as `terraintool/substitutes.json` says. Worlds with Terrain set to Vanilla Only use that file's `vanilla_blocks` first, so that none of the mod's own blocks stand in for a missing one.

| Branch | Swapped |
|---|---|
| 26.2 | Poplar wood and leaves |
| 1.21.1 | Also pale oak, pale moss, leaf litter, bushes, dry grass, wildflowers, cactus flowers, shelves, resin bricks, cinnabar |
| 1.20.1 | Also tuff bricks, copper bulbs, copper grates |

`cargo test -p mc-export --test block_names` checks every block state the generator can write, after the branch's swaps, against that version's own block list (`structures/blocks_<version>.json`). After a change to the generator it tells you which new block needs a stand-in. A block list comes from Minecraft's own data generator:

```bash
java -DbundlerMainClass=net.minecraft.data.Main -jar <server jar> --reports
```

**The animals' coats.** `mod/tools/fauna_textures.py` is the same on every branch, but paints for that version's own bodies, so run it on each branch after changing a coat (`./gradlew :common:bodyShapes` first). Before Minecraft 1.21.5 young animals wear their parents' coat, so 1.21.1 and 1.20.1 have no `_baby` textures for animals on vanilla's bodies.

**Older data formats.** `mod/tools/older_content.py` (the same on every older branch) rewrites the mod's models, loot tables and recipes for that version, as that branch's `terraintool/substitutes.json` says. The same file can tint items, drop attributes the version doesn't know, and hold the version's own copy of a file the generator writes in the newest form (`own_files`: 1.21.1's and 1.20.1's dimension type). Run it there after `node tools/gen-resources.mjs`. After both, the generated files must equal the committed ones (`mod/tools/check_generated.py` runs both).

## 26.2

26.2 is close to 26.3, which mostly renamed things.

* The chunk generator's methods, block codecs and structure placement have older signatures. 26.2's `RandomState` doesn't give out its seed (`mixin/RandomStateMixin` keeps it), and the game doesn't ask the generator where players start (`mixin/MinecraftServerMixin`).
* 26.3 renamed the GPU layer (`com.mojang.renderpearl`). 26.2's is `com.mojang.blaze3d`, with older draw calls and plain OpenGL shaders. `farview/port_26_2.py` makes 26.2's Far View sources from `main`'s.

## 1.21.1

* **Models.** 26.x turns model elements by any angle, where 1.21.1 takes one axis at 22.5 or 45 degrees, so two client mixins read and bake the mod's plants (`client/FreeRotations`). 1.21.1 also wants each block's render layer said (`client/RenderLayers`).
* **Rewritten for this version:** the animals' models and renderers, the Customize screens, block and item colours, and parts of registration and the chunk generator.
* **Animals' bodies.** 1.21.1 hasn't 26.x's shaggy cattle and pigs, wide-horned cows or fowl with a tail. There they are its own cow, pig and chicken, with horns, a hump or a tail of ours fixed on (`WildlifeRenderers`).
* **Vanilla plants** accept the mod's ground through mixins. (26.3 does it with tags.)
* **Left out:** Iris's block ids for shader packs, and most of the development tools.

## 1.20.1

Built from 1.21.1's port, with Forge in place of NeoForge.

* **Java 17:** no `Math.clamp`, record patterns or pattern-matching `switch`.
* **Older still:** no data components (item data is NBT), no block codecs, plural data folders (`loot_tables`, `recipes`), older loot predicates, and no payload records. Messages go over channels of their own.
* **Forge's jar** is reobfuscated and carries its mixins' refmap, and MixinExtras, which Forge 1.20.1 doesn't have. It needs a `pack.mcmeta`, or Forge loads none of its assets.
* **Far View's tests** run in `farview/forge`, as `farview` itself compiles only the API there. `./gradlew :farview:test` still runs them.
* **Forge's registries** open only during their own events, but the mod registers items and entities along with its blocks, so those registries are opened while `TerrainTool.init` runs and closed again after.

## Far View on the older versions

* **Vanilla worlds** are drawn on every version. 26.3's `VanillaSource` reads its material system and samples the noise a volume at a time. The older branches have a `VanillaSource` of their own. It asks the generator's density a point at a time (the parts that don't change with height once a column), takes the game's preliminary surface from a `NoiseChunk`, and runs the world's surface rules through `SurfaceRulesContextAccessor`, with a stand-in chunk whose heights slope like the far ground for their steep slopes. It fills 16 km in 60 to 80 seconds, where 26.3 takes about 37. The surface rules' classes are protected only to javac, so `farview/accesstransformer.cfg` and the Fabric project's class tweaker or access widener open them for compiling.
* **1.21.1 and 1.20.1 have their own renderer.** There's no GPU layer there, so `FarRenderer` draws through `FarGl`: plain OpenGL in the game's 3.2 core context, with 26.3's shaders. The game's 24-bit depth can't tell distances apart kilometres out, so the far view draws with a depth of its own and then writes it into the game's.
* **Big messages.** Minecraft takes at most 1 MiB in a message from a server, and a tile of dense forest can be more. Fabric on 26.x and NeoForge split them. Elsewhere `FarParts` does, and what it puts back together is untrusted like anything else a server sends.
* **Shader packs** work through Iris on every version, and Oculus on Forge. NeoForge's Iris 1.11.7 (26.3) and 1.11.4 (26.2) crashed in its own shadow pass in the dev client, with Far View off too, so packs are untested there; Iris 1.12 on NeoForge 26.3 draws them.
* **Iris 1.12** exists only for 26.3, so Far View's code for it (`farview/src/iris12`, `IrisFar.version()`) is `main`'s alone and isn't carried. On the older branches `IrisFar` checks that Iris has the hooks the far view needs, and otherwise doesn't draw it through packs.
* **Settings** are on Sodium's Video Settings page where it has one to add to. On 1.20.1 they're on the F7 screen.

## Carrying a change over

Use `git cherry-pick -x`. Never merge. Start with 26.2, then 1.21.1, then take 1.21.1's commits (with any fixes you made there) to 1.20.1.

| What changed | 26.2 | 1.21.1 and 1.20.1 |
|---|---|---|
| The generator (`crates/`) | Applies as it is | Applies as it is |
| The mod's server side | Applies as it is | Often needs names changed (`mod/tools/port_1_21_1_renames.py` and `port_1_20_1_renames.py` do the mechanical ones) |
| The mod's client side | Applies as it is | Models, renderers and screens were rewritten: make the change again by hand |
| A loader's own code | Applies as it is | By hand |
| Blockstates, models, textures | Applies, then run `older_content.py` | The same |
| Far View | Applies, or run `farview/port_26_2.py` again for a big change | Everything but the renderer applies (1.20.1 also has `farview/port_1_20_1.py`). Shader changes apply as they are. |

Leave out version numbers and anything that only 26.3 has. After any change to the generator, rebuild the library and run the `block_names` test on each branch.

## Testing a branch

`mod/tools/port_test.py` runs the mod in the dev client and checks it. Run it from `mod/`, one run per game folder at a time:

```bash
python -I tools/port_test.py views tour walk --task :neoforge:runClient --run neoforge/run
```

| Stage | What it does |
|---|---|
| `customize` | Makes a world through the Customize screen, takes a picture of each page, and prints what the world ended up with |
| `views` | Makes a world at the default settings (seed 1907) and takes pictures around its spawn |
| `vanilla` | The same with Terrain set to Vanilla Only, and counts the blocks that aren't vanilla's. It should find none. |
| `tour` | Counts the animals around that spawn |
| `walk` | Runs over sloping ground in survival and counts the server's "moved wrongly" warnings. It must be 0: the client and the server have to walk the smooth ground alike. |
| `far` | Hovers over the spawn until the far view has filled, then times frames |

`tour`, `walk` and `far` use the world that `views` makes, so run it first. Compare a port's pictures and numbers with `main`'s. NeoForge lights blocks its own way, so its pictures come out a little brighter.
