"""Far-view benchmark: Distant Horizons against Voxy against neither, on the same land.

Runs the dev client (`gradlew runBench`, game directory `run-bench/`) with DevPerf's modes
(`src/client/java/dev/terraintool/client/DevPerf.java`) and collects their results:

    python tools/bench.py setup                  # run-bench/: options, configs, the template world
    python tools/bench.py run --mods dh --save Bench --mode pan --lod 512 --label pan-dh-512
    python tools/bench.py suite [--only fill,pan] [--quick]
    python tools/bench.py report                 # run-bench/results/summary.md
    python tools/bench.py alone --save Vanilla --label alone-vanilla   # Sprez's Far View without SRTG

Each run gets the mods it names through -Dfabric.addMods (run-bench/ has no mods folder of its
own): Sodium and Iris (shaders off) always, with Distant Horizons (its distance set in its config),
Voxy (in its config) or neither. While the game runs, nvidia-smi samples the GPU's load and memory
once a second; the run's results (run-bench/results/<label>.json) get those of its measured span.
Results already there are not run again by `suite` (delete a file to rerun it).

Leave the machine alone while it runs: anything else on it shows up in the numbers.
"""

import argparse
import csv
import datetime
import glob
import json
import os
import re
import shutil
import subprocess
import sys
import time

MOD = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ROOT = os.path.dirname(MOD)
BENCH = os.path.join(MOD, "run-bench")
SAVES = os.path.join(BENCH, "saves")
RESULTS = os.path.join(BENCH, "results")
DEV = os.path.join(MOD, "run")
WORLDS = os.path.join(BENCH, "worlds.json")

SEED = 1907
# The JVM arguments a player's launcher passes, with the 8 GB heap the far view is measured at.
JVM = "-Xms2G -Xmx8G -XX:+UseCompactObjectHeaders -XX:+AlwaysPreTouch -XX:+UseStringDeduplication -XX:+UseZGC"
# Another heap and collector for a run (say the launcher's defaults, -Xmx2G with G1): TT_BENCH_BASE_JVM.
JVM = os.environ.get("TT_BENCH_BASE_JVM") or JVM
WIDTH, HEIGHT = 1920, 1080


def mod_jars(kind):
    """The jars a run of `kind` (dh, voxy, none) loads."""
    def one(pattern, what):
        found = sorted(glob.glob(pattern))
        if not found:
            sys.exit(f"no {what} jar ({pattern})")
        return found[-1]

    # (TT_BENCH_NO_SODIUM: neither Sodium nor Iris, the game's own renderer.)
    jars = [] if os.environ.get("TT_BENCH_NO_SODIUM") else [one(os.path.join(DEV, "mods", "sodium-fabric-*.jar"), "Sodium"), one(os.path.join(DEV, "mods", "iris-fabric-*.jar"), "Iris")]
    if kind == "dh":
        jars.append(one(os.path.join(DEV, "mods", "DistantHorizons-*.jar"), "Distant Horizons"))
    elif kind == "voxy":
        # (Voxy's jar beside the others, or wherever VOXY_JAR says.)
        jars.append(one(os.environ.get("VOXY_JAR") or os.path.join(DEV, "mods", "voxy-*.jar"), "Voxy"))
    elif kind not in ("none", "far"):
        sys.exit(f"unknown mods {kind}")
    return jars


def java_home():
    if os.environ.get("JAVA_HOME") and "25" in os.environ["JAVA_HOME"]:
        return os.environ["JAVA_HOME"]
    found = sorted(glob.glob(os.path.join(os.path.expanduser("~"), ".gradle", "jdks", "*25*")))
    found = [f for f in found if os.path.isdir(f)]
    if not found:
        sys.exit("no JDK 25 (set JAVA_HOME)")
    return found[-1]


def set_option(lines, key, value):
    for i, line in enumerate(lines):
        if line.startswith(key + ":"):
            lines[i] = f"{key}:{value}"
            return
    lines.append(f"{key}:{value}")


