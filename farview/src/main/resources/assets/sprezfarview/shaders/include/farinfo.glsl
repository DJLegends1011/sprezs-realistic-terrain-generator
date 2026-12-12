#ifndef TERRAINTOOL_FARINFO_GLSL
#define TERRAINTOOL_FARINFO_GLSL

// The far view's uniforms, which its shaders all share (net.sprezmods.farview.FarRenderer).

// 1 for each chunk round the camera the game draws itself, 0 where it doesn't (yet).
uniform usamplerBuffer FarChunks;

layout(std140) uniform FarInfo {
    // Per level: the window's first sample less the camera (x, z, blocks), and the spacing.
    vec4 Window[8];
    // Per level: the slots' bits (0 to 31, 32 to 63), and the window's first tile modulo 8 (x, z).
    ivec4 Tiles[8];
    // N, the levels, T, the camera's y.
    vec4 Grid;
    // The chunk mask's first chunk less the camera (x, z, blocks), its chunks a side, and how far
    // out the trees stand as things of their own (FarTrees; 0 for none).
    vec4 Chunks;
    // The camera's block (x, z), and where in it the camera is (x, z).
    ivec4 CameraBlock;
    vec4 CameraFraction;
    // Toward the sun (or the moon), and how dark its shadows (0 for none).
    vec4 Sun;
    // The full-detail band's rings (FarRings), finest first: each one's window, its first tile
    // (x, z) and its tiles a side, and where its slots start in FarBandMask.
    ivec4 Rings[7];
    // Each ring's blocks a tile a side, and where it fades out toward its outer edge (from, to:
    // blocks from the camera).
    vec4 RingEdges[7];
    // How many rings, 2 to tint the far view's parts (for its development), and the sea's level.
    ivec4 RingCount;
};

// How far out the game draws its own chunks (blocks), from the chunk mask's size.
float ownChunks() {
    return (0.5 * (Chunks.z - 1.0) - 1.0) * 16.0;
}

// Whether the game draws chunk (x, z less the camera's) itself: 1 it does, 0 it doesn't, 2 it does
// near a chunk it doesn't (its render distance's edge, or chunks still coming as the player flies
// on: FarView.EDGE), where the eye, down through its water, passes under the far view's past it
// (nothing under that: the sky showed through, a pale band): the far view's water (its top a
// little over the game's) is drawn there too, over it.
uint chunkOf(ivec2 chunk, int side) {
    return chunk.x >= 0 && chunk.y >= 0 && chunk.x < side && chunk.y < side ? texelFetch(FarChunks, chunk.y * side + chunk.x).r : 0u;
}

bool drawnChunk(ivec2 chunk, int side) {
    return chunkOf(chunk, side) != 0u;
}

uint gameChunk(vec2 p) {
    int side = int(Chunks.z);
    vec2 q = (p - Chunks.xy) / 16.0;
    ivec2 chunk = ivec2(floor(q));
    uint game = chunkOf(chunk, side);
    if (game == 0u) {
        return 0u;
    }
    // Within half a block of an edge with a chunk the game doesn't draw, the far view draws too:
    // the two overlap there, rather than leave a crack of sky a pixel wide where they meet.
    vec2 f = fract(q) * 16.0;
    if (f.x < 0.5 && !drawnChunk(chunk + ivec2(-1, 0), side) || f.x > 15.5 && !drawnChunk(chunk + ivec2(1, 0), side)
            || f.y < 0.5 && !drawnChunk(chunk + ivec2(0, -1), side) || f.y > 15.5 && !drawnChunk(chunk + ivec2(0, 1), side)) {
        return 0u;
    }
    return game;
}

// (For the far view's development: its band drawn red, its water over the game's at its edge yellow,
// its ground green.)
#define DEBUG_TINT ((RingCount.y & 2) != 0)

#endif
