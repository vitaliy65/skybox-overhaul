package skybox.overhaul.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skybox.overhaul.client.cloud.CloudLayers;
import skybox.overhaul.client.sky.AtmosphericFogRenderer;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@Shadow @Final private LevelTargetBundle targets;

	@Inject(method = "renderLevel", at = @At(value = "INVOKE",
		target = "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V",
		shift = At.Shift.BEFORE))
	private void skybox$addAtmosphericFog(CallbackInfo ci,
			@Local FrameGraphBuilder frame,
			@Local(argsOnly = true) CameraRenderState cameraState) {
		AtmosphericFogRenderer.addToFrame(frame, targets, cameraState);
	}

    @Inject(method = "<init>", at = @At("TAIL"))
    private void skybox$registerCloudLayers(CallbackInfo ci) {
        CloudLayers.register();
    }

    @Inject(method = "endFrame", at = @At("TAIL"))
    private void skybox$endCloudLayersFrame(CallbackInfo ci) {
        CloudLayers.endFrame();
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void skybox$closeCloudLayers(CallbackInfo ci) {
        CloudLayers.close();
    }
}