def setup(_args=None):
    os.makedirs(os.path.join(BENCH, "config"), exist_ok=True)
    os.makedirs(SAVES, exist_ok=True)
    os.makedirs(RESULTS, exist_ok=True)
    # The dev client's video options, uncapped: no vsync, no frame limit (260 is "unlimited").
    lines = open(os.path.join(DEV, "options.txt"), encoding="utf-8").read().splitlines()
    for key, value in [("enableVsync", "false"), ("maxFps", "260"), ("fullscreen", "false"), ("renderDistance", "32"), ("simulationDistance", "12"),
                       ("onboardAccessibility", "false"), ("pauseOnLostFocus", "false"), ("inactivityFpsLimit", '"minimized"')]:
        set_option(lines, key, value)
    open(os.path.join(BENCH, "options.txt"), "w", encoding="utf-8").write("\n".join(lines) + "\n")
    # Its mods' configs as they are (Distant Horizons' threads and quality, Sodium's), shaders off.
    for name in ["DistantHorizons.toml", "sodium-options.json", "sodium-mixins.properties", "terraintool-client.properties"]:
        src = os.path.join(DEV, "config", name)
        if os.path.exists(src):
            shutil.copy(src, os.path.join(BENCH, "config", name))
    iris = open(os.path.join(DEV, "config", "iris.properties"), encoding="utf-8").read()
    iris = re.sub(r"enableShaders=\w+", "enableShaders=false", iris)
    open(os.path.join(BENCH, "config", "iris.properties"), "w", encoding="utf-8").write(iris)
    if not os.path.isdir(os.path.join(SAVES, "Template")):
        new_world("Template")
    print(f"set up {BENCH}")


def worlds():
    return json.load(open(WORLDS, encoding="utf-8")) if os.path.exists(WORLDS) else {}


def new_world(name, seed=SEED):
    """An empty save of the world of continents (the built-in continents), and where players appear."""
    out = subprocess.run(["cargo", "run", "-q", "-p", "mc-native", "--release", "--example", "new_world", "--", SAVES, name, str(seed), "builtin"],
                         cwd=ROOT, capture_output=True, text=True, check=True).stdout
    spawn = [int(v) for v in re.search(r"spawn (-?\d+) (-?\d+) (-?\d+)", out).groups()]
    w = worlds()
    w[name] = {"seed": seed, "spawn": spawn}
    json.dump(w, open(WORLDS, "w", encoding="utf-8"), indent=2)
    print(f"world {name}: seed {seed}, spawn {spawn}")


def copy_save(name, target, without_srtg=False):
    """A copy of one of the game's own saves (%APPDATA%/.minecraft/saves) for runs; the save itself isn't touched.
    Without SRTG: a save made with it installed names its data pack and (Fabric's list of every mod's
    registry entries) its blocks, and the game asks about them before it opens the world, waiting on
    an answer; the copy has neither, for the far view alone (`alone`)."""
    src = os.path.join(os.environ["APPDATA"], ".minecraft", "saves", name)
    dst = os.path.join(SAVES, target)
    if os.path.exists(dst):
        shutil.rmtree(dst)
    shutil.copytree(src, dst, ignore=shutil.ignore_patterns("session.lock"))
    if without_srtg:
        sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
        import levelnbt
        gone = levelnbt.drop_data_pack(os.path.join(dst, "level.dat"), "terraintool")
        entries = os.path.join(dst, "data", "fabric", "registry_entries.dat")
        if os.path.exists(entries):
            os.remove(entries)
        print(f"  without SRTG: data packs {gone} off, Fabric's registry entries gone")
    w = worlds()
    w[target] = {"copied": name}
    json.dump(w, open(WORLDS, "w", encoding="utf-8"), indent=2)
    print(f"copied {name} as {target}")


def fresh(name):
    """A copy of the template world (no chunks made yet) under `name`, replacing any before."""
    dst = os.path.join(SAVES, name)
    if os.path.exists(dst):
        shutil.rmtree(dst)
    shutil.copytree(os.path.join(SAVES, "Template"), dst)
    w = worlds()
    w[name] = dict(w["Template"])
    json.dump(w, open(WORLDS, "w", encoding="utf-8"), indent=2)


