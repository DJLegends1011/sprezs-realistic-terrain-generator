"""The same checks of SRTG in a dev client on every branch (main and each mc/* port), so a port can
be compared with 26.3 at the same seed and spot. Run from mod/:
    python -I tools/port_test.py <stage>... [--task runClient] [--run run] [--timeout 900]
Stages, each a game of its own, in the order given:
    customize  Customize for a new world (DevCustomize, no views): its screens shot
               (screenshots/customize*.png), the world made ("Customize Test": one continent, the
               Arctic), what its generator and definition got and what is round the spawn.
    views      a new world at the default settings (seed 1907, made through Customize: "Views Test")
               and views round its spawn (Lake Country) shot (screenshots/view_*.png).
    tour       in "Views Test": the animals round the spawn counted (MOBS), a view of them shot.
    vanilla    a world at the default settings with Terrain: Vanilla Only (kept as "Vanilla Test"): the
               views of the views stage shot in it (screenshots/view_vanilla_*.png), and the blocks
               round the last that aren't vanilla's counted (none in a world of vanilla blocks).
    walk       in "Views Test": runs across the spawn's slopes in survival (DevWalk), then the
               server's "moved wrongly" warnings counted (0 means the client and server walk the
               smooth ground alike).
    far        in "Views Test": the far land drawn (Sprez's Far View, or Distant Horizons with --dh),
               hovering over the spawn facing east (Far View's FarDev): how long it took to fill,
               a shot of it once filled (screenshots/far_<label>.png), then a turn round of
               --frames seconds with its frames timed (mean, sd, p50, p99). 1920 by 1080, render
               distance --rd, no frame cap or vsync. The run's mods folder is the game's: Distant
               Horizons' jar is moved out of it (to mods-off/) unless --dh, and in with it; --shaders
               turns Iris's shader pack on (--pack, Bliss), else off; the game's clouds off. --chunks sets the far view's
               reach (and Distant Horizons'), else each its own setting.
The game's JDK comes from JAVA_HOME (each branch's own). --task is the Gradle task of the loader's
client (runClient here; :neoforge:runClient and the like on branches with several loaders), --run its
game directory. Each stage's log is kept as <run>/port-<stage>.log and summed up here.
Every stage that opens a world also checks the mod's ids in the game (DevIds) against mod/ids.txt,
every id a release has had: one gone fails the run, as worlds kept under it would lose it."""
import argparse, os, re, shutil, subprocess, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import levelnbt  # noqa: E402

SPAWN = (2416, -496)  # seed 1907's spawn, on Lake Country (tt_spawn)
VIEWS = [
    # name, x, y, z, yaw, pitch (yaw 0 faces south, 90 west, 180 north, -90 east)
    ('spawn_north', 2416, 112, -496, 180, 25),
    ('spawn_east', 2416, 112, -496, -90, 25),
    ('spawn_south', 2416, 112, -496, 0, 25),
    ('spawn_ground', 2416, 92, -496, 135, 15),
]
WALK = [
    '/gamemode survival',
    '/effect give @s minecraft:resistance 1000 4 true',
    '/effect give @s minecraft:saturation 1000 4 true',
    # Open, sloping ground near the spawn: no trees or water over 12 chunks round (2432, -248), up
    # to 13 blocks of rise in one (found from the generator: no trees to run into).
    '/spreadplayers 2432 -248 0 1 false @s',
    'east -90 60',
    'west 90 120',
    'east -90 60',
    'north 180 50',
    'south 0 100',
    'north 180 50',
    'northeast -135 50',
    'southwest 45 100',
    'northwest 135 60',
    'southeast -45 100',
]
TOUR = [
    f'/tp @s {SPAWN[0]} 100 {SPAWN[1]}',
    'cmd say MOBS 160',
    f'animals {SPAWN[0]} 110 {SPAWN[1]} 180 35',
    'cmd say MOBS 160',
]
FAR_AT = (2416, 170, -496)  # over seed 1907's spawn, 87 blocks above the ground (under the clouds, which are off)
FLAGS = ('devcustomize.flag', 'devwalk.flag', 'devtour.flag', 'devfauna.flag')


