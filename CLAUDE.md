# Working in this repository with an agent

This file is for AI agents helping someone contribute to SRTG, and for the people they help. [CONTRIBUTING.md](CONTRIBUTING.md) is the policy, [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) is how the code works, and the [README](README.md) says how to build it. Read the part of ARCHITECTURE.md about the area you're changing before you change it.

## The person has to understand the change

This project welcomes code written with AI, on one condition: the person sending it can explain it, away from their computer and without asking an agent. Help them get there.

* Before you start, say what you plan to change and why, in plain words, and let them steer.
* When you finish, walk them through it: what was wrong or missing, what you changed, why that way, what else it could affect, and what you tested. Say what you are unsure of.
* Keep the change as small as the job allows. Every line you add is one they have to be able to explain.
* Don't open a pull request, or push, unless they ask you to. Before they do, offer to ask them the questions a reviewer would.
* Draft the pull request message if they want it: what changes, why, how it was tested. Keep it short. No list of every file, no praise for the change, and nothing you haven't checked. Remind them to read it and make it theirs.

## Rules that can't be broken

1. **Worlds generate the same forever.** The same seed and definition must give the same blocks, on every platform and in any order. `cargo test --release -p mc-native --test golden` checks it. If a fingerprint in `tests/golden/frozen.txt` moved, the change alters worlds players already have: stop and tell the person. It needs agreeing in an issue, and a new `generation` so that worlds already made keep what they had. Nothing records those fingerprints again. If only `tests/golden/new-worlds.txt` moved, and the person added content or retuned a built-in continent on purpose, record them again with `SRTG_RECORD_NEW_WORLDS=1 cargo test --release -p mc-native --test golden`. If they changed code, fix the change.
2. **In generation code,** never depend on the order of a `HashMap` or `HashSet`, on threads finishing in some order, on the clock, or on an unseeded random number. Reordering or regrouping floating-point arithmetic changes results too.
3. **Names that saves depend on stay as they are:** the mod id `terraintool`, block, item and entity ids, the field names in `ContinentsSettings.CODEC` and in a world's `terraintool/world.json`. `mod/ids.txt` lists every id a release has had; never take a line out. `tools/port_test.py` fails if the game lacks one.
4. **What comes from the network or from disk is untrusted.** Check sizes, counts and indices before using them, as Far View's `TileCodec` does.
5. **Nothing from Minecraft or from other people's mods or maps** goes in the repository: no textures, models, sounds, schematics or decompiled code.
6. **No compiled files by hand.** `crates/mc-export/src/structures/library.bin` and the files in `mod/common/src/main/resources/tree_library` are made by tools, and so are the textures, models and other files listed in `mod/tools/written/`. Change their sources, and tell the person which tool has to be run. Art made by people goes in `art/` ([docs/ART.md](docs/ART.md)), and builds made by people in `builds/` ([docs/BUILDING.md](docs/BUILDING.md)). Neither ever comes from an agent.

## Commands

From the repository root:

```bash
cargo fmt --all                                  # layout; the checks fail without it
cargo check -p terrain-core -p mc-export -p mc-native --all-targets
cargo test --release -p mc-native --test golden  # worlds unchanged? about a minute and a half
cargo test -p terrain-core -p mc-export -p mc-native    # everything in Rust: about five minutes
cargo build -p mc-native --release               # the library the mod loads
python mod/tools/comments_only.py                # proves a change to .rs and .java files touched comments only
python -I mod/tools/check_generated.py           # generated files as committed? runs every generator
```

From `mod/`, with `JAVA_HOME` set to a JDK 25 (Gradle itself has to run on it):

```bash
./gradlew build -Prequire_natives                # all four jars, and the Java tests
./gradlew :common:test :farview:test -Prequire_natives
./gradlew :fabric:runClient                      # the dev client (:neoforge:runClient for NeoForge)
python -I tools/port_test.py views far --task :fabric:runClient --run run   # the game checked by script
```

## Things that will catch you out

* **The Java side runs whichever generator library was built last.** After changing any Rust, run `cargo build -p mc-native --release` before the Java tests or the dev client, or you'll be testing the old one. On Linux add `--target x86_64-unknown-linux-gnu`.
* **A mixin that no longer applies fails silently** in the client's configuration and in Far View's (`"defaultRequire": 0`), and Far View's mixins into Iris and Sodium (`sprezfarview.compat.mixins.json`) are left out if they can't be applied at all. Building proves nothing about them: check the game.
* **Both loaders are built from `common`.** Something that works on Fabric may not on NeoForge, so build both. Loader APIs are reached only through `Platform` and `FarPlatform`.
* **`src/dev` is in no jar.** It holds development tools that run in the dev clients. Nothing in `src/main` may refer to it, except by name as `startDevTools` does.
* **`continents_built_ahead_are_kept` times the machine** and can fail when it is busy. Run it again by itself before believing it.
* **Far View has two Iris paths.** Iris 1.12 rewrote its far-terrain support, so Far View's code for it is in `farview/src/iris12`, compiled against Iris 1.12, beside the one for earlier versions. A change to drawing through shader packs usually needs making in both.
* **Far View is heavily threaded.** The comments say which thread calls what (the render thread, the far view's workers, the server's). Keep to it.
* **`Ctx::sample` in `crates/terrain-core/src/area.rs` runs for every column of every chunk.** Don't allocate in it.

## Style

* Rust is laid out by `cargo fmt` (120 columns). Every public item has a doc comment: the libraries warn without one.
* Java is indented with tabs. Every class has a header comment, and so does every member that isn't private or plain.
* A comment says what something does, what it needs, its units, and why it is that way. Match the voice of the comments around it. No history ("changed from", "used to"), no dates, nothing about the task you were given.
* Tests say in their names and comments what must hold for a player, so a failure explains itself.
* Leave code you didn't need to touch as it was. If you find a bug on the way, tell the person about it instead of fixing it in the same change.

## Git

* Branch from `main`; one change to a branch. Older Minecraft versions are on `mc/*` branches, which are never merged with `main` ([docs/BRANCHING.md](docs/BRANCHING.md)).
* Say in the commit message what changed and why, for someone reading it in a year.
* Never force-push a shared branch, rewrite commits that have been pushed, or move or delete a tag.