def configure_distance(mods, lod):
    """Sets the far view's distance (chunks) in the config of the mod that draws it."""
    if mods == "dh":
        path = os.path.join(BENCH, "config", "DistantHorizons.toml")
        text = open(path, encoding="utf-8").read()
        text, n = re.subn(r"lodChunkRenderDistanceRadius = \d+", f"lodChunkRenderDistanceRadius = {lod}", text)
        if n != 1:
            sys.exit("Distant Horizons' config has no lodChunkRenderDistanceRadius")
        open(path, "w", encoding="utf-8").write(text)
    elif mods == "voxy":
        # Voxy keeps its distance in top-level sections, 32 chunks each (its menu shows chunks).
        path = os.path.join(BENCH, "config", "voxy-config.json")
        conf = json.load(open(path, encoding="utf-8")) if os.path.exists(path) else {}
        conf.update({"enabled": True, "enable_rendering": True, "ingest_enabled": True, "section_render_distance": lod / 32})
        json.dump(conf, open(path, "w", encoding="utf-8"), indent=2)


class GpuSampler:
    """nvidia-smi once a second, into a CSV, while the game runs."""

    def __init__(self, path):
        self.path = path
        self.proc = None
        try:
            self.proc = subprocess.Popen(["nvidia-smi", "--query-gpu=timestamp,utilization.gpu,memory.used", "--format=csv,noheader,nounits", "-lms", "1000"],
                                         stdout=open(path, "w"), stderr=subprocess.DEVNULL)
        except OSError:
            print("no nvidia-smi: no GPU load or memory")

    def stop(self):
        if self.proc:
            self.proc.terminate()
            self.proc.wait()

    def span(self, start_ms, end_ms, baseline):
        if not self.proc or not os.path.exists(self.path):
            return None
        util, mem = [], []
        for row in csv.reader(open(self.path, encoding="utf-8")):
            try:
                t = datetime.datetime.strptime(row[0].strip(), "%Y/%m/%d %H:%M:%S.%f").timestamp() * 1000
            except (ValueError, IndexError):
                continue
            if start_ms <= t <= end_ms:
                util.append(float(row[1]))
                mem.append(float(row[2]))
        if not util:
            return None
        return {"utilAvg": sum(util) / len(util), "utilMax": max(util), "vramMaxMb": max(mem), "vramAvgMb": sum(mem) / len(mem),
                "vramBaselineMb": baseline, "vramGameMaxMb": max(mem) - baseline}


def vram_now():
    try:
        out = subprocess.run(["nvidia-smi", "--query-gpu=memory.used", "--format=csv,noheader,nounits"], capture_output=True, text=True).stdout
        return float(out.split()[0])
    except (OSError, ValueError, IndexError):
        return 0.0


