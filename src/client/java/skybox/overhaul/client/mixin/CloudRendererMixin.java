
package skybox.overhaul.client.mixin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.oit.OitRenderPassProvider;
import net.minecraft.client.renderer.oit.OitStage;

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
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import skybox.overhaul.client.cloud.CloudLayers;
import skybox.overhaul.client.cloud.CloudLighting;
import skybox.overhaul.client.cloud.CloudMotion;
import skybox.overhaul.client.cloud.CloudTextureOverride;
import skybox.overhaul.client.config.SkyboxConfig;
import skybox.overhaul.client.render.SkyboxState;

@Mixin(CloudRenderer.class)
public abstract class CloudRendererMixin implements CloudTextureOverride {

    @Shadow @Final
    private MappableRingBuffer ubo;

    @Unique
    private Identifier skybox$textureOverride;

    @Unique
    private static boolean skybox$warned;

    /** Every cloud hook of ours works in the Overworld only; other dimensions keep vanilla clouds untouched. */
    @Unique
    private static boolean skybox$overworld() {
        return SkyboxState.isOverworld(Minecraft.getInstance().level);
    }

    /** Height vanilla asked for in the current prepare(), before our offsets; the extra layers start from it. */
    @Unique
    private static float skybox$baseBottomY;

    /**
     * The vanilla layer gets its bottomY straight from LevelRenderer, so the global + vanilla offsets have to be
     * applied here. (Extra layers add their own offsets in CloudLayers; their prepare() must not be shifted twice.)
     */
    @ModifyVariable(
            method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0
    )
    private float skybox$cloudHeight(float bottomY) {
        if (CloudLayers.isAdditionalRenderer((CloudRenderer) (Object) this) || !skybox$overworld()) return bottomY;
        skybox$baseBottomY = bottomY;
        return CloudLayers.vanillaBottomY(bottomY);
    }

    @ModifyVariable(
            method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At("HEAD"), argsOnly = true
    )
    private long skybox$cloudSpeed(long gameTime) {
        if (CloudLayers.isAdditionalRenderer((CloudRenderer) (Object) this) || !skybox$overworld()) return gameTime;
        CloudMotion.seenTick(gameTime);
        return CloudMotion.time(gameTime);
    }

    @ModifyVariable(
            method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 1
    )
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
            method = "prepare(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)Ljava/util/Optional;",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/packs/resources/ResourceManager;open(Lnet/minecraft/resources/Identifier;)Ljava/io/InputStream;"
            )
    )
    private InputStream skybox$openLayerTexture(
            ResourceManager manager,
            Identifier vanillaTexture
    ) throws IOException {
        Identifier texture = this.skybox$textureOverride;
        return manager.open(texture == null ? vanillaTexture : texture);
    }

    /**
     * 26.3 CloudInfo is 44 bytes: vec4 CloudColor (0), vec3 CloudOffset (16), vec3 CellSize (32).
     * Offset 28 is the only spare float: lighting channels + cloud shape/style (see CloudLighting) are packed there.
     * Offset 12 (CloudColor.a) must stay a real 0..1 alpha: shader packs replace our shader and read it as such.
     * Never write at offset 44: it is outside the mapped UBO in this version.
     */
    @Inject(
            method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At("TAIL"),
            require = 1
    )
    private void skybox$writeCloudLighting(
            int color,
            CloudStatus cloudStatus,
            float bottomY,
            int range,
            Vec3 cameraPosition,
            long gameTime,
            float partialTicks,
            CallbackInfo ci
    ) {
        boolean sky = SkyboxState.valid && skybox$overworld();
        float twilight = sky
                ? CloudLighting.twilightStrength(SkyboxState.sunAngle, SkyboxState.rainLevel)
                : 0.0F;
        float moonlight = sky
                ? CloudLighting.moonlightStrength(SkyboxState.sunAngle, SkyboxState.rainLevel)
                : 0.0F;
        float lightning = sky ? SkyboxState.lightningFlash : 0.0F;

        try (GpuBufferSlice.MappedView view = this.ubo.currentBuffer().map(false, true)) {
            ByteBuffer data = view.data();
            if (!skybox$overworld()) {
                // Not the Overworld: vanilla alpha and shape. The spare word may hold a stale value from an Overworld frame, so clear it.
                if (data.limit() >= 44) data.putFloat(28, 0.0F);
                return;
            }
            // Plain alpha = this layer's own alpha (extra layers arrive with their local opacity already in
            // `color`) times the global opacity. Works with and without shader packs. Written whenever
            // offset 12 exists, independent of the lighting word fitting.
            if (data.limit() >= 16) {
                data.putFloat(12, CloudLighting.alphaWithOpacity(color, SkyboxConfig.cloudOpacity));
            }
            if (data.limit() < 44) {
                if (!skybox$warned) {
                    skybox$warned = true;
                    org.slf4j.LoggerFactory.getLogger("skybox-overhaul").warn(
                            "Cloud UBO is {} bytes (expected 44): custom cloud lighting skipped", data.limit());
                }
                return;
            }
            int lighting = sky
                    ? CloudLighting.packLightingBits(SkyboxState.sunAngle, twilight, moonlight, lightning)
                    : 0;
            int shape = CloudLighting.packShapeBits(SkyboxConfig.cloudThickness, SkyboxConfig.fadeOutClouds);
            data.putFloat(28, CloudLighting.word(lighting, shape));
        }
    }

    @Inject(
            method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At("TAIL"),
            require = 1
    )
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
            Minecraft mc = Minecraft.getInstance();
            long worldGameTime = mc.level == null ? gameTime : mc.level.getGameTime();
            CloudLayers.renderAdditional(
                    color,
                    cloudStatus,
                    skybox$baseBottomY,
                    range,
                    cameraPosition,
                    gameTime,
                    partialTicks,
                    worldGameTime
            );
        }
    }

    // 26.3: draw the extra layers right before vanilla draws its own (classic transparency path).
    // The vanilla layer can be switched off: the extras are drawn first, then vanilla's own draw is cancelled.
    @Inject(
            method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void skybox$drawAdditionalLayers(CloudStatus cloudStatus, RenderPass renderPass, CallbackInfo ci) {
        if (!CloudLayers.isAdditionalRenderer((CloudRenderer) (Object) this) && skybox$overworld()) {
            CloudLayers.drawAdditional(cloudStatus, renderPass);
            if (!CloudLayers.isVanillaLayerEnabled()) {
                ci.cancel();
            }
        }
    }

    // 26.3: same for improved transparency (OIT), once per stage.
    @Inject(
            method = "renderOit(Lnet/minecraft/client/CloudStatus;Lnet/minecraft/client/renderer/oit/OitStage;"
                    + "Lcom/mojang/renderpearl/api/textures/GpuTextureView;"
                    + "Lnet/minecraft/client/renderer/oit/OitRenderPassProvider$Parameters;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void skybox$drawAdditionalLayersOit(CloudStatus cloudStatus, OitStage stage, GpuTextureView mainDepth,
                                                OitRenderPassProvider.Parameters params, CallbackInfo ci) {
        if (!CloudLayers.isAdditionalRenderer((CloudRenderer) (Object) this) && skybox$overworld()) {
            CloudLayers.drawAdditionalOit(cloudStatus, stage, mainDepth, params);
            if (!CloudLayers.isVanillaLayerEnabled()) {
                ci.cancel();
            }
        }
    }
}
