#version 330
#extension GL_ARB_separate_shader_objects : require

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:sample_lightmap.glsl>
#moj_import <sprezfarview:farinfo.glsl>
#moj_import <sprezfarview:farband.glsl>

layout(location = 0) in float sphericalDistance;
layout(location = 1) in float cylindricalDistance;
layout(location = 2) in vec3 vertexLight;
layout(location = 3) in vec2 horizontal;
layout(location = 4) in vec2 along;
layout(location = 5) flat in vec4 spriteRect;
layout(location = 6) flat in vec4 tint;
layout(location = 7) flat in int slotOf;
layout(location = 9) flat in float scaleOf;
layout(location = 10) flat in int ringOf;
layout(location = 8) in vec3 relative;

layout(location = 0) out vec4 fragColor;

uniform sampler2D Sampler0;
uniform sampler2D Sampler2;
// Per slot, its tile's columns (z then x) under water: the floor's colour (RGB565) and the water's
// depth over it (8 bits, from bit 16).
uniform usamplerBuffer BandWater;

void main() {
    // The texture's mip level from how fast it changes across the screen, before any fragment is
    // discarded.
    vec2 size = spriteRect.zw - spriteRect.xy;
    vec2 dx = dFdx(along) * size, dy = dFdy(along) * size;
    // Texels a pixel (a block's sprite is 16 a side).
    float texels = max(length(dFdx(along)), length(dFdy(along))) * 16.0;

    // Where the game draws its own chunks, they stand instead (but for the water at their edge).
    uint game = gameChunk(horizontal);
    if (game == 1u || game == 2u && tint.a == 0.0) {
        discard;
    }
    // As far as its tile has faded in, and toward its outer edge less; where a finer ring draws, not.
    float t = dither(gl_FragCoord.xy);
    if (ringCover(ringOf, horizontal) <= t || bandCover(ringOf, horizontal) > t) {
        discard;
    }

    vec4 texel = textureGrad(Sampler0, spriteRect.xy + fract(along) * size, dx, dy);
    vec3 color;
    if (tint.a > 0.0) {
        // Water as the game draws it: its texture (its colour, under the biome's tint) mostly
        // opaque over the floor, which the water over it darkens (the sky's light a level less a
        // block down).
        ivec2 column = clamp(ivec2(floor(along / scaleOf)), ivec2(0), ivec2(63));
        uint under = texelFetch(BandWater, slotOf * 4096 + column.y * 64 + column.x).r;
        vec3 floorColor = vec3(float((under >> 11) & 31u) / 31.0, float((under >> 5) & 63u) / 63.0, float(under & 31u) / 31.0);
        float depth = float((under >> 16) & 0xFFu);
        vec3 floorLight = sample_lightmap(Sampler2, ivec2(0, int(clamp(15.0 - depth, 0.0, 15.0)) * 16)).rgb;
        color = mix(floorColor * floorLight, tint.rgb * vertexLight, 0.71);
    } else {
        // Leaves (and glass, bars...) as the game's fast leaves: their gaps dark, of their colour
        // (the sprite's smallest mip, its average); from afar, where a texel is less than a pixel
        // and the mipmaps' alpha is between, as much of each as it covers (cut at a half, distant
        // forests went dark and speckled).
        vec3 gap = textureLod(Sampler0, spriteRect.xy + 0.5 * size, 4.0).rgb * 0.4;
        float cover = mix(step(0.5, texel.a), texel.a, smoothstep(1.0, 2.0, texels));
        color = mix(gap, texel.rgb, cover) * tint.rgb * vertexLight;
    }
    if (DEBUG_TINT) { color = mix(color, game == 2u ? vec3(1.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0), 0.6); }
    fragColor = apply_fog(vec4(color, 1.0), sphericalDistance, cylindricalDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