def run(mods, save, mode, label, lod=0, rd=32, seconds=60, speed=2, settle=0, shots="", radius="", height=None, idle=None, timeout=None, keep_view=False, extra=(), clouds=True):
    """One run of the dev client; its results, or None if it didn't finish."""
    os.makedirs(RESULTS, exist_ok=True)
    w = worlds().get(save)
    if not w:
        sys.exit(f"no world {save} (bench.py setup, or a suite run, makes them)")
    configure_distance(mods, lod)
    # The game's clouds on, as in a game without Distant Horizons: DH turns them off as it starts
    # (its overrideVanillaGraphicsSettings) and draws its own, and the game keeps that for the next run.
    # (Off with --no-clouds, as the earliest runs had them, to compare with those.)
    options = os.path.join(BENCH, "options.txt")
    lines = open(options, encoding="utf-8").read().splitlines()
    set_option(lines, "renderClouds", '"true"' if clouds else '"false"')
    open(options, "w", encoding="utf-8").write("\n".join(lines) + "\n")
    flag = [str(seconds), str(speed), str(rd), f"mode={mode}", f"label={label}", f"lod={lod}", f"out=results/{label}.json"]
    if keep_view:
        flag.append("view=keep")
    elif w.get("spawn"):
        flag.append("at=" + ",".join(str(v) for v in w["spawn"]))
    if settle:
        flag.append(f"settle={settle}")
    if shots:
        flag.append(f"shots={shots}")
    if radius:
        flag.append(f"radius={radius}")
    if height is not None:
        flag.append(f"height={height}")
    if idle is not None:
        flag.append(f"idle={idle}")
    open(os.path.join(BENCH, "devperf.flag"), "w").write(" ".join(flag))
    result_path = os.path.join(RESULTS, f"{label}.json")
    if os.path.exists(result_path):
        os.remove(result_path)
    env = dict(os.environ)
    env["JAVA_HOME"] = java_home()
    env["JAVA_TOOL_OPTIONS"] = JVM + " -Dfabric.addMods=" + os.pathsep.join(mod_jars(mods) + list(extra))
    if mods == "far":
        # Sprez's Far View (../farview, bundled with SRTG), out to the distance asked for.
        # (With no distance asked, the preset's: TT_BENCH_JVM=-Dsprezfarview.preset=...)
        env["JAVA_TOOL_OPTIONS"] += " -Dsprezfarview=true" + (f" -Dsprezfarview.chunks={lod}" if lod else "")
    else:
        # (On by default in its settings: off for the others.)
        env["JAVA_TOOL_OPTIONS"] += " -Dsprezfarview=false"
    # More for the game's JVM (say a far view setting): TT_BENCH_JVM in the environment.
    env["JAVA_TOOL_OPTIONS"] += " " + os.environ.get("TT_BENCH_JVM", "")
    env.pop("TT_NO_DH_FEED", None)
    baseline = vram_now()
    gpu = GpuSampler(os.path.join(RESULTS, f"{label}.gpu.csv"))
    log_path = os.path.join(RESULTS, f"{label}.log")
    print(f"{time.strftime('%H:%M:%S')} {label}: {mods}, {mode}, far view {lod}, render distance {rd}, world {save}", flush=True)
    t0 = time.time()
    limit = timeout or (settle + seconds + 600)
    with open(log_path, "w", encoding="utf-8", errors="replace") as log:
        gradle = os.path.join(MOD, "gradlew.bat" if os.name == "nt" else "gradlew")
        proc = subprocess.Popen([gradle, "runBench", "--console=plain", f"--args=--quickPlaySingleplayer {save} --width {WIDTH} --height {HEIGHT}"],
                                cwd=MOD, env=env, stdout=log, stderr=subprocess.STDOUT)
        try:
            proc.wait(timeout=limit)
        except subprocess.TimeoutExpired:
            print(f"  {label}: no end after {limit} s; stopping it")
            if os.name == "nt":
                subprocess.run(["taskkill", "/T", "/F", "/PID", str(proc.pid)], capture_output=True)
            else:
                proc.kill()
            proc.wait()
    gpu.stop()
    os.remove(os.path.join(BENCH, "devperf.flag"))
    if not os.path.exists(result_path):
        print(f"  {label}: no results ({log_path})")
        return None
    result = json.load(open(result_path, encoding="utf-8"))
    result["wallSeconds"] = time.time() - t0
    result["world"] = save
    g = gpu.span(result["startMillis"], result["endMillis"], baseline)
    if g:
        result["nvidia"] = g
    json.dump(result, open(result_path, "w", encoding="utf-8"), indent=2)
    print("  " + one_line(result), flush=True)
    return result


