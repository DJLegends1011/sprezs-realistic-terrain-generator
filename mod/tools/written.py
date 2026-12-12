"""What a generator in tools/ writes into the mod's resources, and what it leaves alone (as
tools/written.mjs does for the generators in JavaScript).

Human-made art wins: art/ at the repository's root holds files laid out as in the jar
(art/assets/terraintool/textures/entity/fauna/elk.png), and the build ships them with the
resources (docs/ART.md). A generator never writes a file art/ has, and takes out what it wrote
there before, so the two never clash.

Each generator keeps the list of files it wrote (tools/written/<generator>.txt, paths in the
resources). Run again, it takes out only those it wrote last time and no longer writes, so
translations, art and other tools' files are never touched."""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
MOD = os.path.normpath(os.path.join(HERE, '..'))
# The mod's resources: mod/common's where the loaders are subprojects, else mod's own.
RESOURCES = os.path.join(MOD, 'common', 'src', 'main', 'resources') if os.path.isdir(os.path.join(MOD, 'common')) else os.path.join(MOD, 'src', 'main', 'resources')
ART = os.path.normpath(os.path.join(MOD, '..', 'art'))


def from_art(path):
    """Whether art/ has a human-made file for this path in the resources (assets/terraintool/...)."""
    return os.path.exists(os.path.join(ART, *path.split('/')))


def checked(path, where):
    """A path from a list: relative, inside the resources, or the list is refused (it is a file anyone can change)."""
    parts = path.split('/')
    if path.startswith('/') or '\\' in path or ':' in path or any(p in ('', '.', '..') for p in parts):
        raise SystemExit(f'{where}: "{path}" isn\'t a path inside the resources')
    return os.path.join(RESOURCES, *parts)


class Written:
    """The files one generator writes this run, kept as its list when it is done."""

    def __init__(self, name):
        self.list = os.path.join(HERE, 'written', name + '.txt')
        self.paths = set()

    def save(self, path, image):
        """Saves a picture (PIL) at path in the resources, unless art/ has it: whether it was saved."""
        if from_art(path):
            return False
        file = checked(path, 'save')
        os.makedirs(os.path.dirname(file), exist_ok=True)
        image.save(file)
        self.paths.add(path)
        return True

    def finish(self):
        """Done: what it wrote last time and didn't now is taken out, and the list kept."""
        before = []
        if os.path.exists(self.list):
            before = [l.strip() for l in open(self.list, encoding='utf-8') if l.strip()]
        for p in before:
            if p not in self.paths:
                file = checked(p, self.list)
                if os.path.exists(file):
                    os.remove(file)
        os.makedirs(os.path.dirname(self.list), exist_ok=True)
        with open(self.list, 'w', encoding='utf-8', newline='\n') as f:
            f.write(''.join(p + '\n' for p in sorted(self.paths)))
