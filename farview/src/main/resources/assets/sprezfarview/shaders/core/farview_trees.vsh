#version 330
#extension GL_ARB_separate_shader_objects : require

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>
#moj_import <sprezfarview:farinfo.glsl>
#moj_import <sprezfarview:farband.glsl>

// The far view's trees (net.sprezmods.farview.FarTrees): each tree a few boxes, as a
// tree is made of blocks: a trunk, and its crown in one to three boxes by its form (a conifer
// narrowing upward in three, a broadleaf in two, a palm's flat on top). Each square of trees has
// its slot; a draw a square, its vertices from the slot's first (each tree QUADS_FULL quads, or
// one box from afar), four a quad. Nearer than the game's own chunks reach, the game's own trees
// stand, and these aren't drawn; toward the far edge they shrink away into the far view's canopy.

uniform samplerBuffer FarTreeGeometry;
uniform samplerBuffer FarTreeColors;
uniform samplerBuffer FarTreeTiles;
uniform sampler2D Sampler2;

layout(location = 0) out float sphericalDistance;
layout(location = 1) out float cylindricalDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) flat out vec2 treeFoot;

const int CAPACITY = 2048;
const int QUADS_FULL = 20;

// The five faces of a box (east, west, south, north, top), four corners each: which of the box's
// least (0) or most (1) x, y and z each takes (bits 0, 1 and 2).
const int FACES[20] = int[](
    1, 3, 7, 5,
    0, 4, 6, 2,
    4, 5, 7, 6,
    0, 2, 3, 1,
    2, 6, 7, 3
);

void hide() {
    gl_Position = vec4(0.0, 0.0, -2.0, 1.0);
    sphericalDistance = 0.0;
    cylindricalDistance = 0.0;
    vertexColor = vec4(0.0);
    treeFoot = vec2(0.0);
}

// A number from 0 to 1 for a tree (by the block it stands on), the same each frame.
float hash(ivec2 b) {
    uint h = uint(b.x) * 0x8DA6B343u ^ uint(b.y) * 0xD8163841u;
    h ^= h >> 13;
    h *= 0x5BD1E995u;
    h ^= h >> 15;
    return float(h & 0xFFFFu) / 65535.0;
}

// Box b of a tree of a form (+ 8 if dead), its height, crown base and crown radius: its least and
// most corners (from its foot), and whether it is wood. False past its last box.
bool treeBox(int form, bool simple, int b, float h, float base, float radius, out vec3 lo, out vec3 hi, out bool wood) {
    bool dead = form >= 8;
    form &= 7;
    float crown = max(h - base, 1.0);
    float trunk = h > 18.0 ? 1.0 : 0.5;
    wood = false;
    if (dead || form == 2) {
        // Standing dead, or a cactus: a trunk alone (a dead one thinner).
        wood = true;
        if (b > 0) {
            return false;
        }
        if (dead) {
            trunk = 0.35;
        }
        lo = vec3(-trunk, -2.0, -trunk);
        hi = vec3(trunk, h, trunk);
        return true;
    }
    if (simple) {
        // From afar: the crown alone.
        if (b > 0) {
            return false;
        }
        float r = form == 1 ? 0.7 * radius : radius;
        float bottom = form == 3 ? h - max(1.5, 0.2 * h) : base;
        lo = vec3(-r, bottom, -r);
        hi = vec3(r, h, r);
        return true;
    }
    if (b == 0) {
        wood = true;
        float top = form == 3 ? h : base + 0.3 * crown;
        lo = vec3(-trunk, -2.0, -trunk);
        hi = vec3(trunk, top, trunk);
        return true;
    }
    float r, y0, y1;
    if (form == 1) {
        // A conifer: three boxes, narrowing upward.
        if (b == 1) {
            r = radius; y0 = base; y1 = base + 0.45 * crown;
        } else if (b == 2) {
            r = 0.65 * radius; y0 = base + 0.35 * crown; y1 = base + 0.75 * crown;
        } else if (b == 3) {
            r = 0.3 * radius + 0.5; y0 = base + 0.65 * crown; y1 = h;
        } else {
            return false;
        }
    } else if (form == 3) {
        // A palm: its fronds, flat on top.
        if (b != 1) {
            return false;
        }
        r = radius; y0 = h - max(1.5, 0.15 * h); y1 = h;
    } else {
        // A broadleaf (or a mangrove): a wide crown, a narrower top.
        if (b == 1) {
            r = radius; y0 = base; y1 = base + 0.7 * crown;
        } else if (b == 2) {
            r = 0.65 * radius; y0 = base + 0.5 * crown; y1 = h;
        } else {
            return false;
        }
    }
    lo = vec3(-r, y0, -r);
    hi = vec3(r, y1, r);
    return true;
}