def options(run, more=None):
    """A fresh game directory's options: no pausing when the window loses focus, no first-run screens."""
    p = os.path.join(run, 'options.txt')
    lines = open(p, encoding='utf-8').read().splitlines() if os.path.exists(p) else []
    want = {'pauseOnLostFocus': 'false', 'onboardAccessibility': 'false', 'tutorialStep': 'none', 'joinedFirstServer': 'true',
            'renderDistance': '8', 'simulationDistance': '6', 'narrator': '0', 'skipMultiplayerWarning': 'true'}
    want.update(more or {})
    out, seen = [], set()
    for l in lines:
        k = l.split(':', 1)[0]
        if k in want:
            out.append(f'{k}:{want[k]}')
            seen.add(k)
        else:
            out.append(l)
    out += [f'{k}:{v}' for k, v in want.items() if k not in seen]
    open(p, 'w', encoding='utf-8', newline='\n').write('\n'.join(out) + '\n')


def game(a, stage, flag, text, world=None, more_options=None, env=None, label=None, gradle_args=()):
    run = a.run
    os.makedirs(run, exist_ok=True)
    for f in FLAGS:
        if os.path.exists(os.path.join(run, f)):
            os.remove(os.path.join(run, f))
    if flag:
        open(os.path.join(run, flag), 'w', encoding='utf-8', newline='\n').write(text)
    options(run, more_options)
    gradlew = os.path.join('.', 'gradlew.bat' if os.name == 'nt' else 'gradlew')
    cmd = [gradlew, '--console=plain', a.task, *gradle_args, *a.gradle.split()]
    if world:
        # Loom's runs take --args; ModDevGradle's (NeoForge, Forge) a property their run config reads.
        cmd.append(f'--args=--quickPlaySingleplayer "{world}"' if 'fabric' in a.task or a.task == 'runClient' else f'-Pquickplay={world}')
    log = os.path.join(run, f'port-{label or stage}.log')
    t0 = time.time()
    fatal = re.compile(r'Incompatible mods found|Crash report saved|Failed to start the minecraft server|Mixin apply failed|BUILD FAILED')
    with open(log, 'w', encoding='utf-8', errors='replace') as out:
        p = subprocess.Popen(cmd, stdout=out, stderr=subprocess.STDOUT, env=env)
        why = None
        while p.poll() is None:
            time.sleep(5)
            text = open(log, encoding='utf-8', errors='replace').read()
            m = fatal.search(text)
            if m:
                why = m.group(0)
            elif time.time() - t0 > a.timeout:
                why = f'timed out after {a.timeout} s'
            if why:
                # The game is stuck on an error window (or never quit): close its windows, as a player would.
                subprocess.run(['taskkill', '/T', '/PID', str(p.pid)], capture_output=True)
                try:
                    p.wait(timeout=60)
                except subprocess.TimeoutExpired:
                    print(f'{stage}: the game didn\'t close; pid {p.pid} left running')
                print(f'{stage}: stopped ({why})')
                break
    for f in FLAGS:
        if os.path.exists(os.path.join(run, f)):
            os.remove(os.path.join(run, f))
    return log, time.time() - t0


