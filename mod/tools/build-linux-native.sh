#!/usr/bin/env bash
# Builds the generator (crates/mc-native) for Linux on x86_64 and leaves it where the Gradle
# builds take it from: target/x86_64-unknown-linux-gnu/release/libterrain_native.so, and, once it
# is checked to name none of this computer's folders, target/release-native/linux-x86_64/, where
# release builds (-Prelease) take it from.
#
# It is linked against glibc 2.17 (cargo-zigbuild with zig), so it loads on any Linux from 2014
# on: desktops, server hosts and their Docker images alike. A library linked on a new distro
# would ask for that distro's glibc and fail to load on older ones.
#
# Built for release: the paths of this computer (the user's folder, where Cargo keeps the libraries
# it downloads, and the repository's) are replaced in what the library keeps of them (its panic
# messages name their source files), so a released jar doesn't carry anyone's user name.
#
# Needs Rust, zig (ziglang.org, on the PATH or in ~/.local/bin) and cargo-zigbuild
# (cargo install --locked cargo-zigbuild). On Windows, run it in WSL from the repository:
#   wsl -d Ubuntu -- bash mod/tools/build-linux-native.sh
set -euo pipefail
cd "$(dirname "$0")/../.."
export PATH="$HOME/.local/bin:$HOME/.cargo/bin:$PATH"

# On a Windows drive (WSL's /mnt/c) cargo is slow, so build in Linux's own file system.
case "$PWD" in
	/mnt/*) export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$HOME/.cache/srtg-linux-target}" ;;
esac
# (One flag a field, so a path with spaces stays whole.)
export CARGO_ENCODED_RUSTFLAGS="--remap-path-prefix=$HOME=~"$'\x1f'"--remap-path-prefix=$PWD=srtg"
unset RUSTFLAGS
cargo zigbuild -p mc-native --release --target x86_64-unknown-linux-gnu.2.17

out=target/x86_64-unknown-linux-gnu/release
built="${CARGO_TARGET_DIR:-target}/x86_64-unknown-linux-gnu/release/libterrain_native.so"
mkdir -p "$out"
if [ ! "$built" -ef "$out/libterrain_native.so" ]; then
	cp "$built" "$out/libterrain_native.so"
fi

# Nothing newer than glibc 2.17 may be asked for.
newest=$(objdump -T "$out/libterrain_native.so" | grep -o 'GLIBC_[0-9.]*' | sort -uV | tail -1)
echo "$out/libterrain_native.so: $(stat -c %s "$out/libterrain_native.so") bytes, newest glibc symbol $newest"
if [ "$(printf '%s\n' GLIBC_2.17 "$newest" | sort -V | tail -1)" != GLIBC_2.17 ]; then
	echo "error: the library asks for $newest, newer than glibc 2.17" >&2
	exit 1
fi

# Nor may it name this computer's folders.
if grep -qaF -e "$HOME" -e "$PWD" "$out/libterrain_native.so"; then
	echo "error: the library still names this computer's folders" >&2
	exit 1
fi
mkdir -p target/release-native/linux-x86_64
cp "$out/libterrain_native.so" target/release-native/linux-x86_64/libterrain_native.so
