"""Builds the generator's release library on Windows or for Apple Silicon on macOS, with
this computer's paths (the user's folder, where Cargo keeps the libraries it
downloads, and the repository's) replaced in what the library keeps of them: its panic messages
name the source files they come from. A released jar shouldn't carry anyone's user name.

    python -I mod/tools/build_release_native.py

Built in a folder of its own (target/release-native), so it doesn't make every other build start
over: release builds (./gradlew build -Prelease) take it from there, and nothing else writes
there. Also copied to target/release, for the tests and the dev clients. For Linux,
build-linux-native.sh does the same. tools/release_check.py checks the jars afterwards."""
import os
import shutil
import subprocess
import sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))


def main():
    command = ['build']
    library = os.path.join('release', 'terrain_native.dll')
    linker = []
    if sys.platform == 'darwin':
        triple = 'aarch64-apple-darwin'
        command = ['rustc', '--target', triple]
        library = os.path.join(triple, 'release', 'libterrain_native.dylib')
        linker = ['--', '-C', 'link-arg=-Wl,-install_name,@rpath/libterrain_native.dylib']
    elif os.name != 'nt':
        sys.exit('This builds the Windows and Apple Silicon libraries. On Linux: mod/tools/build-linux-native.sh')
    home = os.path.expanduser('~')
    # (Passed as CARGO_ENCODED_RUSTFLAGS, one flag a field, so a path with spaces stays whole.)
    flags = [f'--remap-path-prefix={home}=~', f'--remap-path-prefix={ROOT}=srtg']
    if cargo_home := os.environ.get('CARGO_HOME'):
        flags.append(f'--remap-path-prefix={os.path.abspath(cargo_home)}=cargo')
    env = dict(os.environ, CARGO_ENCODED_RUSTFLAGS='\x1f'.join(flags))
    env.pop('RUSTFLAGS', None)
    target = os.path.join(ROOT, 'target', 'release-native')
    subprocess.run(['cargo', *command, '-p', 'mc-native', '--release', '--target-dir', target, *linker], cwd=ROOT, env=env, check=True)
    out = os.path.join(ROOT, 'target', library)
    os.makedirs(os.path.dirname(out), exist_ok=True)
    shutil.copy2(os.path.join(target, library), out)
    print(f'{os.path.relpath(out, ROOT)}: built without this computer\'s paths')


if __name__ == '__main__':
    main()