def far(a, saves):
    """The far stage (see the top): the mods folder and configs set, the game run with FarDev driving it."""
    if not os.path.exists(os.path.join(saves, 'Views Test', 'level.dat')):
        sys.exit(f'far: no "Views Test" world in {saves} (run the views stage first)')
    levelnbt.allow_commands(os.path.join(saves, 'Views Test', 'level.dat'))
    run = a.run
    mods, off = os.path.join(run, 'mods'), os.path.join(run, 'mods-off')
    os.makedirs(mods, exist_ok=True)
    os.makedirs(off, exist_ok=True)
    dh = [f for f in os.listdir(mods) + os.listdir(off) if f.startswith('DistantHorizons')]
    for f in dh:
        src = os.path.join(mods, f) if os.path.exists(os.path.join(mods, f)) else os.path.join(off, f)
        dst = os.path.join(mods if a.dh else off, f)
        if src != dst:
            shutil.move(src, dst)
    if a.dh and not dh:
        print(f'far --dh: no Distant Horizons jar in {mods} or {off} (the build must bring it: -Pwith_dh)')
    config = os.path.join(run, 'config')
    os.makedirs(config, exist_ok=True)
    for name in ('iris.properties', 'oculus.properties'):
        iris = os.path.join(config, name)
        lines = [l for l in (open(iris, encoding='utf-8').read().splitlines() if os.path.exists(iris) else []) if not l.startswith(('enableShaders=', 'shaderPack='))]
        lines += [f'enableShaders={"true" if a.shaders else "false"}', f'shaderPack={a.pack}']
        open(iris, 'w', encoding='utf-8', newline='\n').write('\n'.join(lines) + '\n')
    # Where the game runs in other names than the mods' (Fabric and Forge on 1.21.1 and 1.20.1), the
    # build brings the shader mods and Distant Horizons remapped, not run/mods (builds without the
    # properties ignore them).
    gradle_args = ['-Pwith_shaders'] + (['-Pwith_dh'] if a.dh else [])
    if a.shaders:
        packs = os.path.join(run, 'shaderpacks')
        os.makedirs(packs, exist_ok=True)
        if not os.path.exists(os.path.join(packs, a.pack)):
            sys.exit(f'far --shaders: no {a.pack} in {packs}')
    # NeoForge and Forge open their window before the game reads options.txt (its override size
    # isn't taken): their early window's size, in fml.toml, the same 1920 by 1080.
    fml = os.path.join(config, 'fml.toml')
    if os.path.exists(fml):
        t = open(fml, encoding='utf-8').read()
        t = re.sub(r'earlyWindowWidth = \d+', 'earlyWindowWidth = 1920', t)
        t = re.sub(r'earlyWindowHeight = \d+', 'earlyWindowHeight = 1080', t)
        open(fml, 'w', encoding='utf-8', newline='\n').write(t)
    if a.dh and a.chunks:
        toml = os.path.join(config, 'DistantHorizons.toml')
        if os.path.exists(toml):
            t = open(toml, encoding='utf-8').read()
            t = re.sub(r'lodChunkRenderDistanceRadius = \d+', f'lodChunkRenderDistanceRadius = {a.chunks}', t)
            open(toml, 'w', encoding='utf-8', newline='\n').write(t)
        else:
            print('far --dh: no DistantHorizons.toml yet (its default distance this run; run again for --chunks)')
    label = a.label or ('dh' if a.dh else 'far') + ('-bliss' if a.shaders else '')
    env = dict(os.environ)
    # (Python on Windows names the environment in capitals: Gradle's project properties are case-sensitive.)
    if 'ORG_GRADLE_PROJECT_DEV_MODS' in env:
        env['ORG_GRADLE_PROJECT_dev_mods'] = env.pop('ORG_GRADLE_PROJECT_DEV_MODS')
    props = [a.jvm, f'-Dsprezfarview.devShot=far_{label}', '-Dsprezfarview.devAt=' + ','.join(map(str, FAR_AT)), '-Dsprezfarview.devPitch=10',
             f'-Dsprezfarview.devFrames={a.frames}', f'-Dsprezfarview.devLimit={a.limit}']
    if a.chunks and not a.dh:
        props.append(f'-Dsprezfarview.chunks={a.chunks}')
    env['JAVA_TOOL_OPTIONS'] = ' '.join(props)
    more = {'renderDistance': str(a.rd), 'simulationDistance': '8', 'maxFps': '260', 'enableVsync': 'false', 'fullscreen': 'false',
            'overrideWidth': '1920', 'overrideHeight': '1080', 'inactivityFpsLimit': '"minimized"', 'renderClouds': '"false"'}
    a.timeout = max(a.timeout, a.limit + a.frames + 600)
    # Built first, without the game's JVM options (Gradle's own workers would take them too).
    build_env = dict(env)
    build_env.pop('JAVA_TOOL_OPTIONS', None)
    gradlew = os.path.join('.', 'gradlew.bat' if os.name == 'nt' else 'gradlew')
    project = a.task.rsplit(':', 1)[0]
    subprocess.run([gradlew, '--console=plain', '-q', f'{project}:classes', *gradle_args], env=build_env)
    return game(a, 'far', None, '', world='Views Test', more_options=more, env=env, label=f'far-{label}', gradle_args=gradle_args)


