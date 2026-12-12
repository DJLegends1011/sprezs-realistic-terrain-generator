"""Checks that the files the generators make are as committed: each generator is run, and every
file it changed compared with the committed copy, a picture by its pixels, the rest as text. A
file that matches is put back as committed; one that differs is left as the generator wrote it,
so `git diff` shows it, and the check fails.

    python -I mod/tools/check_generated.py

Run from anywhere in a checkout with nothing uncommitted where the generators write (WRITTEN), after
`./gradlew build` in mod/ (the animals' coats need `:common:bodyShapes`) and `npm ci` in tuner/ (the
tuner's notices read its packages), with Node and Python's Pillow. The automated checks run it on
Windows, where the committed files are made: Python's maths come from the system, and may round a
pixel differently elsewhere.

Not checked: the continents' pictures (showcase/make_pictures.py), made from screenshots that aren't
in the repository, and the structure library (structures/library.py), which contributors don't
commit: the maintainer makes it again."""
import io
import os
import subprocess
import sys

from PIL import Image

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
MOD = os.path.join(ROOT, 'mod')
GRADLE = os.path.join(MOD, 'gradlew.bat' if os.name == 'nt' else 'gradlew')
PY = [sys.executable, '-I']
# The structures' thumbnails are drawn with 26.3's textures on every branch, from the jar a 26.3 build
# downloads (structures/render.py). The older versions' branches never download it, so there they
# aren't drawn again: they're the same files as main's, and main's checks draw them.
THUMBNAIL_JAR = os.path.join(os.environ.get('GRADLE_USER_HOME') or os.path.expanduser('~/.gradle'), 'caches', 'fabric-loom', '26.3',
                             'minecraft-client.jar')
# Each generator: what it is, the folder it runs in, its command.
GENERATORS = [
    ('blocks\' resources', MOD, ['node', 'tools/gen-resources.mjs']),
    # (The older versions' branches rewrite those for their own formats.)
    *([('older formats', MOD, PY + ['tools/older_content.py'])] if os.path.exists(os.path.join(MOD, 'tools', 'older_content.py')) else []),
    ('plant and tree textures', MOD, ['node', 'tools/gen-textures.mjs']),
    ('body shapes', MOD, [GRADLE, '--console=plain', '-q', ':common:bodyShapes']),
    ('animals\' coats', MOD, PY + ['tools/fauna_textures.py']),
    *([('structure thumbnails', os.path.join(ROOT, 'structures'), PY + ['thumbs.py'])] if os.path.exists(THUMBNAIL_JAR) else []),
    ('sapling trees', ROOT, ['cargo', 'run', '-q', '--release', '-p', 'mc-export', '--example', 'tree_library']),
    ('third-party notices', ROOT, PY + ['mod/tools/notices.py']),
]
# Where they write: only changes here are looked at.
WRITTEN = ['mod/common/src/main/resources', 'mod/tools/written', 'THIRD-PARTY-NOTICES.txt', 'tuner/THIRD-PARTY-NOTICES.txt']


def git(*args, text=True):
    return subprocess.run(['git', *args], cwd=ROOT, capture_output=True, check=True, text=text, encoding='utf-8' if text else None).stdout


def committed(path):
    """The committed copy's bytes, or None if there is none."""
    r = subprocess.run(['git', 'show', f'HEAD:{path}'], cwd=ROOT, capture_output=True)
    return r.stdout if r.returncode == 0 else None


def same(path, old, new):
    """Whether a file's new bytes hold what its committed ones do."""
    if path.endswith('.png'):
        a, b = Image.open(io.BytesIO(old)).convert('RGBA'), Image.open(io.BytesIO(new)).convert('RGBA')
        return a.size == b.size and a.tobytes() == b.tobytes()
    return old.replace(b'\r\n', b'\n') == new.replace(b'\r\n', b'\n')


def main():
    if not os.path.exists(THUMBNAIL_JAR):
        print(f'== structure thumbnails: not drawn, no {THUMBNAIL_JAR} (a 26.3 build downloads it)', flush=True)
    for what, where, command in GENERATORS:
        print(f'== {what}: {" ".join(os.path.basename(c) if i == 0 else c for i, c in enumerate(command))}', flush=True)
        r = subprocess.run(command, cwd=where)
        if r.returncode != 0:
            sys.exit(f'{what}: the generator failed')
    differ = []
    for line in git('status', '--porcelain', '--untracked-files=all', '-z', '--', *WRITTEN).split('\0'):
        if not line:
            continue
        state, path = line[:2], line[3:]
        old = committed(path)
        if old is None:
            differ.append(f'new, not committed: {path}')
            continue
        file = os.path.join(ROOT, path)
        if not os.path.exists(file):
            differ.append(f'taken out by a generator: {path}')
            continue
        if same(path, old, open(file, 'rb').read()):
            git('checkout', '--', path)
        else:
            differ.append(f'differs: {path}')
    if differ:
        print('\nThese files aren\'t as their generators make them. Run the generator and commit what it writes'
              ' (or, for art made by people, put it in art/: docs/ART.md):')
        for d in differ:
            print('  ' + d)
        sys.exit(1)
    print('\nEvery generated file is as committed.')


if __name__ == '__main__':
    main()