def alone(save, label, mods="far", limit=300, extra=(), srtg=False):
    """The far view by itself, without SRTG: its own bench client (`gradlew :farview:runFarviewBench`,
    the same game directory), driven by its FarDev (no DevPerf there): hovering over the save, a
    screenshot once it has filled (screenshots/bench_<label>.png), and its log's far view lines.
    With srtg, the same in SRTG's bench client, to compare."""
    os.makedirs(RESULTS, exist_ok=True)
    options = os.path.join(BENCH, "options.txt")
    lines = open(options, encoding="utf-8").read().splitlines()
    # (TT_BENCH_NO_CLOUDS: the game's clouds off, for a clear horizon.)
    set_option(lines, "renderClouds", '"false"' if os.environ.get("TT_BENCH_NO_CLOUDS") else '"true"')
    open(options, "w", encoding="utf-8").write("\n".join(lines) + "\n")
    shot = f"bench_{label}"
    env = dict(os.environ)
    env["JAVA_HOME"] = java_home()
    env["JAVA_TOOL_OPTIONS"] = (JVM + " -Dfabric.addMods=" + os.pathsep.join(mod_jars(mods) + list(extra)) + f" -Dsprezfarview.devShot={shot}"
                                + f" -Dsprezfarview.devLimit={limit} " + os.environ.get("TT_BENCH_JVM", ""))
    log_path = os.path.join(RESULTS, f"{label}.log")
    print(f"{time.strftime('%H:%M:%S')} {label}: the far view {'with SRTG' if srtg else 'alone'}, {mods}, world {save}", flush=True)
    t0 = time.time()
    with open(log_path, "w", encoding="utf-8", errors="replace") as log:
        gradle = os.path.join(MOD, "gradlew.bat" if os.name == "nt" else "gradlew")
        proc = subprocess.Popen([gradle, ":runBench" if srtg else ":farview:runFarviewBench", "--console=plain", f"--args=--quickPlaySingleplayer {save} --width {WIDTH} --height {HEIGHT}"],
                                cwd=MOD, env=env, stdout=log, stderr=subprocess.STDOUT)
        try:
            proc.wait(timeout=limit + 600)
        except subprocess.TimeoutExpired:
            print(f"  {label}: no end after {limit + 600} s; stopping it")
            if os.name == "nt":
                subprocess.run(["taskkill", "/T", "/F", "/PID", str(proc.pid)], capture_output=True)
            else:
                proc.kill()
            proc.wait()
    text = open(log_path, encoding="utf-8", errors="replace").read()
    far = [line.split("Far view: ", 1)[1] for line in text.splitlines() if "Far view: " in line]
    filled = re.search(r"dev shot \S+ \(filled in (\S+) s", text)
    mods_line = re.search(r"Loading \d+ mods:.*?(?=\n\S)", text, re.S)
    result = {"label": label, "mods": mods, "world": save, "alone": not srtg, "wallSeconds": time.time() - t0,
              "filledSeconds": float(filled.group(1)) if filled else None, "shot": f"screenshots/{shot}.png", "farView": far,
              "srtgLoaded": "terraintool" in (mods_line.group(0) if mods_line else "")}
    json.dump(result, open(os.path.join(RESULTS, f"{label}.json"), "w", encoding="utf-8"), indent=2)
    print(f"  filled in {result['filledSeconds']} s; SRTG loaded: {result['srtgLoaded']}; {len(far)} far view lines; {result['shot']}", flush=True)
    return result


def one_line(r):
    f, g = r.get("frameMs", {}), r.get("gpuMs", {})
    s = f"frames p50 {f.get('p50', 0):.1f} p99 {f.get('p99', 0):.1f} max {f.get('max', 0):.1f} ms, 1% low {f.get('low1Fps', 0):.0f} fps; gpu p50 {g.get('p50', 0):.1f} ms"
    m = r.get("memory", {}).get("heapMb", {})
    s += f"; heap max {m.get('max', 0):.0f} MB"
    if "nvidia" in r:
        s += f"; VRAM +{r['nvidia']['vramGameMaxMb']:.0f} MB"
    if "fill" in r:
        s += f"; filled in {r['fill']['lastFedSeconds']:.0f} s ({r['fill']['sections']} sections)"
    if "pregen" in r:
        s += "; pregen " + ", ".join(f"r{m['radius']} {m['seconds']:.0f} s" for m in r["pregen"]["milestones"])
    return s


# The comparison, in the order it runs. Fills each start from a fresh world; Bench is filled by
# Distant Horizons to 1024 and given Voxy's chunks to 512, and then every pan looks over it (both
# mods' data and the same chunks on disk); flights go through new land from fresh worlds.
DISTANCES = [256, 512, 1024]
VOXY_DISTANCES = [256, 512]
# High over the spawn, so most of the view is far terrain.
VANTAGE = 300
PAN = dict(seconds=60, settle=90, shots="0,15,30,45", height=VANTAGE)