# The ids every release has had, which worlds keep (mod/ids.txt), and the game's (DevIds writes it).
KEPT_IDS = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'ids.txt')
GAME_IDS = 'terraintool-ids.txt'
# Whether a stage found an id of KEPT_IDS gone: the run fails at the end.
ids_gone = False


def check_ids(run):
    """The game's ids (if the stage opened a world) against KEPT_IDS: those gone, and those new."""
    global ids_gone
    path = os.path.join(run, GAME_IDS)
    if not os.path.exists(path):
        return
    game_ids = {l.strip() for l in open(path, encoding='utf-8') if l.strip()}
    kept = {l.strip() for l in open(KEPT_IDS, encoding='utf-8') if l.strip() and not l.startswith('#')}
    gone, new = sorted(kept - game_ids), sorted(game_ids - kept)
    print(f'  ids: {len(game_ids)} in the game, {len(gone)} of mod/ids.txt gone, {len(new)} not in it yet')
    for i in gone:
        print(f'  ! id gone (worlds kept under it lose it): {i}')
    for i in new[:20]:
        print(f'  new id (add it to mod/ids.txt as it is released): {i}')
    ids_gone = ids_gone or bool(gone)


def summary(stage, log, secs, run):
    text = open(log, encoding='utf-8', errors='replace').read()
    lines = text.splitlines()
    stops = sum(bool(re.search(r'DEVWALK \S+ stop at', l)) for l in lines)
    keep = [l for l in lines if re.search(r'DEVCUSTOMIZE|DEVWALK|DEVTOUR|DEVSHOT (?!screen)|DEVHURT|MOBS|Terrain generator loaded|moved wrongly|BUILD (SUCCESSFUL|FAILED)'
                                          r'|Far view: (dev|off|laid out|filled|whole|band)|Far view [AB]', l)
            and not re.search(r'DEVWALK \S+ stop at', l)]
    errors = [l for l in lines if re.search(r'/ERROR\]|Exception|Mixin apply failed|Failed to load', l)]
    wrongly = sum('moved wrongly' in l for l in lines)
    print(f'== {stage} ({secs:.0f} s, log {log})')
    for l in keep[:80]:
        print('  ' + l[-220:])
    print(f'  moved wrongly: {wrongly}; walk stops (ticks blocked by what it could not step up): {stops}; error lines: {len(errors)}')
    for l in errors[:15]:
        print('  ! ' + l[-220:])
    check_ids(run)


