#version 330
#extension GL_ARB_separate_shader_objects : require

#moj_import <minecraft:fog.glsl>
#moj_import <sprezfarview:farband.glsl>

layout(location = 0) in float sphericalDistance;
layout(location = 1) in float cylindricalDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) flat in vec2 treeFoot;

layout(location = 0) out vec4 fragColor;

void main() {
    if (bandCover(7, treeFoot) > dither(gl_FragCoord.xy)) {
        discard;
    }
    fragColor = apply_fog(vertexColor, sphericalDistance, cylindricalDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
