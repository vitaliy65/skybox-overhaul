package skybox.overhaul.client.cloud;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.oit.OitRenderPassProvider;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.phys.Vec3;
import skybox.overhaul.client.render.SkyboxState;
import skybox.overhaul.client.config.SkyboxConfig;

/**
 * Two extra vanilla CloudRenderer instances with independent masks and subtle weather response.
 * Vanilla geometry, depth, fog and fast/fancy modes are retained.
 */
public final class CloudLayers {
    private static final float MIDDLE_HEIGHT_OFFSET = 48.0F;
    private static final float UPPER_HEIGHT_OFFSET = 112.0F;
    private static final long MIDDLE_PHASE_OFFSET = 137L;
    private static final long UPPER_PHASE_OFFSET = 281L;
    private static final float MIDDLE_OPACITY = 0.58F;
    private static final float UPPER_OPACITY = 0.32F;
    private static final float STORM_LOW_HEIGHT_OFFSET = 16.0F;
    private static final float STORM_HIGH_HEIGHT_OFFSET = 32.0F;
    private static final long STORM_LOW_PHASE_OFFSET = 53L;
    private static final long STORM_HIGH_PHASE_OFFSET = 211L;

    private static final CloudLayerRenderer MIDDLE = new CloudLayerRenderer(
            "middle_layer",
            "textures/environment/clouds_layer_2.png"
    );
    private static final CloudLayerRenderer UPPER = new CloudLayerRenderer(
            "upper_layer",
            "textures/environment/clouds_layer_3.png"
    );
    private static final CloudLayerRenderer STORM_LOW = new CloudLayerRenderer(
            "storm_low", "textures/environment/clouds_storm_1.png");
    private static final CloudLayerRenderer STORM_HIGH = new CloudLayerRenderer(
            "storm_high", "textures/environment/clouds_storm_2.png");

    private static boolean registered;
    private static long lastWeatherTick = Long.MIN_VALUE;
    private static float previousRain;
    private static double middleWindZ;
    private static double upperWindX;
    private static double upperWindZ;
    private static boolean stormLowVisible;
    private static boolean stormHighVisible;

    public static void register() {
        if (registered) {
            return;
        }

        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(MIDDLE.listenerId(), MIDDLE);
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(UPPER.listenerId(), UPPER);
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(STORM_LOW.listenerId(), STORM_LOW);
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(STORM_HIGH.listenerId(), STORM_HIGH);
        registered = true;
    }

    /**
     * Final bottom Y of the vanilla layer: the height vanilla asked for + the global offset (shared by every
     * layer) + the vanilla layer's own offset. Called by CloudRendererMixin before vanilla prepares its mesh.
     */
    public static float vanillaBottomY(float baseBottomY) {
        return baseBottomY + SkyboxConfig.globalCloudHeightOffset + SkyboxConfig.vanillaCloudLayerOffset;
    }

    public static boolean isVanillaLayerEnabled() {
        return SkyboxConfig.vanillaCloudLayerEnabled;
    }

    public static boolean isAdditionalRenderer(CloudRenderer renderer) {
        return renderer == MIDDLE || renderer == UPPER || renderer == STORM_LOW || renderer == STORM_HIGH;
    }

    /**
     * @param bottomY the height vanilla asked for, BEFORE any offset of ours (each layer adds the global offset
     *                and its own offset itself, so none of them inherits another layer's offset).
     */
    public static void renderAdditional(
            int color,
            CloudStatus cloudStatus,
            float bottomY,
            int range,
            Vec3 cameraPosition,
            long gameTime,
            float partialTicks,
            long worldGameTime
    ) {
        float rain = clamp01(SkyboxState.rainLevel);
        float thunder = clamp01(SkyboxState.thunderLevel);
        int rainTintedColor = CloudLighting.stormShade(color, rain, thunder);
        float[] cover = CloudLighting.stormCover(rain, thunder, SkyboxConfig.stormClouds);

        // Integrate wind over elapsed ticks instead of multiplying total world time by current
        // rain strength. That prevents a visible cloud-pattern jump when rain starts or stops.
        updateWeatherDrift(worldGameTime, rain);

        // Storm layers hug the vanilla layer (16/32 blocks above it), so they follow its offset too.
        float stormBase = vanillaBottomY(bottomY);

        stormLowVisible = cover[0] > 0.01F;
        stormHighVisible = cover[1] > 0.01F;
        if (stormLowVisible) STORM_LOW.prepare(
                applyOpacity(rainTintedColor, cover[0]), cloudStatus,
                stormBase + STORM_LOW_HEIGHT_OFFSET,
                range, cameraPosition, gameTime + STORM_LOW_PHASE_OFFSET, partialTicks);
        if (stormHighVisible) STORM_HIGH.prepare(
                applyOpacity(rainTintedColor, cover[1]), cloudStatus,
                stormBase + STORM_HIGH_HEIGHT_OFFSET,
                range, cameraPosition, gameTime + STORM_HIGH_PHASE_OFFSET, partialTicks);

        if (SkyboxConfig.middleCloudLayerEnabled) MIDDLE.prepare(
                applyOpacity(rainTintedColor, MIDDLE_OPACITY + 0.16F * rain),
                cloudStatus,
                bottomY + MIDDLE_HEIGHT_OFFSET + SkyboxConfig.globalCloudHeightOffset + SkyboxConfig.middleCloudLayerOffset,
                range,
                cameraPosition.add(0.0D, 0.0D, middleWindZ),
                gameTime + MIDDLE_PHASE_OFFSET,
                partialTicks
        );

        if (SkyboxConfig.upperCloudLayerEnabled) UPPER.prepare(
                applyOpacity(rainTintedColor, UPPER_OPACITY + 0.07F * rain),
                cloudStatus,
                bottomY + UPPER_HEIGHT_OFFSET + SkyboxConfig.globalCloudHeightOffset + SkyboxConfig.upperCloudLayerOffset,
                range,
                cameraPosition.add(upperWindX, 0.0D, upperWindZ),
                gameTime + UPPER_PHASE_OFFSET,
                partialTicks
        );
    }

