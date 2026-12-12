# Contributing

Thanks for wanting to help. This page covers reporting a bug, asking for a feature, and sending code. Everyone here is expected to follow the [code of conduct](CODE_OF_CONDUCT.md).

## Reporting a bug

Open an issue and pick **Defect**. Please include:

* Your Minecraft version, your loader (Fabric, NeoForge or Forge), and your SRTG and Far View versions.
* What happened, and what you expected to happen.
* For anything about the land itself: the seed, the coordinates, and what you chose on the Customize screen.
* `logs/latest.log`, or the crash report if the game crashed. (Have a look through it first. It has your computer's user name in it, and you may not want that public.)

Screenshots help a lot.

If you've found a security problem, like a way to crash a server or someone else's game, please don't open an issue. Use **Report a vulnerability** on the repository's Security tab so it can be fixed before everyone knows about it.

## Asking for a feature

Open an issue and pick **Feature**. Say what you'd like to be able to do in the game, and why. A picture of the real place is great if it's about terrain.

## Drawing art

SRTG's plants and animals are drawn by code for now. I'd love them drawn by people instead. [docs/ART.md](docs/ART.md) says how. Art has to be made by a person.

## Building

SRTG's structures are built by code for now too, and I'd love them built by people. [docs/BUILDING.md](docs/BUILDING.md) says how to rebuild one in the game and get it into the mod. Builds have to be made by a person.

## How work is tracked

Every issue goes on the [project board](https://github.com/users/sprezmods/projects/1):

| Column | What it means |
|---|---|
| Backlog | Written down, not agreed yet |
| Todo | Agreed, and up for grabs |
| In progress | Someone is working on it |
| In review | There's a pull request |
| Done | Merged |

When I agree to a feature, it becomes a **Story** and moves to Todo.

Want one that's in Todo? Comment on it and it's yours. If two weeks go by with no pull request and no word from you, it goes back to Todo for someone else.

For anything bigger than a small fix, open an issue before you write the code. I'd hate for you to spend a weekend on something that doesn't fit.

## Human and AI contributions

Both are encouraged. Write your code by hand, with AI, or any mix of the two. You don't have to say which.

No slop PRs or slop bombs, though. Here's the litmus test:

> If I were to talk to you without your computer in front of you and ask probing questions about how your changes work and what they do, you should be able to fully explain it without needing to first consult an agent.

If you can do that, your changes are welcome.

### Your pull request message

It needs to be well written. You're encouraged to generate it with AI, but you must review it and make sure it is concise, clear and informative to a human reviewer. A good one says:

* What changes for the player, or for the next person in the code.
* Why.
* How you know it works.

### How it gets reviewed

A human will read the message and the code. An agent will thoroughly review the code.

Expect questions. A pull request gets closed, with the reason, if:

* you can't answer questions about how it works, or your answers don't match the code
* it does more than one thing, or changes code it didn't need to
* it changes the worlds players have, or ids and names that saves depend on, without an issue where that was agreed
* it has something in it that isn't yours to give (see below)
* the checks fail and two weeks go by without a fix

You're welcome to send it again once that's sorted.

## Sending a pull request

1. Fork the repository and make a branch from `main`.
2. Build it and run it. The [README](README.md#building) says how.
3. Make your change. One thing per pull request, please. (Formatting or tidying up code you didn't need to touch makes it hard to review.)
4. Add a test if the change can be tested without the game running.
5. Run the checks:

   ```bash
   cargo fmt --all
   cargo test -p terrain-core -p mc-export -p mc-native
   cargo build -p mc-native --release
   cd mod
   ./gradlew build -Prequire_natives
   ```

   On Linux, build the library with `cargo build -p mc-native --release --target x86_64-unknown-linux-gnu`: that's where the build looks for it.

   If you changed something a generator in `mod/tools` reads (a block, a plant, an animal), run that generator and commit what it writes. The automated checks run every generator again and fail if a file doesn't come out as committed (`python -I mod/tools/check_generated.py` does the same).

6. Play it. If players will see the change, put a screenshot in the pull request.
7. Open the pull request against `main`.

Fixes for older Minecraft versions go to `main` first too, if `main` has the bug. I carry them over from there. [docs/PORTS.md](docs/PORTS.md) has more on those.

## Rules the code lives by

[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) explains how everything works. These three rules are the ones that matter most.

### A world must generate the same forever

Minecraft only generates a chunk when a player gets near it. So a world made today will still be generating new chunks a year from now, and they have to line up with the old ones block for block. If they don't, the player gets a cliff straight through their continent.

That means the same seed and settings must always give the same blocks, on every computer, in any order.

A test checks this (`crates/mc-native/tests/golden.rs`). It builds whole worlds and compares fingerprints of them, of two kinds:

* Worlds players already have, made from definitions kept the way saves keep them (`frozen.txt`). These must never change. If one does, your change alters existing worlds. If you didn't mean that, fix your change. If you did, talk to me in the issue first, because it needs a new generation that only new worlds get.
* New worlds made from the built-in continents (`new-worlds.txt`). These change when you add content or retune a built-in continent on purpose. Then record them again with `SRTG_RECORD_NEW_WORLDS=1 cargo test --release -p mc-native --test golden`, and say so in your pull request.

Please never record new fingerprints just to get the test to pass.

### Names that saves depend on don't change

The mod's id is `terraintool`, from before it was called SRTG. It looks wrong and it has to stay. So do the ids of its blocks and animals, and the names its settings are saved under. Changing one breaks every world that has it.

### Everything has to be yours to give

Only add artwork, sounds, builds and code that you made or that are licensed for it (say where they're from). Nothing from Minecraft itself, and nothing from other people's mods or maps.

Please don't add compiled files either (jars, libraries, or `library.bin`, which holds the structures). If your change needs one made again, say so in the pull request and I'll make it.

## Code style

* **Rust:** `cargo fmt` decides. Every public item gets a doc comment.
* **Java:** tabs, and the style of the file you're in. Every class gets a comment saying what it is, and so does every method that isn't private.
* **Comments** say what the code does and why. History belongs in the commit message.

## Licence

By sending a pull request you agree to license your work under `LGPL-3.0-only`, like the rest of the code, and you confirm that you have the right to. Art and builds can have a licence of their own if that was agreed in their issue ([docs/ART.md](docs/ART.md), [docs/BUILDING.md](docs/BUILDING.md)).
