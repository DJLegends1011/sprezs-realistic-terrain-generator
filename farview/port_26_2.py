"""Turns Sprez's Far View for Minecraft 26.3 (main's farview/src) into the one for 26.2 (branch
mc/26.2). It was run once to make this branch's sources, which are committed; run it again on a
fresh copy of main's farview/src to bring a big change over in one go (from the repository root):
    git checkout main -- farview/src && git reset -q -- farview/src
    python -I farview/port_26_2.py farview/src
(then build, test and commit; small changes come over by cherry-pick as usual). farview/src is the
far view itself; the loaders' projects beside it (farview/fabric, farview/neoforge: entry points,
fabric.mod.json, neoforge.mods.toml with 26.2's version ranges) and the build files are this
branch's own, not taken from main.
What changes, and why:
- 26.3 renamed the GPU layer to com.mojang.renderpearl; 26.2 has the same classes, mostly with the
  same shape, under com.mojang.blaze3d.
- The far view of vanilla worlds (VanillaSource) reads 26.3's material system, which 26.2 hasn't:
  it is left out, so only worlds whose mod offers a far source (SRTG's continents, through the
  sprezfarview entrypoint) are drawn, in singleplayer and streamed from a server.
The rest (26.2's draw calls, the frame's pass) is in the edits below."""
import os, re, subprocess, sys

root = sys.argv[1]
J = os.path.join(root, 'main', 'java', 'net', 'sprezmods', 'farview')


def edit(path, pairs, count=1):
    s = open(path, encoding='utf-8').read()
    for a, b in pairs:
        n = s.count(a)
        if (count is not None and n != count) or n == 0:
            raise SystemExit(f'{os.path.basename(path)}: {n} of: {a[:90]}')
        s = s.replace(a, b)
    open(path, 'w', encoding='utf-8', newline='\n').write(s)


# ---- The GPU layer's packages.
PACKAGES = [
    ('com.mojang.renderpearl.api.GpuFormat', 'com.mojang.blaze3d.GpuFormat'),
    ('com.mojang.renderpearl.api.buffers.', 'com.mojang.blaze3d.buffers.'),
    ('com.mojang.renderpearl.api.commands.', 'com.mojang.blaze3d.systems.'),
    ('com.mojang.renderpearl.api.pipeline.UniformType', 'com.mojang.blaze3d.shaders.UniformType'),
    ('com.mojang.renderpearl.api.pipeline.', 'com.mojang.blaze3d.pipeline.'),
    ('com.mojang.renderpearl.api.textures.', 'com.mojang.blaze3d.textures.'),
    ('com.mojang.renderpearl.backend.opengl.', 'com.mojang.blaze3d.opengl.'),
]
for dirpath, _, files in os.walk(J):
    for f in files:
        if not f.endswith('.java'):
            continue
        p = os.path.join(dirpath, f)
        t = open(p, encoding='utf-8').read()
        t0 = t
        for a, b in PACKAGES:
            t = t.replace(a, b)
        if t != t0:
            open(p, 'w', encoding='utf-8', newline='\n').write(t)

# ---- FarRenderer: 26.2's draw calls.
fr = os.path.join(J, 'FarRenderer.java')
s = open(fr, encoding='utf-8').read()
s = s.replace('import com.mojang.blaze3d.pipeline.PrimitiveTopology;', 'import com.mojang.blaze3d.PrimitiveTopology;')
# Samplers are declared in the bind group with withSampler, bound in the pass with bindTexture.
s = re.sub(r'\.withUniform\("(Sampler\d)", UniformType\.COMBINED_IMAGE_SAMPLER\)', r'.withSampler("\1")', s)
s = re.sub(r'pass\.setUniform\("(Sampler\d)", ([^;]+?), ([^;,]+?)\);', r'pass.bindTexture("\1", \2, \3);', s)
# Pipelines go to the pass as they are (26.2 compiles them itself).
s = re.sub(r'pass\.setPipeline\(RenderSystem\.getCompiledPipeline\((\w+)\)\)', r'pass.setPipeline(\1)', s)
# The quads' index buffer is fetched at the length the frame needs, before its pass, and kept for its draws.
s = s.replace('''	private GpuBuffer bandMask;
''', '''	private GpuBuffer bandMask;
	/** The quads' index buffer for this frame's draws (long enough for the longest, fetched before the pass). */
	private GpuBuffer quadIndices;
''', 1)
n0 = s.count('indices.requestIndexCount(')
s = re.sub(r'indices\.requestIndexCount\(([^;]+)\);', r'quadIndices = indices.getBuffer(\1);', s)
s = s.replace('pass.setIndexBuffer(indices.getBuffer(), indices.type());', 'pass.setIndexBuffer(quadIndices, indices.type());')
if n0 != 1 or 'private GpuBuffer quadIndices;' not in s:
    raise SystemExit('FarRenderer: index buffer edits')