def lock(run):
    """One run of this script per game directory: two would delete each other's flags."""
    os.makedirs(run, exist_ok=True)
    path = os.path.join(run, 'port_test.lock')
    if os.path.exists(path):
        try:
            pid = int(open(path, encoding='utf-8').read().strip() or 0)
        except ValueError:
            pid = 0
        alive = pid and str(pid) in subprocess.run(['tasklist', '/FI', f'PID eq {pid}', '/NH'], capture_output=True, text=True).stdout             if os.name == 'nt' else pid and os.path.exists(f'/proc/{pid}')
        if alive:
            sys.exit(f'{run} is in use by another port_test.py (pid {pid}); wait for it or stop it')
    open(path, 'w', encoding='utf-8').write(str(os.getpid()))
    return path


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('stages', nargs='+')
    ap.add_argument('--task', default='runClient')
    ap.add_argument('--run', default='run')
    ap.add_argument('--timeout', type=int, default=900)
    ap.add_argument('--label', default='', help='far: a name for the run (its shot and log)')
    ap.add_argument('--dh', action='store_true', help='far: Distant Horizons draws the far land (its jar in the mods folder)')
    ap.add_argument('--shaders', action='store_true', help="far: Iris's shader pack on")
    ap.add_argument('--pack', default='Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip')
    ap.add_argument('--rd', type=int, default=16, help='far: render distance')
    ap.add_argument('--frames', type=int, default=30, help='far: seconds of turning round, its frames timed')
    ap.add_argument('--chunks', type=int, default=0, help="far: the far view's reach in chunks (and Distant Horizons'), else their settings")
    ap.add_argument('--limit', type=int, default=900, help='far: the most seconds to wait for it to fill')
    ap.add_argument('--jvm', default='-Xms2G -Xmx8G', help="far: the game's JVM options")
    ap.add_argument('--gradle', default='', help='more Gradle arguments for the game (say --gradle=-Pno_farview: SRTG without Far View)')
    a = ap.parse_args()
    held = lock(a.run)
    try:
        stages(a)
    finally:
        os.remove(held)


def stages(a):
    for stage in a.stages:
        saves = os.path.join(a.run, 'saves')
        if os.path.exists(os.path.join(a.run, GAME_IDS)):
            os.remove(os.path.join(a.run, GAME_IDS))
        if stage == 'customize':
            shutil.rmtree(os.path.join(saves, 'Customize Test'), ignore_errors=True)
            log, secs = game(a, stage, 'devcustomize.flag', '')
        elif stage == 'vanilla':
            # The views' world with Terrain: Vanilla Only, made where "Views Test" is (set aside for it).
            views_world, aside = os.path.join(saves, 'Views Test'), os.path.join(saves, 'Views Test (aside)')
            shutil.rmtree(aside, ignore_errors=True)
            if os.path.exists(views_world):
                os.rename(views_world, aside)
            text = 'terrain=vanilla' + chr(10) + ''.join(f'view=vanilla_{n},{x},{y},{z},{yaw},{pitch}' + chr(10) for n, x, y, z, yaw, pitch in VIEWS)
            try:
                log, secs = game(a, stage, 'devcustomize.flag', text)
            finally:
                shutil.rmtree(os.path.join(saves, 'Vanilla Test'), ignore_errors=True)
                if os.path.exists(views_world):
                    os.rename(views_world, os.path.join(saves, 'Vanilla Test'))
                if os.path.exists(aside):
                    os.rename(aside, views_world)
        elif stage == 'views':
            shutil.rmtree(os.path.join(saves, 'Views Test'), ignore_errors=True)
            text = ''.join(f'view={n},{x},{y},{z},{yaw},{pitch}\n' for n, x, y, z, yaw, pitch in VIEWS)
            log, secs = game(a, stage, 'devcustomize.flag', text)
        elif stage in ('tour', 'walk'):
            # The world was made through Customize, without commands: the tests' need them.
            level = os.path.join(saves, 'Views Test', 'level.dat')
            if not os.path.exists(level):
                sys.exit(f'{stage}: no "Views Test" world in {saves} (run the views stage first)')
            levelnbt.allow_commands(level)
        if stage == 'far':
            log, secs = far(a, saves)
        if stage == 'tour':
            log, secs = game(a, stage, 'devtour.flag', '\n'.join(TOUR) + '\n', world='Views Test')
        if stage == 'walk':
            log, secs = game(a, stage, 'devwalk.flag', '\n'.join(WALK) + '\n', world='Views Test')
        if stage not in ('customize', 'vanilla', 'views', 'tour', 'walk', 'far'):
            sys.exit(f'no stage {stage}')
        summary(stage, log, secs, a.run)
    if ids_gone:
        sys.exit('ids gone: see the lines marked "id gone" above')


if __name__ == '__main__':
    main()
