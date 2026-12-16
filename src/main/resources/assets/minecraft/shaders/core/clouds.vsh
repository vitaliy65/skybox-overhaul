#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

const int FLAG_MASK_DIR = 7;
const int FLAG_INSIDE_FACE = 1 << 4;
const int FLAG_USE_TOP_COLOR = 1 << 5;
const int FLAG_EXTRA_Z = 1 << 6;
const int FLAG_EXTRA_X = 1 << 7;

// 26.3 CloudInfo is exactly 44 bytes. PackedSunLighting occupies the spare word at offset 28:
// Layout is documented in CloudLighting.java: sign + mantissa = lighting, bit 22 = fade-out style,
// exponent bits 23..28 = thickness code. CloudColor.a is a plain alpha.
layout(std140) uniform CloudInfo {
    vec4 CloudColor;
    vec3 CloudOffset;
    float PackedSunLighting;
    vec3 CellSize;
};

uniform isamplerBuffer CloudFaces;

layout(location = 0) out float vertexDistance;
layout(location = 1) out vec4 vertexColor;
layout(location = 2) out float vertexSolid; // 1 on the underside of a fancy cloud, 0 elsewhere (clouds.fsh fades it later)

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
    int quadVertex = gl_VertexIndex % 4;
    int index = (gl_VertexIndex / 4) * 3;

    int cellX = texelFetch(CloudFaces, index).r;
    int cellZ = texelFetch(CloudFaces, index + 1).r;
    int dirAndFlags = texelFetch(CloudFaces, index + 2).r;
    int direction = dirAndFlags & FLAG_MASK_DIR;
    bool isInsideFace = (dirAndFlags & FLAG_INSIDE_FACE) == FLAG_INSIDE_FACE;
    bool useTopColor = (dirAndFlags & FLAG_USE_TOP_COLOR) == FLAG_USE_TOP_COLOR;
    cellX = (cellX << 1) | ((dirAndFlags & FLAG_EXTRA_X) >> 7);
    cellZ = (cellZ << 1) | ((dirAndFlags & FLAG_EXTRA_Z) >> 6);

    vec3 faceVertex = vertices[(direction * 4) + (isInsideFace ? 3 - quadVertex : quadVertex)];
    // decode (mirrors CloudLighting.java): thickness stretches only the cloud block's height; code 0 = unset = 1.0x
    uint packedBits = floatBitsToUint(PackedSunLighting);
    uint thicknessCode = (packedBits >> 23u) & 0x3Fu;
    float thickness = thicknessCode == 0u ? 1.0 : float(thicknessCode) / 21.0;
    bool fadeOut = (packedBits & 0x00400000u) != 0u;

    vec3 pos = (faceVertex * CellSize.xyz * vec3(1.0, thickness, 1.0)) + (vec3(cellX, 0, cellZ) * CellSize.xyz) + CloudOffset.xyz;
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    vertexDistance = fog_spherical_distance(pos);

    uint packedLighting = packedBits & 0x003FFFFFu;
    float warmPhase = float((packedLighting >> 16u) & 0x3Fu) / 63.0;
    float twilight = float((packedLighting >> 10u) & 0x3Fu) / 63.0;
    float moonlight = float((packedLighting >> 5u) & 0x1Fu) / 31.0;
    float lightning = float(packedLighting & 0x1Fu) / 31.0;
    vec4 face = useTopColor ? faceColors[1] : faceColors[direction];
    // Fade-out style: flat face shading. Vanilla darkens the underside (0.7) and the walls (0.8 / 0.9) per direction, which draws
    // hard edges between faces. With the fade-out gradient the walls melt into the underside only if all faces share one colour.
    // 0 = vanilla shading, 1 = no directional shading. Sunset / moon / lightning lighting below is applied on top, unchanged.
    const float FACE_SHADE_FLATTEN = 1.0;
    if (fadeOut) face.rgb = mix(face.rgb, vec3(1.0), FACE_SHADE_FLATTEN);
    vec4 color = face * CloudColor;

    // Cloud styles. faceVertex.y is 0..1 inside the cloud block, so styles follow any thickness automatically.
    // To add a style: pass a flag in the shape bits (CloudLighting.packShapeBits) and add a branch here.
    // Fade-out: alpha ramps from 1.0 at the underside (base of the cloud) to a minimum at the top.
    // From below the top may vanish completely (you look at the dense base). From above the top face IS the cloud, and the
    // base / back walls are not in the mesh (the mesh builder culls them), so they can't show through: the top keeps
    // FADE_MIN_ABOVE alpha instead (about what you'd see looking down through a cloud that is dense at the base).
    // The two minimums blend by camera height relative to the cloud block (CloudOffset is camera-relative), so no pop.
    const float FADE_MIN_BELOW = 0.0;
    const float FADE_MIN_ABOVE = 0.55;

    // Dense base. From below you look at the base of the cloud, but vanilla alpha (~0.8, times layer opacity, times the distance
    // fade in clouds.fsh) lets the layers behind it show through. The base gets a denser alpha curve instead of a flat 1.0:
    // 1 - (1 - a)^UNDERSIDE_DENSITY keeps 0 at 0 and is monotonic, so cloud opacity, rain/storm cover fade-in and the thin
    // upper layer still work. Only alpha changes: RGB (sunset / moon / lightning tint below) is untouched. Fast clouds stay vanilla.
    // Higher = more solid (1.0 = vanilla).
    // The walls (fade-out style) get the SAME curve BEFORE the vertical fade below, so the wall alpha at its foot (y = 0) equals the
    // underside alpha and the seam between them disappears; the fade then ramps it down towards the top as before.
    const float UNDERSIDE_DENSITY = 3.0;
    bool underside = direction == 0 && !useTopColor;
    bool wall = direction >= 2 && !useTopColor;
    if (underside || (wall && fadeOut)) color.a = 1.0 - pow(clamp(1.0 - color.a, 0.0, 1.0), UNDERSIDE_DENSITY);

    if (fadeOut) {
        float cameraAbove = smoothstep(-6.0, 6.0, -(CloudOffset.y + 0.5 * CellSize.y * thickness));
        color.a *= mix(1.0, mix(FADE_MIN_BELOW, FADE_MIN_ABOVE, cameraAbove), faceVertex.y);
    }

    // Twilight lighting. Mesh coordinates are world-axis aligned but camera-relative: +X is east (sunrise), -X is west (sunset).
    // Every face takes a colour from three ramps (sun-facing / shaded / underside) keyed by the sunset phase, as in a real sky:
    // beige -> gold -> rose -> mauve -> blue-violet, undersides ending dark violet, the side away from the sun darker.
    // Day (twilight = 0) stays flat. Palette = edit the ramp5 stops below.
    float sunSide = (packedBits & 0x80000000u) != 0u ? -1.0 : 1.0;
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

    vec3 litColor = ramp5(vec3(1.00, 0.90, 0.70), vec3(1.00, 0.76, 0.40), vec3(1.00, 0.52, 0.34), vec3(0.90, 0.36, 0.46), vec3(0.67, 0.36, 0.55), phase);
    vec3 shadeColor = ramp5(vec3(0.84, 0.69, 0.61), vec3(0.80, 0.50, 0.45), vec3(0.66, 0.32, 0.45), vec3(0.45, 0.28, 0.50), vec3(0.29, 0.22, 0.45), phase);
    vec3 underColor = ramp5(vec3(0.84, 0.71, 0.62), vec3(0.94, 0.54, 0.34), vec3(0.82, 0.28, 0.32), vec3(0.48, 0.23, 0.43), vec3(0.24, 0.15, 0.35), phase);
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

    // Cold moon fill comes from the opposite X direction to the sun, with a subtle directional gradient.
    float moonSide = -sunSide;
    float moonAlignment = clamp(dot(cloudAzimuth, vec2(moonSide, 0.0)), -1.0, 1.0);
    float moonFacing = smoothstep(-0.40, 0.85, moonAlignment);
    float moonInfluence = moonlight * (0.42 + 0.58 * moonFacing);
    vec3 moonTint = vec3(0.40, 0.56, 0.88);
    color.rgb = mix(color.rgb, color.rgb * 0.90 + moonTint * 0.32, moonInfluence);

    // Lightning briefly lights every visible face with a cool white-blue flash.
    color.rgb = min(color.rgb + vec3(0.58, 0.68, 0.88) * lightning, vec3(1.0));

    // Distance fade in clouds.fsh: the underside is "solid" (starts fading late). The fade-out walls blend from solid at the foot
    // (1 - y = 1) to vanilla at the top, so the distance fade also has no step at the seam.
    vertexSolid = underside ? 1.0 : ((wall && fadeOut) ? 1.0 - faceVertex.y : 0.0);

    vertexColor = color;
}
