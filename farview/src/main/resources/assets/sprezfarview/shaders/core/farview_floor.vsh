#version 330
#extension GL_ARB_separate_shader_objects : require

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <sprezfarview:farinfo.glsl>

// The floor under the far view's water (net.sprezmods.farview.FarRenderer): one flat quad, the
// innermost level's window wide, FLOOR_DEPTH under the sea. The far view draws no ground under its
// water (from above none is seen); looking down through the game's water near the edge of its
// chunks, the eye passes under the far view's water past them, and found nothing there but the sky:
// a pale band inside the render distance. It finds this floor instead.

const float FLOOR_DEPTH = 32.0;

layout(location = 0) out float sphericalDistance;
layout(location = 1) out float cylindricalDistance;
layout(location = 2) out vec2 horizontal;

void main() {
    // Its corners.
    int corner = gl_VertexID % 4;
    vec2 c = vec2(corner == 2 || corner == 3 ? 1.0 : -1.0, corner == 1 || corner == 2 ? 1.0 : -1.0);
    vec2 p = Window[0].xy + vec2(0.5 * Grid.x * Window[0].z) + c * (0.5 * Grid.x * Window[0].z);
    vec3 pos = vec3(p.x, float(RingCount.z) - FLOOR_DEPTH - Grid.w, p.y);
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    sphericalDistance = fog_spherical_distance(pos);
    cylindricalDistance = fog_cylindrical_distance(pos);
    horizontal = p;
}
