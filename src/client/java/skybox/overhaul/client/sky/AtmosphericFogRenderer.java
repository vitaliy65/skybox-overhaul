package skybox.overhaul.client.sky;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import skybox.overhaul.client.SkyboxState;
import skybox.overhaul.client.config.SkyboxConfig;
import skybox.overhaul.client.mixin.PostChainAccessor;
import skybox.overhaul.client.mixin.PostPassAccessor;

/** Adds the precipitation depth-fog chain to the level's frame graph. Render-thread only. */
public final class AtmosphericFogRenderer {
	private static final Identifier POST_EFFECT = Identifier.fromNamespaceAndPath("skybox-overhaul", "precipitation_fog");
	private static final Set<Identifier> ALLOWED_TARGETS = Set.of(PostChain.MAIN_TARGET_ID);
	private static final String UNIFORM_BLOCK = "AtmosphereData";
	private static final int UNIFORM_BYTES = 96;
	private static final int UNIFORM_USAGE = GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST;
	private static final ByteBuffer UNIFORM_DATA = ByteBuffer.allocateDirect(UNIFORM_BYTES).order(ByteOrder.nativeOrder());
	private static final Matrix4f INVERSE_PROJECTION = new Matrix4f();

	private AtmosphericFogRenderer() {}

	public static void addToFrame(FrameGraphBuilder frame, LevelTargetBundle targets, CameraRenderState cameraState) {
		Minecraft minecraft = Minecraft.getInstance();
		if (!SkyboxState.valid || !SkyboxState.isOverworld(minecraft.level)) return;

		float strength = PrecipitationFog.strength(
			SkyboxState.precipitationLevel,
			SkyboxConfig.precipitationFogStrength
		);
		if (strength <= 0.001F) return;

		PostChain chain = minecraft.getShaderManager().getPostChain(POST_EFFECT, ALLOWED_TARGETS);
		if (chain == null) return;

		List<PostPass> passes = ((PostChainAccessor) chain).skybox$getPasses();
		if (passes.isEmpty()) return;

		updateUniform(passes.getFirst(), strength, SkyboxConfig.precipitationFogDistance, cameraState.projectionMatrix);
		RenderTarget mainTarget = minecraft.getMainRenderTarget();
		chain.addToFrame(frame, mainTarget.width, mainTarget.height, targets);
	}

	private static void updateUniform(PostPass pass, float strength, float fogDistance, Matrix4f projection) {
		Map<String, GpuBuffer> uniforms = ((PostPassAccessor) pass).skybox$getCustomUniforms();
		GpuBuffer uniform = uniforms.get(UNIFORM_BLOCK);
		if (uniform == null || uniform.isClosed() || uniform.size() != UNIFORM_BYTES
				|| (uniform.usage() & GpuBuffer.USAGE_COPY_DST) == 0) {
			if (uniform != null && !uniform.isClosed()) uniform.close();
			uniform = RenderSystem.getDevice().createBuffer(
				() -> "Skybox atmospheric fog parameters",
				UNIFORM_USAGE,
				UNIFORM_BYTES
			);
			uniforms.put(UNIFORM_BLOCK, uniform);
		}

		UNIFORM_DATA.clear();
		INVERSE_PROJECTION.set(projection).invert().get(UNIFORM_DATA);
		UNIFORM_DATA.putFloat(SkyboxState.FOG.x)
			.putFloat(SkyboxState.FOG.y)
			.putFloat(SkyboxState.FOG.z)
			.putFloat(1.0F)
			.putFloat(strength)
			.putFloat(Math.max(32.0F, Math.min(512.0F, fogDistance)))
			.putFloat(RenderSystem.getDevice().isZZeroToOne() ? 1.0F : 0.0F)
			.putFloat(0.0F);
		UNIFORM_DATA.flip();
		RenderSystem.getDevice().createCommandEncoder().writeToBuffer(uniform.slice(), UNIFORM_DATA);
	}
}