def plan(quick=False):
    runs = []
    for lod in DISTANCES:
        save = "Bench" if lod == DISTANCES[-1] else f"Fill{lod}"
        runs.append(dict(label=f"fill-dh-{lod}", mods="dh", save=save, fresh=True, mode="fill", lod=lod, seconds=60 if quick else 3600, shots="10,30,60,120,300,600",
                         height=VANTAGE))
    runs.append(dict(label="pregen-voxy", mods="voxy", save="Bench", mode="pregen", lod=VOXY_DISTANCES[-1], rd=12,
                     radius=",".join(str(d) for d in ([16, 32] if quick else VOXY_DISTANCES)), seconds=600 if quick else 4 * 3600, shots="0",
                     height=VANTAGE))
    runs.append(dict(label="pan-none", mods="none", save="Bench", mode="pan", lod=0, **PAN))
    for lod in DISTANCES:
        runs.append(dict(label=f"pan-dh-{lod}", mods="dh", save="Bench", mode="pan", lod=lod, **PAN))
    for lod in VOXY_DISTANCES:
        runs.append(dict(label=f"pan-voxy-{lod}", mods="voxy", save="Bench", mode="pan", lod=lod, **PAN))
    for mods, lod in [("none", 0), ("dh", 256), ("voxy", 256)]:
        runs.append(dict(label=f"fly-{mods}" + (f"-{lod}" if lod else ""), mods=mods, save=f"Fly{mods.capitalize()}", fresh=True, mode="fly", lod=lod,
                         seconds=60, speed=2, settle=10))
    if quick:
        for r in runs:
            if r["mode"] in ("pan", "fly"):
                r.update(seconds=15, settle=min(r.get("settle", 0), 20))
            r["label"] = "quick-" + r["label"]
            r["save"] = "Quick" + r["save"]
    return runs


def suite(args):
    setup()
    only = set(args.only.split(",")) if args.only else None
    for r in plan(args.quick):
        if only and r["mode"] not in only and r["label"] not in only:
            continue
        if os.path.exists(os.path.join(RESULTS, r["label"] + ".json")):
            print(f"{r['label']}: done before, skipped")
            continue
        r = dict(r)
        if r.pop("fresh", False):
            fresh(r["save"])
        run(**r)
    report()


