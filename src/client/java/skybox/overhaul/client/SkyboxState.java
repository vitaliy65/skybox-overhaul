package skybox.overhaul.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.joml.Vector4f;

/** Last fog values vanilla computed this frame (render thread only). */
public final class SkyboxState {
	public static final Vector4f FOG = new Vector4f();
	/** Clear-weather sky layers fade with precipitation; the separate weather dome uses precipitationLevel. */
	public static float rainBrightness = 1.0F;
	/** Vanilla sun angle in radians (0 = noon), for the twilight glow. */
	public static float sunAngle;
	/** Actual weather strength: 0 = clear, 1 = full rain. */
	public static float rainLevel;
	/** Rain/snow strength only in a precipitation biome with sufficient sky light (not caves/indoors). */
	public static float precipitationLevel;
	/** Thunderstorm strength: 0 = none, 1 = full thunder (clouds go much darker). */
	public static float thunderLevel;
	/** World clock in ticks, for time-based effects that must not depend on frame rate (morning fog). */
	public static long gameTime;
	/** False in dimensions without our sky (Nether, End, no sky): morning fog stays off there. */
	public static boolean skyboxActive;
	/** 0..1 pulse from vanilla lightning; zero when the player has hidden sky flashes. */
	public static float lightningFlash;
	public static boolean valid;

	/** The mod only touches the Overworld (not the Nether, the End or any custom dimension): everything it draws or recolours is gated by this. */
	public static boolean isOverworld(ClientLevel level) {
		return level != null && level.dimension() == Level.OVERWORLD;
	}

	private SkyboxState() {}
}
