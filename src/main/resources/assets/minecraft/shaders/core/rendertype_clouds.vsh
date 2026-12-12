#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

const int FLAG_MASK_DIR = 7;
const int FLAG_INSIDE_FACE = 1 << 4;
const int FLAG_USE_TOP_COLOR = 1 << 5;
const int FLAG_EXTRA_Z = 1 << 6;
const int FLAG_EXTRA_X = 1 << 7;

// The last component of the two vec3 members occupies std140 padding in vanilla CloudInfo.
// CloudRenderer still writes the exact same 48-byte layout.
layout(std140) uniform CloudInfo {
    vec4 CloudColor;
    vec4 CloudOffset;
    vec4 CellSize;
};

uniform isamplerBuffer CloudFaces;

out float vertexDistance;
out vec4 vertexColor;

const vec3[] vertices = vec3[](
    vec3(1, 0, 0), vec3(1, 0, 1), vec3(0, 0, 1), vec3(0, 0, 0),
    vec3(0, 1, 0), vec3(0, 1, 1), vec3(1, 1, 1), vec3(1, 1, 0),
    vec3(0, 0, 0), vec3(0, 1, 0), vec3(1, 1, 0), vec3(1, 0, 0),
    vec3(1, 0, 1), vec3(1, 1, 1), vec3(0, 1, 1), vec3(0, 0, 1),
    vec3(0, 0, 1), vec3(0, 1, 1), vec3(0, 1, 0), vec3(0, 0, 0),
    vec3(1, 0, 0), vec3(1, 1, 0), vec3(1, 1, 1), vec3(1, 0, 1)
);

const vec4[] faceColors = vec4[](
    vec4(0.7, 0.7, 0.7, 1.0),
    vec4(1.0, 1.0, 1.0, 1.0),
    vec4(0.8, 0.8, 0.8, 1.0),
    vec4(0.8, 0.8, 0.8, 1.0),
    vec4(0.9, 0.9, 0.9, 1.0),
    vec4(0.9, 0.9, 0.9, 1.0)
);

// Piecewise-smooth colour ramp over s = 0 .. 0.85 with stops at 0, 0.22, 0.45, 0.65, 0.85.
vec3 ramp5(vec3 a, vec3 b, vec3 c, vec3 d, vec3 e, float s) {
    vec3 r = mix(a, b, smoothstep(0.00, 0.22, s));
    r = mix(r, c, smoothstep(0.22, 0.45, s));
    r = mix(r, d, smoothstep(0.45, 0.65, s));
    return mix(r, e, smoothstep(0.65, 0.85, s));
}

