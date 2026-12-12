"""Builds Sprez's Terrain Tuner for Windows as it is released: one program, in a zip with its licence
and notices, with nothing in it that names the computer it was built on.

    python -I tuner/scripts/build_release.py

Needs Rust, Node and the tuner's packages (`npm ci` in tuner/). Builds the page and the program as
`npm run tauri build` does, but with this computer's paths (the user's folder, where Cargo keeps the
libraries it downloads, and the repository's) replaced in what the program keeps of them: Rust
keeps the paths of its sources for its panic messages. Built in a folder of its own
(target/release-tuner), so that it doesn't make other builds start over.

Then looks through the page and the program for what release_check.py looks for (this computer's
folder, user name and name, and your private list of names) and stops if either holds any of it.
The program holds the page compressed, where no search would see it, which is why the page is
looked at before it goes in.

Writes target/Sprez-Terrain-Tuner-<version>-windows.zip: a folder holding the program, COPYING,
COPYING.LESSER and THIRD-PARTY-NOTICES.txt, every entry dated 1980-01-01 (a file's own time is this
computer's local clock, which next to the release's time in UTC would say what time zone it was
made in). The zip is looked through again as a whole. It goes on a GitHub release
(docs/BRANCHING.md), never into the repository."""
import json
import os
import subprocess
import sys
import zipfile

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
TUNER = os.path.join(ROOT, 'tuner')
TARGET = os.path.join(ROOT, 'target', 'release-tuner')
NAME = "Sprez's Terrain Tuner"
FIXED_TIME = (1980, 1, 1, 0, 0, 0)

sys.path.insert(0, os.path.join(ROOT, 'mod', 'tools'))
import release_check  # noqa: E402  (found through the line above)


def build():
    """Builds the page (tuner/dist) and the program with this computer's paths left out. Returns
    the program's path."""
    home = os.path.expanduser('~')
    # Passed as CARGO_ENCODED_RUSTFLAGS, one flag a field, so a path with spaces stays whole. The
    # last match wins, so the repository (inside the user's folder) is named by its own.
    flags = [f'--remap-path-prefix={home}=~', f'--remap-path-prefix={ROOT}=srtg']
    env = dict(os.environ, CARGO_ENCODED_RUSTFLAGS='\x1f'.join(flags), CARGO_TARGET_DIR=TARGET)
    env.pop('RUSTFLAGS', None)
    # `tauri build` builds the page first (beforeBuildCommand), then the program with the page in it.
    # --no-bundle: the zip below is the release, not an installer.
    subprocess.run(['npm.cmd', 'run', 'tauri', '--', 'build', '--no-bundle'], cwd=TUNER, env=env, check=True)
    exe = os.path.join(TARGET, 'release', 'tuner.exe')
    if not os.path.isfile(exe):
        sys.exit(f'the build left no {os.path.relpath(exe, ROOT)}')
    return exe


def look(paths, what):
    """Stops if any of paths (files or folders) holds any of what, saying which."""
    failed = False
    for path in paths:
        bad = release_check.check(path, what)
        print(f'{"FAIL" if bad else "ok  "} {release_check.shown(path)}')
        for b in bad:
            print(f'       names this computer or a private name: {b}')
        failed = failed or bool(bad)
    if failed:
        sys.exit('Don\'t publish this: something in it names this computer or a private name.')


def pack(exe, out):
    """The zip: NAME/ holding the program as NAME.exe, the licence's two texts and the notices."""
    files = [
        (f'{NAME}.exe', exe),
        ('COPYING', os.path.join(ROOT, 'COPYING')),
        ('COPYING.LESSER', os.path.join(ROOT, 'COPYING.LESSER')),
        ('THIRD-PARTY-NOTICES.txt', os.path.join(TUNER, 'THIRD-PARTY-NOTICES.txt')),
    ]
    os.makedirs(os.path.dirname(out), exist_ok=True)
    if os.path.exists(out):
        os.remove(out)
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for name, path in files:
            # Dated 1980-01-01, as Gradle dates a jar's entries, for the reason at the top.
            info = zipfile.ZipInfo(f'{NAME}/{name}', FIXED_TIME)
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = (0o755 if name.endswith('.exe') else 0o644) << 16
            with open(path, 'rb') as f:
                z.writestr(info, f.read(), compresslevel=9)


def main():
    if os.name != 'nt':
        sys.exit('This builds the tuner for Windows, on Windows.')
    if not os.path.isdir(os.path.join(TUNER, 'node_modules')):
        sys.exit('The tuner\'s packages aren\'t installed: run `npm ci` in tuner/ first.')
    with open(os.path.join(TUNER, 'src-tauri', 'tauri.conf.json'), encoding='utf-8') as f:
        version = json.load(f)['version']
    _, there = release_check.private_list()
    if not there:
        print('note: no private list of names (see the top of mod/tools/release_check.py): only this computer\'s folder, '
              'user name and name are looked for.')
    what = release_check.needles()

    exe = build()
    look([os.path.join(TUNER, 'dist'), exe], what)
    out = os.path.join(ROOT, 'target', f'Sprez-Terrain-Tuner-{version}-windows.zip')
    pack(exe, out)
    look([out], what)
    with zipfile.ZipFile(out) as z:
        dates = {i.date_time for i in z.infolist()}
        names = z.namelist()
    if dates != {FIXED_TIME}:
        sys.exit('the zip\'s entries aren\'t all dated 1980-01-01')
    print(f'{os.path.relpath(out, ROOT)}: {os.path.getsize(out) / 1e6:.1f} MB, {len(names)} files, built without this computer\'s paths')
    for n in names:
        print(f'    {n}')


if __name__ == '__main__':
    main()
