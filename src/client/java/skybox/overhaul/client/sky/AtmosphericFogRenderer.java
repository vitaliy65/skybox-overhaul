package skybox.overhaul.client.sky;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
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
import org.slf4j.Logger;
import skybox.overhaul.client.SkyboxState;
import skybox.overhaul.client.config.SkyboxConfig;
import skybox.overhaul.client.mixin.PostChainAccessor;
import skybox.overhaul.client.mixin.PostPassAccessor;

/** Adds the precipitation depth-fog chain to the level's frame graph. Render-thread only. */
public final class AtmosphericFogRenderer {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final Identifier POST_EFFECT = Identifier.fromNamespaceAndPath("skybox-overhaul", "precipitation_fog");
	private static final Set<Identifier> ALLOWED_TARGETS = Set.of(PostChain.MAIN_TARGET_ID);
	private static final String UNIFORM_BLOCK = "AtmosphereData";
	private static final int UNIFORM_BYTES = 160;
	private static final int UNIFORM_USAGE = GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE;
	private static final Matrix4f INVERSE_PROJECTION = new Matrix4f();
	private static final Matrix4f INVERSE_VIEW_ROTATION = new Matrix4f();
	private static boolean failureLogged;

	private AtmosphericFogRenderer() {}

	public static void addToFrame(FrameGraphBuilder frame, LevelTargetBundle targets, CameraRenderState cameraState) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null || !SkyboxState.isOverworld(minecraft.level)
				|| !SkyboxState.valid || cameraState == null) return;

		float strength = PrecipitationFog.strength(
			SkyboxState.precipitationLevel,
			SkyboxConfig.precipitationFogStrength
		);
		if (strength <= 0.001F) return;

		RenderTarget mainTarget = minecraft.getMainRenderTarget();
		if (!mainTarget.useDepth || mainTarget.getDepthTexture() == null
				|| mainTarget.width <= 0 || mainTarget.height <= 0) {
			logFailure("The main render target has no usable depth attachment", null);
			return;
		}

		try {
			PostChain chain = minecraft.getShaderManager().getPostChain(POST_EFFECT, ALLOWED_TARGETS);
			if (chain == null) throw new IllegalStateException("Missing post effect: " + POST_EFFECT);
			List<PostPass> passes = ((PostChainAccessor) chain).skybox$getPasses();
			if (passes.isEmpty()) throw new IllegalStateException("Post effect has no passes: " + POST_EFFECT);

			updateUniform(
				passes.getFirst(),
				strength,
				SkyboxConfig.precipitationFogDistance,
				cameraState.projectionMatrix,
				cameraState.viewRotationMatrix
			);
			chain.addToFrame(frame, mainTarget.width, mainTarget.height, targets);
			failureLogged = false;
		} catch (RuntimeException exception) {
			logFailure("Failed to add the precipitation fog post-chain to the level frame graph", exception);
		}
	}

	private static void logFailure(String message, Throwable cause) {
		if (failureLogged) return;
		if (cause == null) LOGGER.error(message);
		else LOGGER.error(message, cause);
		failureLogged = true;
	}

	/** JOML's indexed matrix write does not advance ByteBuffer.position(). */
	private static void putMatrix(ByteBuffer data, Matrix4f matrix) {
		int offset = data.position();
		matrix.get(offset, data);
		data.position(offset + 16 * Float.BYTES);
	}

	private static void updateUniform(
			PostPass pass,
			float strength,
			float fogDistance,
			Matrix4f projection,
			Matrix4f viewRotation) {
		Map<String, GpuBuffer> uniforms = ((PostPassAccessor) pass).skybox$getCustomUniforms();
		GpuBuffer uniform = uniforms.get(UNIFORM_BLOCK);
		if (uniform == null || uniform.isClosed() || uniform.size() != UNIFORM_BYTES
				|| (uniform.usage() & GpuBuffer.USAGE_MAP_WRITE) == 0) {
			GpuBuffer previous = uniform;
			uniform = RenderSystem.getDevice().createBuffer(
				() -> "Skybox atmospheric fog parameters",
				UNIFORM_USAGE,
				UNIFORM_BYTES
			);
			uniforms.put(UNIFORM_BLOCK, uniform);
			if (previous != null && !previous.isClosed()) previous.close();
		}

		try (GpuBuffer.MappedView mapped = RenderSystem.getDevice().createCommandEncoder().mapBuffer(uniform, false, true)) {
			ByteBuffer data = mapped.data().order(ByteOrder.nativeOrder());
			data.clear();
			putMatrix(data, INVERSE_PROJECTION.set(projection).invert());
			data.putFloat(SkyboxState.FOG.x)
				.putFloat(SkyboxState.FOG.y)
				.putFloat(SkyboxState.FOG.z)
				.putFloat(1.0F)
				.putFloat(strength)
				.putFloat(Math.max(32.0F, Math.min(512.0F, fogDistance)))
				.putFloat(RenderSystem.getDevice().isZZeroToOne() ? 1.0F : 0.0F)
				.putFloat(PrecipitationFog.SKY_RAY_FALLOFF);
			putMatrix(data, INVERSE_VIEW_ROTATION.set(viewRotation).invert());
			if (data.position() != UNIFORM_BYTES) {
				throw new IllegalStateException("AtmosphereData wrote " + data.position() + " bytes; expected " + UNIFORM_BYTES);
			}
		}
	}
}