void main() {
    int quadVertex = gl_VertexID % 4;
    int index = (gl_VertexID / 4) * 3;

    int cellX = texelFetch(CloudFaces, index).r;
    int cellZ = texelFetch(CloudFaces, index + 1).r;
    int dirAndFlags = texelFetch(CloudFaces, index + 2).r;
    int direction = dirAndFlags & FLAG_MASK_DIR;
    bool isInsideFace = (dirAndFlags & FLAG_INSIDE_FACE) == FLAG_INSIDE_FACE;
    bool useTopColor = (dirAndFlags & FLAG_USE_TOP_COLOR) == FLAG_USE_TOP_COLOR;
    cellX = (cellX << 1) | ((dirAndFlags & FLAG_EXTRA_X) >> 7);
    cellZ = (cellZ << 1) | ((dirAndFlags & FLAG_EXTRA_Z) >> 6);

    vec3 faceVertex = vertices[(direction * 4) + (isInsideFace ? 3 - quadVertex : quadVertex)];
    vec3 pos = (faceVertex * CellSize.xyz) + (vec3(cellX, 0, cellZ) * CellSize.xyz) + CloudOffset.xyz;
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    vertexDistance = fog_spherical_distance(pos);

    vec4 color = (useTopColor ? faceColors[1] : faceColors[direction]) * CloudColor;

    float packedSunDirection = CloudOffset.w;
    float sunSide = packedSunDirection < 0.0 ? -1.0 : 1.0;
    float warmPhase = clamp((abs(packedSunDirection) - 1.0) * 2.0, 0.0, 1.0);
    // CellSize.w carries three packed 8-bit lighting values: sunset/dawn, moonlight, lightning.
    // Every packed integer through 0xFFFFFF is exactly representable by a 32-bit float.
    float packedLighting = max(CellSize.w, 0.0);
    float twilight = mod(packedLighting, 256.0) / 255.0;
    float moonlight = mod(floor(packedLighting / 256.0), 256.0) / 255.0;
    float lightning = floor(packedLighting / 65536.0) / 255.0;

    // Twilight lighting. Mesh coordinates are world-axis aligned but camera-relative: +X is east (sunrise), -X is west (sunset).
    // Every face takes a colour from three ramps (sun-facing / shaded / underside) keyed by the sunset phase, as in a real sky:
    // beige -> gold -> rose -> mauve -> blue-violet, undersides ending dark violet, the side away from the sun darker.
    // Day (twilight = 0) stays flat. Palette = edit the ramp5 stops below.
    float dawn = sunSide > 0.0 ? 1.0 : 0.0;

    float horizontalDistance = length(pos.xz);
    vec2 cloudAzimuth = pos.xz / max(horizontalDistance, 0.001);
    float sunAlignment = clamp(dot(cloudAzimuth, vec2(sunSide, 0.0)), -1.0, 1.0);

    // Overhead clouds still get a weaker bounce, so the colour does not vanish when looking up.
    float viewElevation = degrees(atan(abs(pos.y), max(horizontalDistance, 0.001)));
    float horizonInfluence = 1.0 - smoothstep(12.0, 58.0, viewElevation);
    // Vanilla CloudColor is a neutral grey at dusk/dawn, so the tint has to win over it: it ramps up early (golden hour)
    // and nearly replaces the grey at the peak; overhead clouds keep 75% of it.
    float tintStrength = clamp(smoothstep(0.0, 0.6, twilight) * mix(0.75, 1.0, horizonInfluence) * 0.96, 0.0, 0.96);

    // phase: 0 = sun still high (beige), ~0.2 = on the horizon (gold), 0.45 rose, 0.65 mauve, 0.85 = deep twilight.
    // warmPhase falls 1 -> 0 between +2 and -12 deg; before that the rising twilight strength warms beige into gold.
    float phase = (1.0 - warmPhase) * 0.85 + 0.20 * smoothstep(0.30, 0.95, twilight) * warmPhase;

    // Walls: toward the sun = 1, away = -1, side walls 0 (WEST = 4, EAST = 5). Top is lit from above. glow = backlit clouds around the sun.
    float toward = sunSide > 0.0 ? (direction == 5 ? 1.0 : (direction == 4 ? -1.0 : 0.0))
                                 : (direction == 4 ? 1.0 : (direction == 5 ? -1.0 : 0.0));
    float glow = smoothstep(0.20, 0.95, sunAlignment) * horizonInfluence;
    float lit = clamp((direction == 1 ? 0.85 : smoothstep(-0.6, 1.0, toward)) + 0.45 * glow, 0.0, 1.0);

    vec3 litColor = ramp5(vec3(1.00, 0.90, 0.74), vec3(1.00, 0.74, 0.42), vec3(1.00, 0.52, 0.42), vec3(0.86, 0.46, 0.64), vec3(0.62, 0.46, 0.80), phase);
    vec3 shadeColor = ramp5(vec3(0.84, 0.70, 0.62), vec3(0.78, 0.52, 0.50), vec3(0.58, 0.36, 0.56), vec3(0.38, 0.30, 0.64), vec3(0.24, 0.26, 0.58), phase);
    vec3 underColor = ramp5(vec3(0.80, 0.72, 0.66), vec3(0.66, 0.44, 0.42), vec3(0.46, 0.27, 0.44), vec3(0.30, 0.19, 0.46), vec3(0.17, 0.12, 0.36), phase);
    litColor = mix(litColor, vec3(0.92, 0.62, 0.74), 0.25 * dawn); // dawn: cooler, pinker

    vec3 faceColor = mix(shadeColor, litColor, lit);
    if (direction == 0) {
        // underside: dark, but the part toward the low sun still glows until the deep twilight
        faceColor = mix(underColor, mix(underColor, litColor, 0.55), glow * (1.0 - smoothstep(0.50, 0.85, phase)));
    } else if (direction >= 2) {
        faceColor = mix(faceColor, underColor, (1.0 - faceVertex.y) * 0.45); // wall foot melts into the dark base
    }
    // sky-wide gradient: clouds on the far side of the sky are a little darker and cooler
    faceColor *= mix(vec3(1.0), vec3(0.84, 0.87, 0.98), 1.0 - smoothstep(-0.8, 0.0, sunAlignment));
    faceColor *= 1.0 - 0.45 * smoothstep(0.62, 0.85, phase); // deep twilight: clouds go dark together with the sky

    // Albedo, not additive. The grey vanilla brightness (lumBase) only counts at 30%, so a dim vanilla dusk colour does not
    // wash the hues out; at night the tint is already faded to 0 by twilight.
    float lumBase = dot(color.rgb, vec3(0.30, 0.59, 0.11));
    color.rgb = mix(color.rgb, faceColor * mix(1.0, lumBase, 0.3), tintStrength);
    // Twilight clouds get denser so their colour is not drowned by the sky behind them. Same curve on every face (seams stay hidden);
    // alpha 0 stays 0. 1.0 = off.
    const float TWILIGHT_DENSITY = 1.8;
    color.a = 1.0 - pow(clamp(1.0 - color.a, 0.0, 1.0), mix(1.0, TWILIGHT_DENSITY, tintStrength));

    // The moon is on the opposite side of the solar path. Its contribution is deliberately
    // weak and blue-white, but it lifts the cloud faces instead of leaving night clouds black.
    float moonFacing = smoothstep(-0.45, 0.92, -sunAlignment);
    vec3 moonTint = mix(vec3(0.25, 0.33, 0.53), vec3(0.58, 0.70, 0.94), moonFacing);
    float moonBlend = moonlight * (0.16 + 0.34 * moonFacing);
    color.rgb = mix(color.rgb, max(color.rgb, moonTint), moonBlend);

    // ClientLevel's sky-flash timer drives a brief cloud-wide lightning pulse.
    vec3 lightningTint = vec3(0.78, 0.87, 1.0);
    color.rgb = mix(color.rgb, max(color.rgb, lightningTint), lightning * 0.94);
    color.rgb = min(color.rgb + vec3(0.05, 0.07, 0.11) * lightning, vec3(1.0));

    vertexColor = color;
}