def report(_args=None):
    rows = []
    for path in sorted(glob.glob(os.path.join(RESULTS, "*.json"))):
        r = json.load(open(path, encoding="utf-8"))
        rows.append(r)
    order = {"fill": 0, "pregen": 1, "pan": 2, "fly": 3}
    rows.sort(key=lambda r: (order.get(r.get("mode"), 9), r.get("lodMod", ""), r.get("lodDistance", 0)))
    out = ["# Far-view benchmark", "", f"{datetime.datetime.now():%Y-%m-%d %H:%M}, seed {SEED}, {WIDTH}x{HEIGHT}, shaders off, vsync off, uncapped.", "",
           "| Run | Mod | Far view | Frame p50 | p99 | max | 1% low | >50 ms | GPU p50 | p99 | Heap avg / max | Committed max | GC pauses | CPU | VRAM | Filled / made |",
           "|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|"]
    for r in rows:
        f, g, m = r.get("frameMs", {}), r.get("gpuMs", {}), r.get("memory", {})
        pauses = [v for k, v in r.get("gc", {}).items() if "Pauses" in k or "Young" in k or "Old" in k]
        gc = f"{sum(p['count'] for p in pauses)} ({sum(p['ms'] for p in pauses)} ms)" if pauses else "-"
        extra = ""
        if "fill" in r:
            extra = f"{r['fill']['lastFedSeconds']:.0f} s" + ("" if r["fill"]["complete"] else " (cut off)")
        if "pregen" in r:
            extra = ", ".join(f"r{x['radius']}: {x['seconds'] / 60:.1f} min" for x in r["pregen"]["milestones"])
        vram = f"+{r['nvidia']['vramGameMaxMb']:.0f} MB" if "nvidia" in r else "-"
        out.append(f"| {r['label']} | {r.get('lodMod')} | {r.get('lodDistance') or '-'} | {f.get('p50', 0):.1f} | {f.get('p99', 0):.1f} | {f.get('max', 0):.0f} | "
                   f"{f.get('low1Fps', 0):.0f} | {f.get('over50', 0)} | {g.get('p50', 0):.1f} | {g.get('p99', 0):.1f} | "
                   f"{m.get('heapMb', {}).get('avg', 0):.0f} / {m.get('heapMb', {}).get('max', 0):.0f} | {m.get('committedMb', {}).get('max', 0):.0f} | {gc} | "
                   f"{r.get('cpuPercent', 0):.0f}% | {vram} | {extra} |")
    out += ["", "Frame and GPU times in ms; memory in MB. GPU: the GPU's span of each frame's drawing (driver timestamps). "
            "VRAM: the most the GPU had in use during the run less what it had before the game started. "
            "GC pauses: the collectors' stop-the-world pauses (ZGC's \"Pauses\")."]
    os.makedirs(RESULTS, exist_ok=True)
    path = os.path.join(RESULTS, "summary.md")
    open(path, "w", encoding="utf-8").write("\n".join(out) + "\n")
    print("\n".join(out))
    print(f"\n{path}")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    sub.add_parser("setup")
    s = sub.add_parser("suite")
    s.add_argument("--only", help="modes or labels, comma-separated")
    s.add_argument("--quick", action="store_true", help="short runs with quick- labels, to check the harness")
    r = sub.add_parser("run")
    r.add_argument("--mods", choices=["dh", "voxy", "none", "far"], required=True)
    r.add_argument("--save", required=True)
    r.add_argument("--fresh", action="store_true", help="start from a copy of the template world")
    r.add_argument("--mode", choices=["fly", "pan", "fill", "pregen"], required=True)
    r.add_argument("--label", required=True)
    r.add_argument("--lod", type=int, default=0)
    r.add_argument("--rd", type=int, default=32)
    r.add_argument("--seconds", type=int, default=60)
    r.add_argument("--speed", type=int, default=2)
    r.add_argument("--settle", type=int, default=0)
    r.add_argument("--shots", default="")
    r.add_argument("--radius", default="")
    r.add_argument("--height", type=int)
    r.add_argument("--keep-view", action="store_true", help="stay where the save has the player, facing as they were")
    r.add_argument("--no-clouds", dest="clouds", action="store_false", help="the game's clouds off (as the earliest runs had them)")
    r.add_argument("--with", dest="extra", action="append", default=[], help="another mod jar to load (a copied save may need the mods it was played with)")
    o = sub.add_parser("alone", help="the far view by itself, without SRTG: a screenshot once it has filled, and its log")
    o.add_argument("--save", required=True)
    o.add_argument("--label", required=True)
    o.add_argument("--mods", choices=["far", "dh"], default="far", help="dh: with Distant Horizons too (the far view should stand aside)")
    o.add_argument("--limit", type=int, default=300, help="seconds to wait for it to fill")
    o.add_argument("--with", dest="extra", action="append", default=[], help="another mod jar to load")
    o.add_argument("--srtg", action="store_true", help="the same, in SRTG's bench client")
    c = sub.add_parser("copy", help="copy a save from the game's own saves folder for runs (its spawn unknown: use --keep-view)")
    c.add_argument("name")
    c.add_argument("--as", dest="target")
    c.add_argument("--without-srtg", action="store_true", help="for bench.py alone: SRTG's data pack and Fabric's registry entries out of the copy")
    sub.add_parser("report")
    a = p.parse_args()
    if a.cmd == "setup":
        setup()
    elif a.cmd == "suite":
        suite(a)
    elif a.cmd == "copy":
        copy_save(a.name, a.target or a.name.replace(" ", ""), without_srtg=a.without_srtg)
    elif a.cmd == "alone":
        alone(a.save, a.label, mods=a.mods, limit=a.limit, extra=a.extra, srtg=a.srtg)
    elif a.cmd == "run":
        if a.fresh:
            fresh(a.save)
        run(a.mods, a.save, a.mode, a.label, lod=a.lod, rd=a.rd, seconds=a.seconds, speed=a.speed, settle=a.settle, shots=a.shots, radius=a.radius, height=a.height, keep_view=a.keep_view, extra=a.extra, clouds=a.clouds)
    else:
        report()


if __name__ == "__main__":
    main()
