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

    // Directional golden-hour lighting. Cloud mesh coordinates are world-axis aligned but
    // camera-relative, so +X is sunrise/east and -X is sunset/west from the viewer's position.
    // The tint is a continuous azimuth gradient: cool violet on the shadow side, rose in the
    // transition, and peach/amber toward the low sun. It is deliberately visible in both
    // Fancy (extruded faces) and Fast (flat faces) cloud modes.
    float sunSide = (packedBits & 0x80000000u) != 0u ? -1.0 : 1.0;

    float horizontalDistance = length(pos.xz);
    vec2 cloudAzimuth = pos.xz / max(horizontalDistance, 0.001);
    float sunAlignment = clamp(dot(cloudAzimuth, vec2(sunSide, 0.0)), -1.0, 1.0);

    // A broad transition gives the clouds a real sky-wide gradient rather than a hard half-sky mask.
    vec3 shadowViolet = vec3(0.42, 0.45, 0.66);
    vec3 rosePink = vec3(0.78, 0.50, 0.68);
    vec3 dustyRose = vec3(0.91, 0.61, 0.71);
    vec3 peach = vec3(1.00, 0.65, 0.47);
    vec3 amber = vec3(1.00, 0.76, 0.53);

    float roseBlend = smoothstep(-0.78, 0.20, sunAlignment);
    float amberBlend = smoothstep(0.24, 0.92, sunAlignment);
    vec3 warmRamp = mix(shadowViolet, rosePink, roseBlend);
    warmRamp = mix(warmRamp, peach, amberBlend * 0.72);
    warmRamp = mix(warmRamp, amber, amberBlend * 0.34);

    // After the sun drops below the horizon, the orange ramp cools into a pink/violet
    // afterglow. The phase comes from the warmth channel packed into PackedSunLighting.
    vec3 afterglowRamp = mix(shadowViolet * 0.92, rosePink * 0.94,
                             smoothstep(-0.72, 0.28, sunAlignment));
    afterglowRamp = mix(afterglowRamp, dustyRose,
                        smoothstep(0.12, 0.94, sunAlignment) * 0.58);
    vec3 twilightColor = mix(afterglowRamp, warmRamp, warmPhase);

    // The low horizon catches the strongest colour. Overhead clouds still receive a weaker
    // atmospheric bounce, so the gradient does not disappear when the player looks upward.
    float viewElevation = degrees(atan(abs(pos.y), max(horizontalDistance, 0.001)));
    float horizonInfluence = 1.0 - smoothstep(12.0, 58.0, viewElevation);
    float elevationFactor = mix(0.58, 1.0, horizonInfluence);
    float tintStrength = clamp(twilight * elevationFactor * 0.88, 0.0, 0.82);

    // Blend rather than only multiply RGB: the previous multiplicative tint mostly darkened
    // white clouds and produced too little hue shift to be visible in-game.
    vec3 twilightLit = color.rgb * 0.46 + twilightColor * 0.64;
    color.rgb = mix(color.rgb, twilightLit, tintStrength);

    // In Fancy mode, the vertical cloud wall facing the sun gets an extra warm rim light.
    // Direction values follow Minecraft Direction: WEST=4, EAST=5.
    bool sunFacingWall = (sunSide > 0.0 && direction == 5)
                      || (sunSide < 0.0 && direction == 4);
    if (sunFacingWall && !useTopColor) {
        float rimStrength = twilight * 0.24;
        vec3 rimColor = mix(vec3(0.80, 0.57, 0.76), vec3(1.0, 0.64, 0.43), warmPhase);
        color.rgb = mix(color.rgb, rimColor, rimStrength);
    }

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
