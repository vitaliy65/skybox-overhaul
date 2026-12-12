package skybox.overhaul.client.mixin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skybox.overhaul.client.cloud.CloudLayers;
import skybox.overhaul.client.cloud.CloudLighting;
import skybox.overhaul.client.cloud.CloudMotion;
import skybox.overhaul.client.cloud.CloudTextureOverride;
import skybox.overhaul.client.config.SkyboxConfig;
import skybox.overhaul.client.SkyboxState;

@Mixin(CloudRenderer.class)
public abstract class CloudRendererMixin implements CloudTextureOverride {
    @Shadow @Final private MappableRingBuffer ubo;
    @Unique
    private Identifier skybox$textureOverride;

    /** Every cloud hook of ours works in the Overworld only; other dimensions keep vanilla clouds untouched. */
    @Unique
    private static boolean skybox$overworld() {
        return SkyboxState.isOverworld(Minecraft.getInstance().level);
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float skybox$vanillaCloudHeight(float bottomY) {
        if (CloudLayers.isAdditionalRenderer((CloudRenderer) (Object) this) || !skybox$overworld()) return bottomY;
        return bottomY + SkyboxConfig.globalCloudHeightOffset + SkyboxConfig.vanillaCloudLayerOffset;
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int skybox$cloudOpacity(int color) {
        return CloudLayers.isAdditionalRenderer((CloudRenderer) (Object) this) || !skybox$overworld()
                ? color : CloudLighting.applyOpacity(color, SkyboxConfig.cloudOpacity);
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true)
    private long skybox$cloudSpeed(long gameTime) {
        if (CloudLayers.isAdditionalRenderer((CloudRenderer) (Object) this) || !skybox$overworld()) return gameTime;
        CloudMotion.seenTick(gameTime);
        return CloudMotion.time(gameTime);
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private float skybox$cloudPartialTickSpeed(float partialTicks) {
        if (CloudLayers.isAdditionalRenderer((CloudRenderer) (Object) this) || !skybox$overworld()) return partialTicks;
        CloudMotion.seenPartial(partialTicks);
        return CloudMotion.partial(partialTicks);
    }

    @Override
    public void skybox$setTextureOverride(Identifier texture) {
        this.skybox$textureOverride = texture;
    }

    @Override
    public Identifier skybox$getTextureOverride() {
        return this.skybox$textureOverride;
    }

    @Redirect(
            method = "prepare",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/packs/resources/ResourceManager;open(Lnet/minecraft/resources/Identifier;)Ljava/io/InputStream;"
            )
    )
    private InputStream skybox$openLayerTexture(ResourceManager manager, Identifier vanillaTexture) throws IOException {
        Identifier texture = this.skybox$textureOverride;
        return manager.open(texture == null ? vanillaTexture : texture);
    }


    /**
     * 26.2 CloudInfo is 48 bytes: CloudColor, CloudOffset, CellSize. The last float of
     * CloudOffset and CellSize are std140 padding and are used for packed lighting and shape.
     * Write both words before vanilla opens its render pass.
     */
    @Inject(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;getDynamicUniforms()Lnet/minecraft/client/renderer/DynamicUniforms;"
            ),
            require = 1
    )
    private void skybox$writeCloudLighting(
            int color, CloudStatus cloudStatus, float bottomY, int range, Vec3 cameraPosition,
            long gameTime, float partialTicks, CallbackInfo ci
    ) {
        boolean overworld = skybox$overworld();
        float sunAngle = SkyboxState.valid && overworld ? SkyboxState.sunAngle : 0.0F;
        float twilight = SkyboxState.valid && overworld ? CloudLighting.twilightStrength(sunAngle, SkyboxState.rainLevel) : 0.0F;
        float moonlight = SkyboxState.valid && overworld ? CloudLighting.moonlightStrength(sunAngle, SkyboxState.rainLevel) : 0.0F;
        float lightning = SkyboxState.valid && overworld ? SkyboxState.lightningFlash : 0.0F;
        // Not the Overworld: both words 0 = vanilla shape and no tint (the words may hold stale values from an Overworld frame).
        int lighting = overworld ? CloudLighting.packLightingBits(sunAngle, twilight, moonlight, lightning) : 0;
        int shape = overworld ? CloudLighting.packShapeBits(SkyboxConfig.cloudThickness, SkyboxConfig.fadeOutClouds) : 0;
        try (GpuBuffer.MappedView view = RenderSystem.getDevice().createCommandEncoder()
                .mapBuffer(this.ubo.currentBuffer(), false, true)) {
            ByteBuffer data = view.data();
            if (data.limit() < 48) throw new IllegalStateException("CloudInfo buffer too small for 26.2 padding: " + data.limit());
            data.putInt(28, lighting);
            data.putInt(44, shape);
        }
    }

    /** When disabled, still render the extra layers, but skip vanilla's own layer. */
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void skybox$disableVanillaLayer(
            int color, CloudStatus cloudStatus, float bottomY, int range, Vec3 cameraPosition,
            long gameTime, float partialTicks, CallbackInfo ci
    ) {
        if (!CloudLayers.isAdditionalRenderer((CloudRenderer) (Object) this) && skybox$overworld() && !CloudLayers.isVanillaLayerEnabled()) {
            long worldGameTime = Minecraft.getInstance().level == null ? gameTime : Minecraft.getInstance().level.getGameTime();
            CloudLayers.renderAdditional(color, cloudStatus,
                    bottomY - SkyboxConfig.globalCloudHeightOffset - SkyboxConfig.vanillaCloudLayerOffset,
                    range, cameraPosition, gameTime, partialTicks, worldGameTime);
            ci.cancel();
        }
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void skybox$renderAdditionalLayers(
            int color,
            CloudStatus cloudStatus,
            float bottomY,
            int range,
            Vec3 cameraPosition,
            long gameTime,
            float partialTicks,
            CallbackInfo ci
    ) {
        CloudRenderer self = (CloudRenderer) (Object) this;
        if (!CloudLayers.isAdditionalRenderer(self) && skybox$overworld()) {
            long worldGameTime = Minecraft.getInstance().level == null
                    ? gameTime : Minecraft.getInstance().level.getGameTime();
            CloudLayers.renderAdditional(
                    color,
                    cloudStatus,
                    bottomY - SkyboxConfig.globalCloudHeightOffset - SkyboxConfig.vanillaCloudLayerOffset,
                    range,
                    cameraPosition,
                    gameTime,
                    partialTicks,
                    worldGameTime
            );
        }
    }
}
