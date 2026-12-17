package skybox.overhaul.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType.Skybox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skybox.overhaul.client.cloud.CloudLighting;
import skybox.overhaul.client.config.SkyboxConfig;
import skybox.overhaul.client.sky.NightSky;
import skybox.overhaul.client.sky.PrecipitationFog;
import skybox.overhaul.client.SkyboxState;
import skybox.overhaul.client.sky.BiomeGroups;
import skybox.overhaul.client.sky.BiomeSky;
import skybox.overhaul.client.sky.HorizonHaze;
import skybox.overhaul.client.sky.FogMist;
import skybox.overhaul.client.sky.SkyPalette;
import skybox.overhaul.client.sky.TwilightGlow;

@Mixin(SkyRenderer.class)
public class SkyRendererMixin {
	@Unique
	private NightSky skybox$night;
	@Unique
	private HorizonHaze skybox$haze;
	@Unique
	private TwilightGlow skybox$glow;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void skybox$initNight(TextureManager textureManager, AtlasManager atlasManager, CallbackInfo ci) {
		skybox$night = new NightSky();
		skybox$haze = new HorizonHaze();
		skybox$glow = new TwilightGlow();
	}

	// ponytail: vanilla star buffer is still built, just never drawn; cancel the build if the VRAM matters.
	@Inject(method = "renderStars", at = @At("HEAD"), cancellable = true)
	private void skybox$stars(float starBrightness, PoseStack poseStack, CallbackInfo ci) {
		if (!SkyboxState.isOverworld(Minecraft.getInstance().level)) return; // vanilla stars elsewhere
		skybox$night.render(poseStack, starBrightness);
		ci.cancel();
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void skybox$closeNight(CallbackInfo ci) {
		skybox$night.close();
		skybox$haze.close();
		skybox$glow.close();
	}

	// After the disc (gradient + haze, then our twilight glow), before vanilla sunrise fan / sun / moon / stars.
	@Inject(method = "renderSkyDisc", at = @At("TAIL"))
	private void skybox$haze(int skyColor, CallbackInfo ci) {
		if (!SkyboxState.isOverworld(Minecraft.getInstance().level)) return;
		skybox$haze.render(skyColor);
		skybox$glow.render();
	}

	// Vanilla's sunrise/sunset fan: 16-segment triangle fan, blocky next to the sun. TwilightGlow replaces it.
	@Inject(method = "renderSunriseAndSunset", at = @At("HEAD"), cancellable = true)
	private void skybox$noFan(PoseStack poseStack, float sunAngle, int sunriseAndSunsetColor, CallbackInfo ci) {
		if (SkyboxConfig.hideVanillaFan && SkyboxState.valid && SkyboxState.isOverworld(Minecraft.getInstance().level)) {
			ci.cancel();
		}
	}

	// Sky disc colour (zenith). Fog (horizon) is handled in AtmosphericFogEnvironmentMixin;
	// vanilla's sky shader fades disc -> fog colour toward the horizon = the gradient.
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void skybox$zenith(ClientLevel level, float partialTicks, Camera camera, SkyRenderState state, CallbackInfo ci) {
		if (!SkyboxState.isOverworld(level)) { // Nether / End / custom dimension: vanilla sky colour, nothing of ours
			SkyboxState.lightningFlash = 0.0F;
			SkyboxState.precipitationLevel = 0.0F;
			SkyboxState.skyboxActive = false;
			FogMist.clear();
			return;
		}
		SkyboxState.rainLevel = level.getRainLevel(partialTicks);
		BlockPos cameraPos = camera.blockPosition();
		boolean precipitationBiome = level.getBiome(cameraPos).value()
			.getPrecipitationAt(cameraPos, level.getSeaLevel()) != Biome.Precipitation.NONE;
		SkyboxState.precipitationLevel = PrecipitationFog.isActive(precipitationBiome,
			level.getBrightness(LightLayer.SKY, cameraPos)) ? SkyboxState.rainLevel : 0.0F;
		SkyboxState.thunderLevel = level.getThunderLevel(partialTicks);
		SkyboxState.gameTime = level.getGameTime();
		SkyboxState.skyboxActive = state.skybox != Skybox.NONE && state.skybox != Skybox.END;
		SkyboxState.lightningFlash = CloudLighting.lightningStrength(
			((ClientLevelAccessor) (Object) level).skybox$getSkyFlashTime());
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) {
			FogMist.setHeight(mc.player.blockPosition().getY());
			BiomeSky.update(BiomeGroups.of(level.getBiome(mc.player.blockPosition())));
		}
		if (state.skybox == Skybox.NONE || state.skybox == Skybox.END) {
			SkyboxState.precipitationLevel = 0.0F;
			FogMist.clear();
			return;
		}
		SkyboxState.rainBrightness = state.rainBrightness;
		SkyboxState.sunAngle = state.sunAngle;
		FogMist.strength(SkyboxState.sunAngle, SkyboxState.gameTime, SkyboxState.rainLevel);
		state.skyColor = SkyPalette.sky(state.skyColor, state.sunAngle, level.getRainLevel(partialTicks));
	}
}