for bad in ('renderpearl', 'COMBINED_IMAGE_SAMPLER', 'getCompiledPipeline', 'requestIndexCount', 'indices.getBuffer()'):
    if bad in s:
        raise SystemExit('FarRenderer still has ' + bad)
open(fr, 'w', encoding='utf-8', newline='\n').write(s)

# ---- No far view of vanilla worlds (VanillaSource) in this build.
edit(os.path.join(J, 'source', 'FarSources.java'), [
    ('''		if (w.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator noise) {
			return new Found(new VanillaSource(w, noise), "minecraft");
		}
		return null;''', '''		// (Vanilla worlds aren't drawn in this build: its far view of them reads 26.3's material system.)
		return null;'''),
    ('''		return offered(w) != null || w.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator;''', '''		return offered(w) != null;'''),
    ('''import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
''', ''),
    ('''	public static final boolean VANILLA = true;''', '''	public static final boolean VANILLA = false;'''),
])
edit(os.path.join(J, 'FarView.java'), [
    ('''import net.sprezmods.farview.source.VanillaSource;
''', ''),
    ('''		if (found.source() instanceof VanillaSource v && Boolean.getBoolean("sprezfarview.vanillaCheck")) {
			var at = Minecraft.getInstance().player.blockPosition();
			v.check(w, (net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator) w.getChunkSource().getGenerator(), at.getX(), at.getZ());
		}
''', ''),
    ('''(source instanceof EditedSource e ? e.inner : source) instanceof VanillaSource ? "; " + VanillaSource.timing() : "");''', '''"");'''),
])
edit(os.path.join(J, 'source', 'EditedChunks.java'), [('boolean exactTrees = !(s.inner instanceof VanillaSource);', 'boolean exactTrees = true;')])
for f in (os.path.join('source', 'VanillaSource.java'), os.path.join('source', 'VanillaTrees.java'), os.path.join('mixin', 'MaterialRuleContextAccessor.java')):
    os.remove(os.path.join(J, f))
# Its accessor goes from the mixins both sides load: the list with it, if it was the only one.
mx = os.path.join(root, 'main', 'resources', 'sprezfarview.mixins.json')
alone = '''  "mixins": [
    "MaterialRuleContextAccessor"
  ],
'''
if alone in open(mx, encoding='utf-8').read():
    edit(mx, [(alone, '')])
else:
    edit(mx, [(''',
    "MaterialRuleContextAccessor"
''', '''
''')])

# ---- Shaders: 26.2's compiler is plain OpenGL GLSL (26.3 compiles Vulkan GLSL to SPIR-V): imports
# are #moj_import, the vertex and instance are gl_VertexID and gl_InstanceID.
S = os.path.join(root, 'main', 'resources', 'assets', 'sprezfarview', 'shaders')
for d in ('core', 'include'):
    for f in os.listdir(os.path.join(S, d)):
        p = os.path.join(S, d, f)
        t = open(p, encoding='utf-8').read()
        t2 = t.replace('#include <', '#moj_import <').replace('gl_VertexIndex', 'gl_VertexID').replace('gl_InstanceIndex', 'gl_InstanceID')
        if t2 != t:
            open(p, 'w', encoding='utf-8', newline='\n').write(t2)

# ---- The frame's pass: 26.2's addMainPass takes the level's render state and the profiler, and
# NeoForge's 26.2 draws with an addMainPass of its own (a model-view matrix more): this branch's
# mixin, whole.
MIXIN = os.path.join('net', 'sprezmods', 'farview', 'mixin', 'LevelRendererFarViewMixin.java')
ours = subprocess.run(['git', 'show', 'HEAD:farview/src/main/java/' + MIXIN.replace(os.sep, '/')], capture_output=True, check=True).stdout
with open(os.path.join(root, 'main', 'java', MIXIN), 'wb') as f:
    f.write(ours)

print('ported')
