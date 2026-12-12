"""Makes the builders' world download (docs/BUILDING.md): the preview world with --builders, its
plots already built, as a zip a player unzips into their saves folder.

The plots are built in the Fabric dev client (SRTG without Far View), which DevShots lets save
the world and close itself. The world is then copied out without the dev client's player, the
mods' data packs or what Fabric keeps about them, so it opens in Minecraft without mods, and
without the showroom's functions, so running them again can't build the plots over a player's
work. Whoever opens it first arrives on the first road, facing the first row, in creative, with
commands on (structure blocks need them).

Before zipping, every file is checked (inside region files too) for this computer's user folder,
user name and name and the private list of names (as tools/release_check.py looks for them), for
the dev client player's id, and for the mods' ids. It stops if one is found, saying which file.

    python -I structures/builders_world.py [--test]

From the repository root, with JAVA_HOME at a JDK 25, the dev client free, and the release
library built (cargo build -p mc-native --release). Writes target/SRTG-Builders-World-<mc>.zip.
With --test it then opens the zip in the dev client as a player would, says where the player
arrived, and takes a screenshot (mod/run/screenshots/view_builders_world.png). About three
minutes, and one more for --test.
"""
import gzip
import os
import re
import shutil
import struct
import subprocess
import sys
import time
import zipfile
import zlib

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..'))
MOD = os.path.join(ROOT, 'mod')
SAVES = os.path.join(MOD, 'run', 'saves')
MAKING = 'builders-world-making'  # the world's folder in the dev client while it is built
NAME = 'SRTG Builders'  # its folder in the zip, and its name in the game's world list
FIXED_TIME = (1980, 1, 1, 0, 0, 0)  # every zip entry's date (see make_zip)
LOG = os.path.join(MOD, 'run', 'builders-world.log')

sys.path.insert(0, os.path.join(MOD, 'tools'))
import levelnbt as L  # noqa: E402
import release_check  # noqa: E402


def minecraft_version():
    text = open(os.path.join(MOD, 'gradle.properties'), encoding='utf-8').read()
    return re.search(r'^minecraft_version=(\S+)', text, re.M).group(1)


def write(fdir, name, lines):
    with open(os.path.join(fdir, name + '.mcfunction'), 'w', newline='\n') as f:
        f.write('\n'.join(lines) + '\n')


def pack(world, name, load):
    """A data pack in world whose function `go` runs when the world loads; returns its function folder."""
    root = os.path.join(world, 'datapacks', name)
    fdir = os.path.join(root, 'data', name, 'function')
    os.makedirs(fdir)
    os.makedirs(os.path.join(root, 'data', 'minecraft', 'tags', 'function'))
    with open(os.path.join(root, 'pack.mcmeta'), 'w') as f:
        f.write(f'{{"pack":{{"description":"{name}","min_format":121,"max_format":121}}}}')
    with open(os.path.join(root, 'data', 'minecraft', 'tags', 'function', 'load.json'), 'w') as f:
        f.write(f'{{"values":["{name}:go"]}}')
    write(fdir, 'go', load)
    return fdir


def prepare(world):
    """The flat world and its showroom, and a pack that builds the plots, sets the spawn, saves and quits."""
    shutil.rmtree(world, ignore_errors=True)
    subprocess.run(['cargo', 'run', '-q', '-p', 'mc-native', '--release', '--example', 'flat_world', '--', SAVES, MAKING],
                   cwd=ROOT, check=True)
    out = subprocess.run([sys.executable, '-I', os.path.join(ROOT, 'structures', 'preview.py'), world, '--builders'],
                         capture_output=True, text=True)
    if out.returncode:
        sys.exit(out.stdout[-2000:] + out.stderr[-2000:])
    built = int(re.search(r'built over (\d+) s', out.stdout).group(1))
    start = open(os.path.join(world, 'datapacks', 'showroom', 'data', 'showroom', 'function', 'start.mcfunction')).read()
    spawn = re.search(r'^setworldspawn (\S+ \S+ \S+)$', start, re.M).group(1)
    # The showroom saves when it's done; the spawn is set after that, facing north (the plots),
    # and exactly there (respawn_radius 0), then saved again. An unknown game rule would stop the
    # whole function from loading.
    done = 100 + built * 20 + 200
    fdir = pack(world, 'builders_world', [
        'schedule function builders_world:start 100t',
        f'schedule function builders_world:finish {done}t',
        f'schedule function builders_world:quit {done + 300}t'])
    write(fdir, 'start', ['function showroom:start'])
    write(fdir, 'finish', [f'setworldspawn {spawn} 180 10', 'gamerule respawn_radius 0', 'say SAVE'])
    write(fdir, 'quit', ['say SAVE', 'say QUIT'])
    print(f'{MAKING}: built in about {built} s once the game has opened it')


