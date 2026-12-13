# Sprez's Realistic Terrain Generator

SRTG adds a new world type to Minecraft made of continents in an open ocean. Each continent is based on a real place and has its own trees, plants, animals, caves and structures. Sail between them, or pick one continent for true island survival.

## Contributing

Bug reports, ideas and pull requests are all welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) before you start. The short version:

* To report a bug, open a **Defect** issue with your versions, what happened and your log. A security problem goes privately through the Security tab instead.
* To suggest something, open a **Feature** issue. Once I agree to it, it becomes a **Story** on the [project board](https://github.com/users/sprezmods/projects/1), and anyone can claim it.
* Code written by hand, with AI or both is welcome, as long as you can explain every part of it without asking an agent. One change per pull request, and an issue first for anything bigger than a small fix.
* A world must generate the same forever, and the ids that saves depend on never change. The tests check both.
* Art has to be made by a person ([docs/ART.md](docs/ART.md)).
* Builds have to be made by a person, in the game ([docs/BUILDING.md](docs/BUILDING.md)).

Everyone here follows the [code of conduct](CODE_OF_CONDUCT.md).

## Docs

| Doc | What it's for |
|---|---|
| [CONTRIBUTING.md](CONTRIBUTING.md) | Reporting a bug, suggesting a feature, sending a pull request |
| [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) | How we treat each other here |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | How the generator, the mod, Far View and the tuner work |
| [docs/CONTENT.md](docs/CONTENT.md) | Adding a continent, plant, tree, animal or structure |
| [docs/ART.md](docs/ART.md) | Drawing textures for the plants and animals |
| [docs/BUILDING.md](docs/BUILDING.md) | Rebuilding the structures in the game |
| [docs/TUNER.md](docs/TUNER.md) | Using Sprez's Terrain Tuner to shape continents and export worlds |
| [docs/BRANCHING.md](docs/BRANCHING.md) | Branches, versions and releases |
| [docs/PORTS.md](docs/PORTS.md) | The older Minecraft versions |
| [docs/STRUCTURES.md](docs/STRUCTURES.md) | The structures, and how they're built and placed |
| [docs/FAUNA.md](docs/FAUNA.md) | Every animal, and the continents it lives on |
| [biomes/README.md](biomes/README.md) | The biome blueprints the continents are made from |
| [CLAUDE.md](CLAUDE.md) | The project's rules, for an AI agent helping you |

![A snow peak above a lake in the Himalayas](https://www.sprezmods.net/assets/img/himalayas.jpg)

I always wanted to play Minecraft on worlds like our own. A world that gives you that sense of grandeur when you're standing atop a mountain. A world with open oceans for exploration. A world with beautiful sites to build beautiful things. I built my idealized version of that.

This repository holds everything it is made from:

* **SRTG**, the mod (Fabric and NeoForge), and the terrain generator it runs, which is written in Rust.
* **Sprez's Far View**, a second mod that draws the land far past your render distance, in SRTG's worlds and vanilla ones. Each works without the other.
* **Sprez's Terrain Tuner**, a desktop app for shaping continents and biomes and seeing them before they are in the game.

## Playing

Downloads, the list of continents, plants, animals and structures, and how to set up a world are at [sprezmods.net/srtg](https://www.sprezmods.net/srtg).

The `main` branch is for the newest Minecraft version, 26.3. Older versions (26.2, 1.21.1 and 1.20.1) each have a branch, `mc/<version>`, and [docs/PORTS.md](docs/PORTS.md) says which loaders and Java each one has. The rest of this page is written for `main`. The generator can be built for Windows and Linux on 64-bit Intel and AMD processors and for macOS on Apple Silicon.

## Building

You need:

* [Rust](https://rustup.rs). rustup installs the version the repository names in `rust-toolchain.toml` by itself.
* JDK 25. Gradle itself has to run on it too, so point `JAVA_HOME` at it.

Build the generator's library first, then the mods:

```bash
cargo build -p mc-native --release
cd mod
./gradlew build
```

On Linux, build the library with `cargo build -p mc-native --release --target x86_64-unknown-linux-gnu` (Gradle looks for it under that target's folder).

On Apple Silicon, build it with `cargo build -p mc-native --release --target aarch64-apple-darwin`. Use an ARM64 JDK 25 to run the game.

The jars come out in:

| Jar | Where |
|---|---|
| SRTG for Fabric | `mod/fabric/build/libs/` |
| SRTG for NeoForge | `mod/neoforge/build/libs/` |
| Far View for Fabric | `farview/fabric/build/libs/` |
| Far View for NeoForge | `farview/neoforge/build/libs/` |

A jar holds the generator for each platform whose library was built when Gradle ran (the build says which it didn't find). Released jars hold Windows', Linux's and Apple Silicon's, built by the Release workflow on GitHub ([docs/BRANCHING.md](docs/BRANCHING.md#releasing)). It builds Linux's with `mod/tools/build-linux-native.sh`, so it runs on older systems too.

To play what you built without installing it, run a dev client from `mod/`:

```bash
./gradlew :fabric:runClient
./gradlew :neoforge:runClient
```

The tuner needs Node 18 or later as well and, on Windows, WebView2 (Windows 10 and 11 have it). To run it from the source:

```bash
cd tuner
npm ci
npm run tauri dev
```

The zip players download is built by `tuner/scripts/build_release.py` ([docs/BRANCHING.md](docs/BRANCHING.md)).

## Tests

```bash
cargo test -p terrain-core -p mc-export -p mc-native
cd mod
./gradlew test -Prequire_natives
```

The Rust tests take about five minutes. They make whole worlds and compare every block, by name, with fingerprints kept in `crates/mc-native/tests/golden/` (`frozen.txt` for worlds players have, `new-worlds.txt` for new ones), because a world must generate the same forever (see [CONTRIBUTING.md](CONTRIBUTING.md)). The Java tests need the generator's library built first.

`mod/tools/port_test.py` runs the mod in the dev client and checks it there (it makes a world through the Customize screen, takes screenshots, fills the far view and times frames):

```bash
cd mod
python -I tools/port_test.py views far --task :fabric:runClient --run run
```

## The tuner

Sprez's Terrain Tuner is a desktop app for shaping continents and seeing them in 3D as you change them. It can export part of a continent as a world to play, and send a whole world of your continents to SRTG.

It runs on Windows 10 and 11 (64-bit). [Download the zip](https://github.com/sprezmods/sprezs-realistic-terrain-generator/releases/download/tuner%2F1.0.0/Sprez-Terrain-Tuner-1.0.0-windows.zip), unzip it anywhere, and run `Sprez's Terrain Tuner.exe` from the folder. There is nothing to install. The app isn't signed, so Windows may say it doesn't recognise it: choose **More info**, then **Run anyway**. If it doesn't open at all, install Microsoft's WebView2 Runtime, which a few older copies of Windows 10 lack.

* It draws Minecraft's blocks with the textures of your own copy of the game, installed with the official launcher. Without one it draws flat colours and can't export.
* **Export to Minecraft**, in the panel, writes a new world into your `saves` folder. With SRTG in your `mods` folder, the world gets its smooth ground, trees and plants, and then needs the mod to play.
* **Use in Minecraft**, in the **World** view, writes the world's settings, your saved continents and your own tree species to `.minecraft/config/terraintool/world.json`. New SRTG worlds use them instead of the built-in continents.
* Your continents, tree species and photos are kept in `%APPDATA%\dev.terraintool.tuner`. To remove the app, delete its folder, and that one too if you don't want them any more.
* **About**, at the top of the panel, has the version, the licence and the papers the generator's methods come from.

[docs/TUNER.md](docs/TUNER.md) is a guide to using it, with pictures.

## What is where

| Path | What |
|---|---|
| `crates/terrain-core` | The terrain itself: continents, rivers and lakes, biomes, trees and plants. Shared by the mod and the tuner. |
| `crates/mc-export` | Turns terrain into Minecraft blocks: soil and rock, caves, ores, structures. Also writes an area out as a playable save. |
| `crates/mc-native` | The generator as a library the mod loads. |
| `mod/` | SRTG: `common` is the mod, `fabric` and `neoforge` its two loaders. |
| `farview/` | Sprez's Far View, laid out the same way. |
| `tuner/` | The tuner (`src` is the web side, `src-tauri` the Rust side). |
| `biomes/`, `trees/`, `plants/`, `fauna/`, `structures/` | The data the continents are made from. |
| `art/` | Art made by people, which the jars take over the generated textures ([ART.md](docs/ART.md)). |
| `builds/` | Structures built by people in the game, which new worlds get in place of those built by code ([BUILDING.md](docs/BUILDING.md)). |
| `docs/` | The guides in the [table at the top](#docs). |

Source folders named `src/dev` hold development tools (screenshots, measurements, scripted walks). They run in the dev clients and are in no jar.

## Licence

The code in this repository is licensed under the GNU Lesser General Public License, version 3 only (`LGPL-3.0-only`). Its text is in [COPYING.LESSER](COPYING.LESSER). It adds permissions to the GNU General Public License, version 3, whose text is in [COPYING](COPYING).

Copyright (C) Sprez and SRTG's contributors.

Part of Far View's code for Iris (`IrisFarPipeline`, and for Iris 1.12 `IrisFarPipeline12` and `IrisFarProgram12`) is adapted from Iris's own code for Distant Horizons. Iris is by the Iris contributors and is under the LGPL version 3 too. Far View's jars carry [farview/THIRD-PARTY-NOTICES.txt](farview/THIRD-PARTY-NOTICES.txt), which says so.

The terrain generator built into SRTG's jars uses the Rust libraries listed in [THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt), under their own licences. The jars carry that file and the licence texts.

The names Sprez, Sprez's Realistic Terrain Generator and Sprez's Far View, and the Sprez logo, are not covered by that licence. They are reserved.

SRTG and Far View aren't connected with Distant Horizons, Iris, Sodium or Voxy, or with the people who make them.

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
