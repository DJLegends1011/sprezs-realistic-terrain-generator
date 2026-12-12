#ifndef TERRAINTOOL_FARBAND_GLSL
#define TERRAINTOOL_FARBAND_GLSL

#moj_import <sprezfarview:farinfo.glsl>

// For each ring's slots (one ring's after another), how far the tile it holds has faded in: 0 none
// held, 255 wholly (FarRings, FarRenderer).
uniform usamplerBuffer FarBandMask;

int floorModulo(int a, int n) {
    return a - n * int(floor(float(a) / float(n)));
}

int floorDivide(int a, int n) {
    return (a >= 0 ? a : a - n + 1) / n;
}

// A threshold for this pixel (0 to 1), from a 4 by 4 Bayer matrix: where two of the far view's
// parts blend, each pixel draws one or the other, as much of each as its share (each part's own
// shader asks the same).
// (Given gl_FragCoord.xy: the vertex shaders that include this have none.)
float dither(vec2 fragCoord) {
    ivec2 q = ivec2(fragCoord) & 3;
    int a = q.x ^ q.y;
    int m = (a & 1) * 8 + (q.y & 1) * 4 + (a & 2) + (q.y >> 1);
    return (float(m) + 0.5) / 16.0;
}

// How much ring r draws at p (x, z less the camera's): its tile there as far as it has faded in,
// less toward its outer edge.
float ringCover(int r, vec2 p) {
    float d = length(p);
    vec4 edges = RingEdges[r];
    if (d >= edges.z) {
        return 0.0;
    }
    ivec4 ring = Rings[r];
    ivec2 block = CameraBlock.xy + ivec2(floor(p + CameraFraction.xy));
    int tb = int(edges.x);
    ivec2 tile = ivec2(floorDivide(block.x, tb), floorDivide(block.y, tb));
    int side = ring.z;
    if (tile.x < ring.x || tile.y < ring.y || tile.x >= ring.x + side || tile.y >= ring.y + side) {
        return 0.0;
    }
    float held = float(texelFetch(FarBandMask, ring.w + floorModulo(tile.y, side) * side + floorModulo(tile.x, side)).r) / 255.0;
    return held * clamp((edges.z - d) / max(1.0, edges.z - edges.y), 0.0, 1.0);
}

// The most any ring finer than below draws at p: where a pixel's threshold is under it, a finer
// ring draws there, and coarser rings, the levels and their trees keep out.
float bandCover(int below, vec2 p) {
    float most = 0.0;
    for (int r = 0; r < min(below, RingCount.x); r++) {
        most = max(most, ringCover(r, p));
        if (most >= 1.0) {
            break;
        }
    }
    return most;
}

#endif
