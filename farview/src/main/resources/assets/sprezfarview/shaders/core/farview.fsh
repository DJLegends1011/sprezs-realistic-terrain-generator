#version 330
#extension GL_ARB_separate_shader_objects : require

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:sample_lightmap.glsl>
#moj_import <sprezfarview:farview.glsl>
#moj_import <sprezfarview:farband.glsl>

layout(location = 0) in float sphericalDistance;
layout(location = 1) in float cylindricalDistance;
layout(location = 2) in vec3 vertexLight;
layout(location = 3) in vec2 horizontal;
layout(location = 4) flat in int level;
layout(location = 5) in vec3 relative;
layout(location = 6) in vec3 vertexNormal;
layout(location = 7) in float worldY;

layout(location = 0) out vec4 fragColor;

// The block atlas, and where each sprite the far view uses lies in it (u0, v0, u1, v1).
uniform sampler2D Sampler0;
uniform samplerBuffer FarSprites;
// Each sample's rock (its sprite), which steep ground shows.
uniform usamplerBuffer FarRock;
uniform sampler2D Sampler2;

// A number from 0 to 1 for a block, the same each frame.
float hash(ivec2 b, int salt) {
    uint h = uint(b.x) * 0x8DA6B343u ^ uint(b.y) * 0xD8163841u ^ uint(salt) * 0xCB1AB31Fu;
    h ^= h >> 13;
    h *= 0x5BD1E995u;
    h ^= h >> 15;
    return float(h & 0xFFFFu) / 65535.0;
}

// Water as the game draws it: its texture (its colour, under the biome's tint) mostly opaque over
// the floor, which the water over it darkens (the sky's light a level less a block down). Far out,
// past the full-detail band, the sky in it too, the lower it's seen.
vec3 water(vec3 floorColor, vec3 waterColor, float depth, vec3 light) {
    vec3 floorLight = sample_lightmap(Sampler2, ivec2(0, int(clamp(15.0 - depth, 0.0, 15.0)) * 16)).rgb;
    return mix(floorColor * floorLight, waterColor * light, 0.71);
}

void main() {
    // The block this is on, and how fast that changes across the screen (for the texture's mip
    // level, and how many blocks a pixel spans: before any fragment is discarded, which leaves
    // its neighbours' derivatives undefined).
    vec2 within = horizontal + CameraFraction.xy;
    vec2 withinDx = dFdx(within), withinDy = dFdy(within);
    float yDx = dFdx(worldY), yDy = dFdy(worldY);

    // Where the level inside draws, this one doesn't; nor where the game draws its own chunks, nor
    // the full-detail band (blending in as it fades in, and at its outer edge).
    if (level > 0 && levelCovers(level - 1, horizontal) || bandCover(7, horizontal) > dither(gl_FragCoord.xy)) {
        discard;
    }
    uint game = gameChunk(horizontal);
    if (game == 1u) {
        discard;
    }

    // The sky in water: little seen from above, most seen low across it.
    float facing = clamp(-normalize(relative).y, 0.0, 1.0);
    float reflected = 0.02 + 0.98 * pow(1.0 - facing, 5.0);

    // Each cell of the ground takes after one sample: the nearest to the cell's middle, nudged a
    // little at random a cell, so the ground changes kind at cell edges, unevenly, as blocks do.
    // A cell is a block up close and, farther, as many blocks as a pixel spans (two, four,
    // eight...): crisp at every distance (a kind blended over a sample's square would read as a
    // blur), and no cell smaller than a pixel to sparkle as the view moves.
    int n = samplesAcross();
    vec2 g = gridOf(level, horizontal);
    ivec2 quad = clamp(ivec2(floor(g)), ivec2(0), ivec2(n - 2));
    float span = sqrt(length(withinDx) * length(withinDy));
    int shift = clamp(int(ceil(log2(max(span, 1.0)))), 0, 10);
    float cell = float(1 << shift);
    ivec2 block = CameraBlock.xy + ivec2(floor(within));
    ivec2 id = block >> shift;
    vec2 middle = vec2(id << shift) - vec2(CameraBlock.xy) - CameraFraction.xy + 0.5 * cell;
    vec2 jittered = gridOf(level, middle) + (vec2(hash(id, 1 + shift), hash(id, 2 + shift)) - 0.5) * 0.9;
    ivec2 s = clamp(ivec2(floor(jittered + 0.5)), quad, quad + 1);
    int at = sampleIndex(level, s.x, s.y);
    uint info = texelFetch(FarSample, at).r;

    // Its sprite's own texels (a block to a repeat, the atlas's mips averaging them from afar)
    // under its tint, and the crowns over it: a cell is leaves or not, as many as they cover,
    // each its own shade. Steep ground is the sample's rock instead, bare (its top's grass would
    // run down a cliff in streaks a sample wide, and the water at its foot up it), its texels
    // laid from the side it faces.
    vec4 rect = texelFetch(FarSprites, int(info & 0xFFFFu));
    vec2 size = rect.zw - rect.xy;
    vec3 ground = textureGrad(Sampler0, rect.xy + fract(within) * size, withinDx * size, withinDy * size).rgb * texelFetch(FarGround, at).rgb;
    vec3 facing3 = normalize(vertexNormal);
    float steep = smoothstep(0.75, 0.45, facing3.y);
    if (steep > 0.0) {
        vec4 rockRect = texelFetch(FarSprites, int(texelFetch(FarRock, at).r & 0xFFFFu));
        vec2 rockSize = rockRect.zw - rockRect.xy;
        float alongX = abs(facing3.x) / (abs(facing3.x) + abs(facing3.z) + 0.0001);
        vec2 acrossX = vec2(within.y, -worldY), acrossZ = vec2(within.x, -worldY);
        vec3 rockColor = textureGrad(Sampler0, rockRect.xy + fract(acrossX) * rockSize, vec2(withinDx.y, -yDx) * rockSize, vec2(withinDy.y, -yDy) * rockSize).rgb * alongX
                + textureGrad(Sampler0, rockRect.xy + fract(acrossZ) * rockSize, vec2(withinDx.x, -yDx) * rockSize, vec2(withinDy.x, -yDy) * rockSize).rgb * (1.0 - alongX);
        ground = mix(ground, rockColor, steep);
        if (steep > 0.5) {
            // Not water on a cliff (the sample at its foot is).
            info &= ~FLAG_WATER;
        }
    }
    vec4 canopy = texelFetch(FarCanopy, at);
    // (None near: the trees stand there as things of their own.)
    float leaves = hash(id, 3 + shift) < canopy.a * crownShare(horizontal) ? 1.0 : 0.0;
    vec3 color;
    if (game == 2u && ((info & FLAG_WATER) == 0u || facing3.y < 0.999)) {
        // At the game's edge, only its water's flat top.
        discard;
    }
    if ((info & FLAG_WATER) != 0u) {
        color = water(ground, canopy.rgb, float((info >> 16) & 0xFFu), vertexLight);
        color = mix(color, FogColor.rgb, reflected * 0.65 * smoothstep(1024.0, 2048.0, length(horizontal)));
    } else {
        color = mix(ground, canopy.rgb * (0.85 + 0.3 * hash(id, 4 + shift)), leaves) * vertexLight;
    }
    if (DEBUG_TINT) { color = mix(color, vec3(0.0, 1.0, 0.0), 0.6); }
    vec4 lit = vec4(color, 1.0);
    fragColor = apply_fog(lit, sphericalDistance, cylindricalDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
