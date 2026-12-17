package skybox.overhaul.client;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector4f;
import skybox.overhaul.client.sky.PrecipitationFog;

/** Last fog and weather-transition values (render thread only). */
public final class SkyboxState {
	public static final Vector4f FOG = new Vector4f();
	private static final PrecipitationFog.Transition PRECIPITATION_TRANSITION = new PrecipitationFog.Transition();
	/** Clear-weather sky layers fade with precipitation; the depth-based weather pass uses precipitationLevel. */
	public static float rainBrightness = 1.0F;
	/** Vanilla sun angle in radians (0 = noon), for the twilight glow. */
	public static float sunAngle;
	/** Actual weather strength: 0 = clear, 1 = full rain. */
	public static float rainLevel;
	/** Rain/snow strength after the smooth exposed-biome transition; drives the depth fog pass. */
	public static float precipitationLevel;
	/** 0 = rain palette, 1 = snow palette; smoothly interpolated across biome borders. */
	public static float snowBlend;
	/** 0..1 fade for entering/leaving exposed precipitation biomes. */
	public static float precipitationVisibility;
	/** Thunderstorm strength: 0 = none, 1 = full thunder (clouds go much darker). */
	public static float thunderLevel;
	/** World clock in ticks, for time-based effects that must not depend on frame rate (morning fog). */
	public static long gameTime;
	/** False in dimensions without our sky (Nether, End, no sky): morning fog stays off there. */
	public static boolean skyboxActive;
	/** 0..1 pulse from vanilla lightning; zero when the player has hidden sky flashes. */
	public static float lightningFlash;
	public static boolean valid;

	/**
	 * Update weather visibility and palette from the camera biome. The transition uses world ticks,
	 * so its 2.5-second duration is independent of frame rate and is shared by terrain fog and sky.
	 */
	public static void updatePrecipitation(ClientLevel level, Camera camera, float partialTicks) {
		if (!isOverworld(level)) {
			clearPrecipitation();
			return;
		}

		rainLevel = level.getRainLevel(partialTicks);
		BlockPos pos = camera.blockPosition();
		Biome.Precipitation type = level.getBiome(pos).value().getPrecipitationAt(pos, level.getSeaLevel());
		int skyLight = level.getBrightness(LightLayer.SKY, pos);
		boolean submerged = camera.getFluidInCamera() != FogType.NONE;
		boolean exposed = !submerged && PrecipitationFog.isActive(type != Biome.Precipitation.NONE, skyLight);
		PRECIPITATION_TRANSITION.update(exposed, type == Biome.Precipitation.SNOW, level.getGameTime() + partialTicks);

		precipitationVisibility = PRECIPITATION_TRANSITION.visibility();
		snowBlend = PRECIPITATION_TRANSITION.snowBlend();
		precipitationLevel = clamp(rainLevel) * precipitationVisibility;
	}

	/** Reset after leaving the Overworld or entering a dimension without a sky. */
	public static void clearPrecipitation() {
		PRECIPITATION_TRANSITION.reset();
		precipitationVisibility = 0.0F;
		precipitationLevel = 0.0F;
		snowBlend = 0.0F;
	}

	/** The mod only touches the Overworld (not the Nether, the End or any custom dimension): everything it draws or recolours is gated by this. */
	public static boolean isOverworld(ClientLevel level) {
		return level != null && level.dimension() == Level.OVERWORLD;
	}

	private static float clamp(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	private SkyboxState() {}
}
