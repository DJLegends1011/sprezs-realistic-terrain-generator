#ifndef TERRAINTOOL_FARVIEW_GLSL
#define TERRAINTOOL_FARVIEW_GLSL

// What the far view's shaders share (net.sprezmods.farview.FarRenderer).
//
// A level is a window of N by N samples (Grid.x) on its own grid, the samples spacing apart, in
// tiles of T by T (Grid.z), 8 by 8 tiles. Each tile has a slot of its own in the buffers, the
// slot its tile coordinates name modulo 8 (so as the window moves only the tiles it gains are
// sampled anew), and a bit that says whether the slot holds that tile yet.

#moj_import <sprezfarview:farinfo.glsl>

// Each sample: its ground's height; the crowns' height over it; its ground's tint (or colour); the
// crowns over it (colour, and how much of it they cover) or for water the water's colour; and its
// ground's sprite, water depth and flags. Level by level, slot by slot, row by row.
uniform samplerBuffer FarHeight;
uniform samplerBuffer FarCrown;
uniform samplerBuffer FarGround;
uniform samplerBuffer FarCanopy;
uniform usamplerBuffer FarSample;

const uint FLAG_WATER = 1u << 24;

int samplesAcross() {
    return int(Grid.x);
}

int levelCount() {
    return int(Grid.y);
}

int tileSize() {
    return int(Grid.z);
}

// Whether a level's slot holds its tile.
bool slotReady(int level, int sx, int sz) {
    int bit = sz * 8 + sx;
    int word = bit < 32 ? Tiles[level].x : Tiles[level].y;
    return ((word >> (bit & 31)) & 1) != 0;
}

// Sample (i, j) of a level's window: its slot, and whether that holds it.
ivec2 slotOf(int level, int i, int j) {
    int t = tileSize();
    return ivec2((Tiles[level].z + i / t) & 7, (Tiles[level].w + j / t) & 7);
}

bool sampleReady(int level, int i, int j) {
    int n = samplesAcross();
    if (i < 0 || j < 0 || i >= n || j >= n) {
        return false;
    }
    ivec2 s = slotOf(level, i, j);
    return slotReady(level, s.x, s.y);
}

int sampleIndex(int level, int i, int j) {
    int t = tileSize();
    ivec2 s = slotOf(level, i, j);
    return ((level * 64 + s.y * 8 + s.x) * t + j % t) * t + i % t;
}

// How much of the trees' crowns the ground takes at p: none where the trees stand as things of
// their own, all past them, easing between.
float crownShare(vec2 p) {
    float r = Chunks.w;
    return r <= 0.0 ? 1.0 : smoothstep(0.8 * r, r, length(p));
}

// A sample's height: its ground, and the crowns over it as much as the ground takes them there.
float heightOf(int level, int i, int j) {
    int k = sampleIndex(level, i, j);
    vec2 p = Window[level].xy + vec2(i, j) * Window[level].z;
    return texelFetch(FarHeight, k).r + texelFetch(FarCrown, k).r * crownShare(p);
}

// A sample's height, or the fallback where it isn't held (or is past the window).
float heightOr(int level, int i, int j, float fallback) {
    return sampleReady(level, i, j) ? heightOf(level, i, j) : fallback;
}

// A level's window coordinates (in samples) of p (x, z less the camera's).
vec2 gridOf(int level, vec2 p) {
    return (p - Window[level].xy) / Window[level].z;
}

// Whether a level draws the quad p is in (all four of its samples held).
bool levelCovers(int level, vec2 p) {
    vec2 g = gridOf(level, p);
    int n = samplesAcross();
    if (g.x < 0.0 || g.y < 0.0 || g.x >= float(n - 1) || g.y >= float(n - 1)) {
        return false;
    }
    ivec2 a = ivec2(floor(g));
    return sampleReady(level, a.x, a.y) && sampleReady(level, a.x + 1, a.y) && sampleReady(level, a.x, a.y + 1) && sampleReady(level, a.x + 1, a.y + 1);
}

// A level's height at p between its samples, if it covers p.
bool heightAt(int level, vec2 p, out float h) {
    if (!levelCovers(level, p)) {
        return false;
    }
    vec2 g = gridOf(level, p);
    ivec2 a = ivec2(floor(g));
    vec2 f = g - vec2(a);
    float h00 = heightOf(level, a.x, a.y), h10 = heightOf(level, a.x + 1, a.y);
    float h01 = heightOf(level, a.x, a.y + 1), h11 = heightOf(level, a.x + 1, a.y + 1);
    h = mix(mix(h00, h10, f.x), mix(h01, h11, f.x), f.y);
    return true;
}

#endif
