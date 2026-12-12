#version 330
#extension GL_ARB_separate_shader_objects : require

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>
#moj_import <sprezfarview:farview.glsl>

// The far view (net.sprezmods.farview.FarRenderer): one mesh of every level's window,
// each vertex a sample read from the texel buffers by its index. Quads, four vertices each, level
// by level, tile by tile of the window (each tile's cells row by row, a draw a tile: those out of
// view or covered by finer ground aren't drawn); a quad whose samples aren't all held yet isn't
// drawn (the level outside shows there instead). Near the window's edge its heights ease into the next level's, so the two
// meet without a crack. The light is the game's: its face shading by the slope, the lightmap's
// sky light, the dark of hollows, and the sun's shadows.

uniform sampler2D Sampler2;

layout(location = 0) out float sphericalDistance;
layout(location = 1) out float cylindricalDistance;
layout(location = 2) out vec3 vertexLight;
layout(location = 3) out vec2 horizontal;
layout(location = 4) flat out int level;
layout(location = 5) out vec3 relative;
layout(location = 6) out vec3 vertexNormal;
layout(location = 7) out float worldY;

// The quad's corners: (0, 0), (0, 1), (1, 1), (1, 0).
const int CORNER_X = 0xC;
const int CORNER_Z = 0x6;

void hide() {
    gl_Position = vec4(0.0, 0.0, -2.0, 1.0);
    sphericalDistance = 0.0;
    cylindricalDistance = 0.0;
    vertexLight = vec3(0.0);
    horizontal = vec2(0.0);
    relative = vec3(0.0);
    vertexNormal = vec3(0.0, 1.0, 0.0);
    worldY = 0.0;
}

void main() {
    int n = samplesAcross(), t = tileSize(), tiles = n / t;
    int quad = gl_VertexID / 4;
    int corner = gl_VertexID % 4;
    int tile = quad / (t * t), cell = quad % (t * t);
    level = tile / (tiles * tiles);
    int qi = (tile % tiles) * t + cell % t, qj = (tile / tiles % tiles) * t + cell / t;
    if (qi >= n - 1 || qj >= n - 1 || !(sampleReady(level, qi, qj) && sampleReady(level, qi + 1, qj) && sampleReady(level, qi, qj + 1) && sampleReady(level, qi + 1, qj + 1))) {
        hide();
        return;
    }
    int i = qi + ((CORNER_X >> corner) & 1);
    int j = qj + ((CORNER_Z >> corner) & 1);

    float spacing = Window[level].z;
    vec2 p = Window[level].xy + vec2(i, j) * spacing;
    float h = heightOf(level, i, j);
    float hl = heightOr(level, i - 1, j, h), hr = heightOr(level, i + 1, j, h);
    float hd = heightOr(level, i, j - 1, h), hu = heightOr(level, i, j + 1, h);

    // Toward the window's edge, the next level out's ground.
    if (level + 1 < levelCount()) {
        float edge = min(min(float(i), float(n - 1 - i)), min(float(j), float(n - 1 - j))) / (0.5 * float(n - 1));
        float t = clamp((0.3 - edge) / 0.25, 0.0, 1.0);
        float outer;
        if (t > 0.0 && heightAt(level + 1, p, outer)) {
            h = mix(h, outer, t);
        }
    }

    // The game's shading of a face by which way it faces (top 1, north and south 0.8, east and
    // west 0.6), for the slope's normal; then the hollows darker, by how far the samples round
    // stand over this one.
    vec3 normal = normalize(vec3((hl - hr) / (2.0 * spacing), 1.0, (hd - hu) / (2.0 * spacing)));
    float face = min(1.0, normal.x * normal.x * 0.6 + normal.z * normal.z * 0.8 + normal.y * normal.y);
    float hollow = 0.25 * (hl + hr + hd + hu) - h;
    float occlusion = 1.0 - 0.35 * clamp(hollow / (spacing * 0.75), 0.0, 1.0);
    // The sun's shadow: toward the sun, a sample at a time, twice as far each step (this level's
    // samples, as far as its window goes), does the ground rise over the line to it? Fading in
    // past the game's own chunks, which have none.
    float lit = 1.0;
    float strength = Sun.w * smoothstep(ownChunks(), ownChunks() + 384.0, length(p));
    float across = length(Sun.xz);
    if (strength > 0.0 && Sun.y > 0.02 && across > 0.01) {
        vec2 toward = Sun.xz / across;
        float rise = Sun.y / across, t = 1.5 * spacing, shade = 0.0;
        for (int k = 0; k < 6; k++) {
            ivec2 s = ivec2(floor(gridOf(level, p + toward * t) + 0.5));
            if (!sampleReady(level, s.x, s.y)) {
                break;
            }
            float over = heightOf(level, s.x, s.y) - (h + rise * t);
            shade = max(shade, clamp(over / (0.1 * t + spacing), 0.0, 1.0));
            t *= 2.0;
        }
        lit = 1.0 - strength * shade;
    }
    vec3 sky = sample_lightmap(Sampler2, ivec2(0, 240)).rgb;
    vertexLight = sky * face * occlusion * lit;

    vec3 pos = vec3(p.x, h - Grid.w, p.y);
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    sphericalDistance = fog_spherical_distance(pos);
    cylindricalDistance = fog_cylindrical_distance(pos);
    horizontal = p;
    relative = pos;
    vertexNormal = normal;
    worldY = h;
}
