#version 330
#extension GL_ARB_separate_shader_objects : require

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:sample_lightmap.glsl>
#moj_import <sprezfarview:farview.glsl>

layout(location = 0) in float sphericalDistance;
layout(location = 1) in float cylindricalDistance;
layout(location = 2) in vec2 horizontal;

layout(location = 0) out vec4 fragColor;

uniform sampler2D Sampler0;
uniform samplerBuffer FarSprites;
uniform sampler2D Sampler2;

void main() {
    // Only past the game's chunks (under them their own floor stands), and only under the far
    // view's water: the innermost level's nearest sample (where it holds one) is water.
    if (gameChunk(horizontal) != 0u) {
        discard;
    }
    ivec2 s = ivec2(floor(gridOf(0, horizontal) + 0.5));
    if (!sampleReady(0, s.x, s.y)) {
        discard;
    }
    int at = sampleIndex(0, s.x, s.y);
    uint info = texelFetch(FarSample, at).r;
    if ((info & FLAG_WATER) == 0u) {
        discard;
    }
    // Its floor as the level has it (its sprite's average under its tint), in the light a block
    // down the water's depth gets.
    vec4 rect = texelFetch(FarSprites, int(info & 0xFFFFu));
    vec3 ground = textureLod(Sampler0, 0.5 * (rect.xy + rect.zw), 4.0).rgb * texelFetch(FarGround, at).rgb;
    float depth = float((info >> 16) & 0xFFu);
    vec3 light = sample_lightmap(Sampler2, ivec2(0, int(clamp(15.0 - depth, 0.0, 15.0)) * 16)).rgb;
    fragColor = apply_fog(vec4(ground * light, 1.0), sphericalDistance, cylindricalDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
