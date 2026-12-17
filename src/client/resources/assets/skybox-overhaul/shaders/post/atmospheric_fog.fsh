#version 330

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;

in vec2 texCoord;
out vec4 fragColor;

layout(std140) uniform AtmosphereData {
    mat4 InverseProjection;
    vec4 FogColor;
    vec4 FogParams;
    mat4 InverseViewRotation;
};

float linearSceneDistance(float depth) {
    float clipDepth = FogParams.z > 0.5 ? depth : depth * 2.0 - 1.0;
    vec4 clipPosition = vec4(texCoord * 2.0 - 1.0, clipDepth, 1.0);
    vec4 viewPosition = InverseProjection * clipPosition;
    return length(viewPosition.xyz / max(abs(viewPosition.w), 0.000001));
}

vec3 worldViewRay() {
    // The clear-depth value is the far clip plane in both supported clip-space conventions.
    vec4 farPosition = InverseProjection * vec4(texCoord * 2.0 - 1.0, 1.0, 1.0);
    vec3 viewRay = normalize(farPosition.xyz);
    return normalize((InverseViewRotation * vec4(viewRay, 0.0)).xyz);
}

float terrainFogAmount(float viewDistance, float strength) {
    float fogDistance = max(FogParams.y, 32.0);
    float startDistance = fogDistance * 0.22;
    float distanceFactor = clamp(
        (viewDistance - startDistance) / (fogDistance - startDistance),
        0.0,
        1.0
    );
    float opticalDepth = 1.7 * strength * pow(distanceFactor, 1.35);
    return clamp(1.0 - exp(-opticalDepth), 0.0, 0.82);
}

float skyFogAmount(vec3 worldRay, float strength) {
    // Match the full-distance terrain endpoint at y=0, then fade smoothly toward the zenith.
    float horizonDensity = exp(-max(worldRay.y, 0.0) * max(FogParams.w, 0.1));
    float opticalDepth = 1.7 * strength * pow(horizonDensity, 1.35);
    return clamp(1.0 - exp(-opticalDepth), 0.0, 0.82);
}

void main() {
    vec4 sceneColor = texture(InSampler, texCoord);
    float depth = texture(DepthSampler, texCoord).r;
    float strength = clamp(FogParams.x, 0.0, 1.0);
    if (strength <= 0.001) {
        fragColor = sceneColor;
        return;
    }

    float fogAmount;
    if (depth >= 0.999999) {
        // Sky has no geometry depth. Reconstruct the camera ray and compare it to world-up,
        // so the atmospheric horizon remains fixed when the player looks up or down.
        fogAmount = skyFogAmount(worldViewRay(), strength);
    } else {
        fogAmount = terrainFogAmount(linearSceneDistance(depth), strength);
    }

    fragColor = vec4(mix(sceneColor.rgb, FogColor.rgb, fogAmount), sceneColor.a);
}
