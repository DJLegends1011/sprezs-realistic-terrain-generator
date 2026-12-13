# Branches and releases

How this repository is branched, versioned and released. If you're sending a pull request, all you need from here is: branch from `main`, and open it against `main`. The rest is for maintainers.

## Branches

| Branch | What it holds |
|---|---|
| `main` | Development for the newest Minecraft version we support (26.3 now). It always builds and passes its tests. |
| `mc/<minecraft version>` | One for each older Minecraft version we still release for: `mc/26.2`, `mc/1.21.1`, `mc/1.20.1`. |
| `feature/<name>`, `fix/<name>` | Work in progress, deleted once it's merged. |
| `port/<target>` | Bringing the code to another Minecraft version or loader. Merged when the port builds and plays. |

**Minecraft versions are branches.** A new Minecraft version renames and changes code all over, so each version we release for has a branch of its own.

* To add an older version, create `mc/<version>` from `main`, port it on `port/<version>`, and merge that into `mc/<version>`.
* To move `main` to a newer version, first create `mc/<current version>` from `main` if we'll keep releasing for it. Then port on `port/<new version>` and merge that into `main`.
* A version we drop keeps its branch. It just gets no more releases.

**Mod loaders are not branches.** They are subprojects on every branch (`common`, `fabric`, `neoforge`, or `forge` on 1.20.1), so one commit builds every loader's jar.

## Where a change goes

* **Features** go on `main`. They reach an older version only if we decide to carry them back.
* **Fixes** go on `main` first, then onto each `mc/*` branch that has the bug with `git cherry-pick -x <commit>` (`-x` records where it came from). A bug only an older version has is fixed on its own branch.
* **Never merge** between `main` and an `mc/*` branch, either way. It would bring the other Minecraft version's code with it.
* **The generator** (`crates/`) gives the same world for the same seed and definition on every branch. Its fixes go to all of them.

[PORTS.md](PORTS.md) says what to expect when carrying a change to an older version.

## Versions

This repository holds two mods, SRTG and Far View. Each has its own jars, its own pages on the mod sites and its own version: SRTG's is `version=` in `mod/gradle.properties`, Far View's is `version` in `farview/build.gradle`.

* `MAJOR.MINOR.PATCH`: new features raise the minor number, fixes alone the patch.
* Jars are named `<mod>-<version>+<minecraft version>-<loader>.jar`, like `srtg-1.0.0+26.3-fabric.jar`.
* SRTG's mod id stays `terraintool` on every branch and loader, because saves depend on it.

## Releasing

SRTG and Far View are released together, from the same commit.

1. Be on the branch you're releasing from, with nothing uncommitted and up to date with GitHub.
2. Set the new version (of each mod you're releasing), commit it and push the branch.
3. Run the **Release** workflow on the branch (on GitHub: Actions, Release, Run workflow). It builds the generator's library for Windows, Linux and Apple Silicon, each on its own system with that computer's paths left out, then every jar with all three in it. The jars are built and tested on all three systems, each loading its own library out of the jar, and checked with `release_check.py`. Download the jars from the run's page (kept for 30 days, with `SHA256SUMS.txt`), check them against your private list of names with `python -I mod/tools/release_check.py <the jars>` (the list is `~/.config/srtg/private-names.txt`, never in the repository; the top of release_check.py says what goes in it), and play them.

   To build them on your own computer instead: build the library for Windows (`python -I mod/tools/build_release_native.py`) and for Linux (`mod/tools/build-linux-native.sh`), and on a Mac for Apple Silicon (`python3 -I mod/tools/build_release_native.py`, then copy `target/release-native/aarch64-apple-darwin/release/libterrain_native.dylib` to the same path here). All leave the computer's paths out. Then run `./gradlew build -Prelease -Prequire_natives -Pwith_macos_native` in `mod/`, which takes only those libraries and stops if one names this computer (leave out `-Pwith_macos_native` to release without Apple Silicon), and `python -I mod/tools/release_check.py`, which fails if a jar names this computer or anything in your private list.
4. Tag the commit they were built from (the run's page names it): `git tag -a srtg/1.0.0+26.3 -m "SRTG 1.0.0 for Minecraft 26.3"`. Tags are `<mod>/<version>+<minecraft version>`, the mod being `srtg` or `farview`. Each mod gets its own tag, which covers every loader's jar.
5. Push the tags.
6. Publish the jars.

If `main` has something that can't ship yet and a release needs a fix, branch `fix/<name>` from the release's tag, release from there, then merge it into `main`.

## Rules that keep it safe

* Never force-push `main`, an `mc/*` branch or a tag. Never rewrite commits that have been pushed. Never delete or move a tag.
* Don't commit build output, jars other than Gradle's wrapper, saves or screenshots, or anything taken from other people's maps or mods.
* Compiled files, like `crates/mc-export/src/structures/library.bin`, are only ever rebuilt by a maintainer from their sources.
