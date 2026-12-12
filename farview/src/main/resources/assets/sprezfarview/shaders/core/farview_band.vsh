#version 330
#extension GL_ARB_separate_shader_objects : require

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>
#moj_import <sprezfarview:farinfo.glsl>

// The full-detail band (net.sprezmods.farview.FarBand): the ground past the game's own
// chunks block by block, its faces four ints each in BandFaces, a draw a tile, four vertices a
// face. A face's corner is its least x, y, z within its tile; a top or bottom spans x and z, a
// north or south face x and y, a west or east face z and y.

uniform usamplerBuffer BandFaces;
// Each slot's tile: its corner less the camera (x, z), its blocks a column and its ring.
uniform samplerBuffer BandTiles;
uniform samplerBuffer FarSprites;
uniform sampler2D Sampler2;

layout(location = 0) out float sphericalDistance;
layout(location = 1) out float cylindricalDistance;
layout(location = 2) out vec3 vertexLight;
layout(location = 3) out vec2 horizontal;
layout(location = 4) out vec2 along;
layout(location = 5) flat out vec4 spriteRect;
layout(location = 6) flat out vec4 tint;
layout(location = 7) flat out int slotOf;
layout(location = 9) flat out float scaleOf;
layout(location = 10) flat out int ringOf;
layout(location = 8) out vec3 relative;

const int UP = 0, DOWN = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;

vec3 rgb(uint c) {
    return vec3(float((c >> 16) & 0xFFu), float((c >> 8) & 0xFFu), float(c & 0xFFu)) / 255.0;
}

void main() {
    int face = gl_VertexID / 4;
    int corner = gl_VertexID % 4;
    uvec4 q = texelFetch(BandFaces, face);
    int x = int(q.x & 63u), z = int((q.x >> 6) & 63u), dir = int((q.x >> 12) & 7u), flags = int((q.x >> 15) & 7u), slot = int(q.x >> 18);
    int y = int(q.y & 4095u) - 64, w = int((q.y >> 12) & 511u), h = int(q.y >> 21);

    // The corner's place across the face (u along its width, v along its height), counterclockwise
    // seen from the side it faces (the other side culled).
    float u = corner == 1 || corner == 2 ? 1.0 : 0.0;
    float v = corner >= 2 ? 1.0 : 0.0;
    if (dir == UP || dir == NORTH || dir == EAST) {
        float t = u;
        u = v;
        v = t;
    }
    // A coarser ring's columns are 2, 4... blocks wide (its scale): across in its steps, up in blocks.
    vec4 tileInfo = texelFetch(BandTiles, slot);
    float scale = max(tileInfo.z, 1.0);
    vec3 at;
    float shade;
    if (dir == UP || dir == DOWN) {
        at = vec3((x + u * w) * scale, y, (z + v * h) * scale);
        along = vec2(at.x, at.z);
        shade = dir == UP ? 1.0 : 0.5;
    } else if (dir == NORTH || dir == SOUTH) {
        at = vec3((x + u * w) * scale, y + v * h, (z + (dir == SOUTH ? 1 : 0)) * scale);
        along = vec2(at.x, -at.y);
        shade = 0.8;
    } else {
        at = vec3((x + (dir == EAST ? 1 : 0)) * scale, y + v * h, (z + u * w) * scale);
        along = vec2(at.z, -at.y);
        shade = 0.6;
    }
    scaleOf = scale;
    ringOf = int(tileInfo.w);
    vec2 tile = tileInfo.xy;
    vec3 pos = vec3(tile.x + at.x, at.y - Grid.w, tile.y + at.z);

    spriteRect = texelFetch(FarSprites, int(q.z & 0xFFFFu));
    // The tint (water's colour), and 1 for water.
    tint = vec4(rgb(q.w), (flags & 1) != 0 ? 1.0 : 0.0);
    slotOf = slot;

    // The game's shading of a face by which way it faces, under the sky's light.
    vec3 sky = sample_lightmap(Sampler2, ivec2(0, 240)).rgb;
    vertexLight = sky * shade;

    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    sphericalDistance = fog_spherical_distance(pos);
    cylindricalDistance = fog_cylindrical_distance(pos);
    horizontal = pos.xz;
    relative = pos;
}
