#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:oit.glsl>

layout(location = 0) in float vertexDistance;
layout(location = 1) in vec4 vertexColor;
layout(location = 2) in float vertexSolid;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

const float UNDERSIDE_FADE_START = 0.55; // share of FogCloudsEnd where the solid underside starts to fade

vec4 calculateFinalColor(vec4 color) {
#ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
#endif
    return color;
}

void main() {
    vec4 color = vertexColor;
#ifndef OIT_DEPTH_BOUNDS
    // Vanilla fade: alpha falls linearly from the camera to FogCloudsEnd. The underside stays solid until
    // UNDERSIDE_FADE_START of the range (so overhead clouds do not show the layers behind them) and then fades out.
    float cloudRange = linear_fog_value(vertexDistance, 0, FogCloudsEnd);
    color.a *= mix(1.0 - cloudRange, 1.0 - smoothstep(UNDERSIDE_FADE_START, 1.0, cloudRange), vertexSolid);
#endif
#ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
#else
    fragColor = calculateFinalColor(color);
#endif
}