def game(world_folder, wanted):
    """Runs the Fabric dev client into the world until it closes itself; returns the log's lines
    matching wanted, and stops if the game reported a problem."""
    if not os.environ.get('JAVA_HOME'):
        sys.exit('Set JAVA_HOME to a JDK 25 (Gradle has to run on it)')
    env = dict(os.environ, JAVA_TOOL_OPTIONS='-Xms2G -Xmx6G -Dterraintool.devshots=true')
    gradlew = os.path.join(MOD, 'gradlew.bat' if os.name == 'nt' else 'gradlew')
    cmd = [gradlew, '--console=plain', ':fabric:runClient', '-Pno_farview', f'--args=--quickPlaySingleplayer "{world_folder}"']
    t0 = time.time()
    with open(LOG, 'w', encoding='utf-8', errors='replace') as out:
        p = subprocess.Popen(cmd, cwd=MOD, stdout=out, stderr=subprocess.STDOUT, env=env)
        while p.poll() is None:
            time.sleep(5)
            if time.time() - t0 > 1800:
                sys.exit(f'The game has been open 30 minutes without closing itself: see {LOG}')
    text = open(LOG, encoding='utf-8', errors='replace').read()
    problem = re.search(r'.*(Failed to load function|Unknown or incomplete command|Incorrect argument|Crash report saved|BUILD FAILED).*', text)
    if problem:
        sys.exit(f'{problem.group(0).strip()}\n(see {LOG})')
    return [line for line in text.splitlines() if re.search(wanted, line)]


def read_level(path):
    r = L._Reader(gzip.decompress(open(path, 'rb').read()))
    t, name = r.num('b'), r.text()
    return t, name, L._read(r, t)


def write_level(path, t, name, root):
    with open(path, 'wb') as f:
        f.write(gzip.compress(struct.pack('>b', t) + L._text(name) + L._write(t, root)))


def clean(world, dest):
    """Copies the built world to dest without what the dev client added; returns the dev player's id."""
    shutil.rmtree(dest, ignore_errors=True)
    shutil.copytree(world, dest)
    # The showroom's and this tool's packs, the dev player (players/), and Fabric's record of the mods.
    for gone in ('datapacks', 'players', 'session.lock', 'level.dat_old', 'generated', os.path.join('data', 'fabric')):
        p = os.path.join(dest, gone)
        if os.path.isdir(p):
            shutil.rmtree(p)
        elif os.path.exists(p):
            os.remove(p)
    path = os.path.join(dest, 'level.dat')
    t, name, root = read_level(path)
    data = L._child(root, 'Data')[2]
    player = next((e[2] for e in data if e[0] == 'singleplayer_uuid'), None)
    if player is None:
        sys.exit('level.dat has no singleplayer_uuid: has Minecraft changed where it keeps the player?')
    # Without them, whoever opens the world first is a new player at its spawn.
    data[:] = [e for e in data if e[0] not in ('Player', 'singleplayer_uuid', 'allowCommands', 'LevelName')]
    data += [['allowCommands', L.BYTE, 1], ['LevelName', L.STRING, NAME]]
    packs = L._child(L._child(data, 'DataPacks')[2], 'Enabled')
    packs[2][1] = [p for p in packs[2][1] if p == 'vanilla']
    write_level(path, t, name, root)
    return struct.pack('>4i', *player)