    /**
     * 26.3: LevelRenderer draws only its own CloudRenderer, so our extra instances must be drawn by hand.
     * Called from CloudRendererMixin at the head of vanilla's render: farthest layer first, then the vanilla
     * (lowest) layer draws after us = back-to-front for a camera below the clouds.
     */
    public static void drawAdditional(CloudStatus cloudStatus, RenderPass renderPass) {
        if (SkyboxConfig.upperCloudLayerEnabled) UPPER.render(cloudStatus, renderPass);
        if (stormHighVisible) STORM_HIGH.render(cloudStatus, renderPass);
        if (SkyboxConfig.middleCloudLayerEnabled) MIDDLE.render(cloudStatus, renderPass);
        if (stormLowVisible) STORM_LOW.render(cloudStatus, renderPass);
    }

    /** Same, for improved-transparency (OIT) frames; one call per OIT stage. */
    public static void drawAdditionalOit(CloudStatus cloudStatus, OitStage stage, GpuTextureView mainDepth,
                                         OitRenderPassProvider.Parameters params) {
        if (SkyboxConfig.upperCloudLayerEnabled) UPPER.renderOit(cloudStatus, stage, mainDepth, params);
        if (stormHighVisible) STORM_HIGH.renderOit(cloudStatus, stage, mainDepth, params);
        if (SkyboxConfig.middleCloudLayerEnabled) MIDDLE.renderOit(cloudStatus, stage, mainDepth, params);
        if (stormLowVisible) STORM_LOW.renderOit(cloudStatus, stage, mainDepth, params);
    }

    private static void updateWeatherDrift(long gameTime, float rain) {
        if (lastWeatherTick == Long.MIN_VALUE || gameTime < lastWeatherTick) {
            lastWeatherTick = gameTime;
            previousRain = rain;
            middleWindZ = 0.0D;
            upperWindX = 0.0D;
            upperWindZ = 0.0D;
            return;
        }

        long elapsedTicks = gameTime - lastWeatherTick;
        float averageRain = (previousRain + rain) * 0.5F;
        double speed = SkyboxConfig.cloudSpeed;
        middleWindZ += elapsedTicks * 0.010D * averageRain * speed;
        upperWindX += elapsedTicks * 0.0035D * averageRain * speed;
        upperWindZ -= elapsedTicks * 0.006D * averageRain * speed;
        lastWeatherTick = gameTime;
        previousRain = rain;
    }

    /** Rain reduces the white daylight look and pushes the extra layers toward cool storm gray. */
    private static int tintForRain(int argb, float rain) {
        int alpha = (argb >>> 24) & 0xFF;
        int red = (argb >>> 16) & 0xFF;
        int green = (argb >>> 8) & 0xFF;
        int blue = argb & 0xFF;
        float amount = rain * 0.48F;
        red = lerp(red, 105, amount);
        green = lerp(green, 116, amount);
        blue = lerp(blue, 132, amount);
        float dim = 1.0F - rain * 0.20F;
        red = Math.round(red * dim);
        green = Math.round(green * dim);
        blue = Math.round(blue * dim);
        return (alpha << 24) | (red << 16) | (green << 8) | blue;
    }

    private static int lerp(int from, int to, float amount) {
        return Math.max(0, Math.min(255, Math.round(from + (to - from) * amount)));
    }

    private static int applyOpacity(int argb, float opacity) {
        int alpha = (argb >>> 24) & 0xFF;
        int adjustedAlpha = Math.round(alpha * clamp01(opacity));
        return (argb & 0x00FFFFFF) | (adjustedAlpha << 24);
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    public static void endFrame() {
        CloudMotion.advance();
        MIDDLE.endFrame();
        UPPER.endFrame();
        STORM_LOW.endFrame();
        STORM_HIGH.endFrame();
    }

    public static void close() {
        MIDDLE.close();
        UPPER.close();
        STORM_LOW.close();
        STORM_HIGH.close();
        lastWeatherTick = Long.MIN_VALUE;
        previousRain = 0.0F;
        middleWindZ = 0.0D;
        upperWindX = 0.0D;
        upperWindZ = 0.0D;
        stormLowVisible = false;
        stormHighVisible = false;
    }

    private CloudLayers() {
    }
}
