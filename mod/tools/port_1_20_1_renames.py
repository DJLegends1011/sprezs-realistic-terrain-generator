"""The mechanical part of bringing 1.21.1's code (mod/common, mod/fabric) to 1.20.1: names 1.20.1 has
otherwise, and Java 21 calls Java 17 lacks (dev.terraintool.util.Java17 stands in). Run from mod/ on
files or folders: python -I tools/port_1_20_1_renames.py <file or dir>... Running it twice changes
nothing more. (tools/port_1_21_1_renames.py does main's 26.3 code first.)"""
import os, re, sys

PLAIN = [
    # 1.21 added these factories; 1.20.1 has the constructors.
    ('ResourceLocation.fromNamespaceAndPath(', 'new ResourceLocation('),
    ('ResourceLocation.withDefaultNamespace(', 'new ResourceLocation('),
    ('ResourceLocation.parse(', 'new ResourceLocation('),
    ('ResourceLocation.tryParse(', 'ResourceLocation.tryParse('),
    # 1.20.5 made spawn placement types a registry; 1.20.1 has an enum.
    ('import net.minecraft.world.entity.SpawnPlacementType;\n', ''),
    ('import net.minecraft.world.entity.SpawnPlacementTypes;\n', ''),
    ('SpawnPlacementTypes.', 'SpawnPlacements.Type.'),
    # Java 21's Math.clamp.
    ('Math.clamp(', 'dev.terraintool.util.Java17.clamp('),
]
WORD = [
    (r'\bSpawnPlacementType\b', 'SpawnPlacements.Type'),
]


def port(p):
    s = open(p, encoding='utf-8').read()
    t = s
    for a, b in PLAIN:
        t = t.replace(a, b)
    for a, b in WORD:
        t = re.sub(a, b, t)
    # SpawnPlacements.Type needs SpawnPlacements imported.
    if 'SpawnPlacements.Type' in t and 'import net.minecraft.world.entity.SpawnPlacements;' not in t:
        t = re.sub(r'(\npackage [^;]+;\n)', r'\1\nimport net.minecraft.world.entity.SpawnPlacements;\n', t, count=1)
    if t != s:
        open(p, 'w', encoding='utf-8', newline='').write(t)
        return True
    return False


n = 0
for arg in sys.argv[1:]:
    paths = [arg] if os.path.isfile(arg) else [os.path.join(d, f) for d, _, fs in os.walk(arg) for f in fs if f.endswith('.java')]
    for p in paths:
        n += port(p)
print(n, 'files changed')
