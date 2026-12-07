#version 330

#moj_import <minecraft:fog.glsl>


in float vertexDistance;
in vec4 vertexColor;
in float vertexSolid;

out vec4 fragColor;

const float UNDERSIDE_FADE_START = 0.55; // share of FogCloudsEnd where the solid underside starts to fade

void main() {
    vec4 color = vertexColor;
    // Vanilla fade: alpha falls linearly from the camera to FogCloudsEnd. The underside stays solid until
    // UNDERSIDE_FADE_START of the range (so overhead clouds do not show the layers behind them) and then fades out.
    float cloudRange = linear_fog_value(vertexDistance, 0, FogCloudsEnd);
    color.a *= mix(1.0 - cloudRange, 1.0 - smoothstep(UNDERSIDE_FADE_START, 1.0, cloudRange), vertexSolid);
    fragColor = color;
}
