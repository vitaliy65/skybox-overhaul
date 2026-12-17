#version 330

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;

in vec2 texCoord;
out vec4 fragColor;

layout(std140) uniform AtmosphereData {
    mat4 InverseProjection;
    vec4 FogColor;
    vec4 FogParams;
};

float linearSceneDistance(float depth) {
    float clipDepth = FogParams.z > 0.5 ? depth : depth * 2.0 - 1.0;
    vec4 clipPosition = vec4(texCoord * 2.0 - 1.0, clipDepth, 1.0);
    vec4 viewPosition = InverseProjection * clipPosition;
    return length(viewPosition.xyz / max(abs(viewPosition.w), 0.000001));
}

void main() {
    vec4 sceneColor = texture(InSampler, texCoord);
    float depth = texture(DepthSampler, texCoord).r;

    // 26.1 uses conventional (non-reversed) depth; clear-depth pixels are the sky.
    // Patch 05 will add a matching atmospheric sky-ray pass.
    if (depth >= 0.999999) {
        fragColor = sceneColor;
        return;
    }

    float strength = clamp(FogParams.x, 0.0, 1.0);
    float fogDistance = max(FogParams.y, 32.0);
    float viewDistance = linearSceneDistance(depth);
    float startDistance = fogDistance * 0.22;
    float distanceFactor = clamp(
        (viewDistance - startDistance) / (fogDistance - startDistance),
        0.0,
        1.0
    );
    float opticalDepth = 1.7 * strength * pow(distanceFactor, 1.35);
    float fogAmount = clamp(1.0 - exp(-opticalDepth), 0.0, 0.82);

    fragColor = vec4(mix(sceneColor.rgb, FogColor.rgb, fogAmount), sceneColor.a);
}