def region_chunks(path):
    """The NBT of every chunk in a region file, decompressed."""
    raw = open(path, 'rb').read()
    for i in range(1024):
        at = int.from_bytes(raw[i * 4:i * 4 + 3], 'big') * 4096
        if not at:
            continue
        n = int.from_bytes(raw[at:at + 4], 'big')
        kind, body = raw[at + 4], raw[at + 5:at + 4 + n]
        yield zlib.decompress(body) if kind == 2 else gzip.decompress(body) if kind == 1 else body


def check(dest, player):
    """Stops if a file in the world holds anything it mustn't (see the top). Names the file, never what was found."""
    personal = release_check.needles()
    ids = player.hex()
    other = {player, f'{ids[:8]}-{ids[8:12]}'.encode(), b'terraintool', b'sprezfarview', b'sodium', b'iris'}
    bad = []
    for dp, _, files in os.walk(dest):
        for f in files:
            path = os.path.join(dp, f)
            raw = open(path, 'rb').read()
            if f.endswith('.mca'):
                blobs = list(region_chunks(path))
            elif raw[:2] == b'\x1f\x8b':
                blobs = [gzip.decompress(raw)]
            else:
                blobs = [raw]
            if any(n in b.lower() for b in blobs for n in personal) or any(n in b for b in blobs for n in other):
                bad.append(os.path.relpath(path, dest))
    if bad:
        sys.exit('Not zipped: these files name this computer, a private name, the dev player or a mod:\n  '
                 + '\n  '.join(bad))


def make_zip(dest, out):
    os.makedirs(os.path.dirname(out), exist_ok=True)
    if os.path.exists(out):
        os.remove(out)
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for dp, _, files in sorted(os.walk(dest)):
            for f in sorted(files):
                path = os.path.join(dp, f)
                # Every entry dated 1980-01-01, as Gradle dates a jar's: a file's own time is
                # this computer's local clock, which next to the release's time in UTC would
                # say what time zone it was made in.
                info = zipfile.ZipInfo(os.path.join(NAME, os.path.relpath(path, dest)).replace('\\', '/'), FIXED_TIME)
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = 0o644 << 16
                with open(path, 'rb') as fh:
                    z.writestr(info, fh.read(), compresslevel=9)


def test(out):
    """Opens the zip in the dev client as a new player and says where they arrived and how."""
    world = os.path.join(SAVES, NAME)
    if os.path.exists(world):
        sys.exit(f'{world} is already there: move it away first, the test unzips over it')
    with zipfile.ZipFile(out) as z:
        z.extractall(SAVES)
    try:
        fdir = pack(world, 'builders_world_test', ['schedule function builders_world_test:look 200t'])
        write(fdir, 'look', [
            'execute if entity @a[gamemode=creative] run say TEST creative',
            'tellraw @a [{"text":"TEST at "},{"nbt":"Pos","entity":"@p"},{"text":" facing "},{"nbt":"Rotation","entity":"@p"}]',
            'say VIEW builders_world', 'schedule function builders_world_test:quit 200t'])
        write(fdir, 'quit', ['say QUIT'])
        for line in game(NAME, r'\[CHAT\].*TEST|DEVSHOT view'):
            print(' ', line.split('] ', 2)[-1])
    finally:
        shutil.rmtree(world, ignore_errors=True)


def main():
    mc = minecraft_version()
    out = os.path.join(ROOT, 'target', f'SRTG-Builders-World-{mc}.zip')
    world = os.path.join(SAVES, MAKING)
    dest = os.path.join(ROOT, 'target', 'builders-world', NAME)
    prepare(world)
    saves = game(MAKING, r'DEVSAVE (true|false)')
    if not saves or not all(s.endswith('DEVSAVE true') for s in saves):
        sys.exit(f'The game didn\'t save the world: see {LOG}')
    player = clean(world, dest)
    shutil.rmtree(world, ignore_errors=True)
    check(dest, player)
    make_zip(dest, out)
    shutil.rmtree(os.path.dirname(dest))
    print(f'{os.path.relpath(out, ROOT)}: {os.path.getsize(out) / 1e6:.1f} MB')
    if '--test' in sys.argv[1:]:
        test(out)


if __name__ == '__main__':
    main()