void main() {
    int perSlot = CAPACITY * QUADS_FULL * 4;
    int slot = gl_VertexID / perSlot;
    int local = gl_VertexID - slot * perSlot;
    // The slot's square: its corner less the camera (x, z), and quads a tree (0 if not drawn).
    vec4 tile = texelFetch(FarTreeTiles, slot);
    int quads = int(tile.z);
    if (quads <= 0) {
        hide();
        return;
    }
    int tree = local / (quads * 4);
    int quad = (local / 4) % quads;
    int corner = local % 4;
    int at = slot * CAPACITY + tree;
    vec4 g0 = texelFetch(FarTreeGeometry, 2 * at);
    vec4 g1 = texelFetch(FarTreeGeometry, 2 * at + 1);
    vec2 foot = tile.xy + g0.xz;

    // Where the game draws its own chunks, its own trees stand; in the full-detail band, the band's
    // (where it blends in, as much of each).
    if (gameChunk(foot) != 0u || bandCover(7, foot) >= 1.0) {
        hide();
        return;
    }
    // Toward the far edge, smaller, until the far view's canopy takes over.
    float grow = 1.0 - smoothstep(0.8 * Chunks.w, Chunks.w, length(foot));
    vec3 lo, hi;
    bool wood;
    if (grow <= 0.0 || !treeBox(int(g1.z), quads <= 5, quad / 5, g0.w * grow, g1.x * grow, max(g1.y, 0.5) * grow, lo, hi, wood)) {
        hide();
        return;
    }
    int face = quad % 5;
    int bits = FACES[face * 4 + corner];
    vec3 offset = mix(lo, hi, vec3(bits & 1, (bits >> 1) & 1, (bits >> 2) & 1));
    // Each tree turned its own way: crowns in rows of boxes square to the world read as blocks.
    ivec2 block = CameraBlock.xy + ivec2(floor(foot + CameraFraction.xy));
    float turn = 1.5707963 * hash(block + ivec2(7919, 104729));
    float c = cos(turn), s = sin(turn);
    offset.xz = vec2(c * offset.x - s * offset.z, s * offset.x + c * offset.z);
    vec3 pos = vec3(foot.x, g0.y - Grid.w, foot.y) + offset;

    // The game's shading of a face by which way it faces (as turned), its sky light, and a little
    // of each tree's own; a crown's sides darker toward its underside, in its own shade.
    vec2 facing = face == 0 ? vec2(1.0, 0.0) : face == 1 ? vec2(-1.0, 0.0) : face == 2 ? vec2(0.0, 1.0) : vec2(0.0, -1.0);
    facing = vec2(c * facing.x - s * facing.y, s * facing.x + c * facing.y);
    float shade = face == 4 ? 1.0 : 0.6 * facing.x * facing.x + 0.8 * facing.y * facing.y;
    if (!wood && face != 4) {
        shade *= (bits & 2) != 0 ? 1.05 : 0.6;
    }
    vec4 color = texelFetch(FarTreeColors, 2 * at + (wood ? 1 : 0));
    vec3 sky = sample_lightmap(Sampler2, ivec2(0, 240)).rgb;
    vertexColor = vec4(color.rgb * shade * sky * (0.9 + 0.2 * hash(block)), 1.0);

    treeFoot = foot;
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    sphericalDistance = fog_spherical_distance(pos);
    cylindricalDistance = fog_cylindrical_distance(pos);
}
