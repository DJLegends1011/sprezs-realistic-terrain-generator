// What a generator in tools/ writes into the mod's resources, and what it leaves alone.
//
// Human-made art wins: art/ at the repository's root holds files laid out as in the jar
// (art/assets/terraintool/textures/block/heather.png), and the build ships them with the
// resources (docs/ART.md). A generator never writes a file art/ has, and takes out what it wrote
// there before, so the two never clash.
//
// Each generator keeps the list of files it wrote (tools/written/<generator>.txt, paths in the
// resources). Run again, it takes out only those it wrote last time and no longer writes, so
// translations, art and other tools' files are never touched.
import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const MOD = join(dirname(fileURLToPath(import.meta.url)), '..');
const REPO = join(MOD, '..');
/** The mod's resources: mod/common's where the loaders are subprojects, else mod's own. */
export const RESOURCES = existsSync(join(MOD, 'common')) ? join(MOD, 'common', 'src', 'main', 'resources') : join(MOD, 'src', 'main', 'resources');
/** Human-made files, laid out as in the jar. */
export const ART = join(REPO, 'art');

/** Whether art/ has a human-made file for this path in the resources (assets/terraintool/...). */
export function fromArt(path) {
  return existsSync(join(ART, path));
}

/** A path from a list: relative, inside the resources, or the list is refused (it is a file anyone can change). */
function checked(path, list) {
  if (path.startsWith('/') || path.includes('\\') || path.includes(':') || path.split('/').some((p) => p === '..' || p === '')) {
    throw new Error(`${list}: "${path}" isn't a path inside the resources`);
  }
  return path;
}

/** The files one generator writes this run, kept as its list when it is done. */
export class Written {
  constructor(name) {
    this.list = join(MOD, 'tools', 'written', `${name}.txt`);
    this.paths = new Set();
  }

  /** Writes contents (a string or bytes) at path in the resources, unless art/ has it: whether it was written. */
  write(path, contents) {
    if (fromArt(path)) {
      return false;
    }
    const file = join(RESOURCES, checked(path, 'write'));
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, contents);
    this.paths.add(path);
    return true;
  }

  /** How many files it wrote. */
  get size() {
    return this.paths.size;
  }

  /** Done: what it wrote last time and didn't now is taken out, and the list kept. */
  finish() {
    const before = existsSync(this.list) ? readFileSync(this.list, 'utf8').split('\n').map((l) => l.trim()).filter(Boolean) : [];
    for (const p of before) {
      if (!this.paths.has(p)) {
        rmSync(join(RESOURCES, checked(p, this.list)), { force: true });
      }
    }
    mkdirSync(dirname(this.list), { recursive: true });
    writeFileSync(this.list, [...this.paths].sort().join('\n') + '\n');
  }
}
