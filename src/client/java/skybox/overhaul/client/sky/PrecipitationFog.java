package skybox.overhaul.client.sky;

/**
 * Shared rain/snow fog shaping. Pure Java so its response curve can be checked without Minecraft.
 */
public final class PrecipitationFog {
	private PrecipitationFog() {}

	/** The vanilla sky-light threshold keeps weather fog out of caves and enclosed spaces. */
	private static final int MIN_SKY_LIGHT = 8;

	public static boolean isActive(boolean precipitationBiome, int skyLight) {
		return precipitationBiome && skyLight >= MIN_SKY_LIGHT;
	}

	/** 0..1: precipitation strength multiplied by the user's master setting. */
	public static float strength(float precipitation, float setting) {
		return clamp(precipitation, 0.0F, 1.0F) * clamp(setting, 0.0F, 1.0F);
	}

	/** Vertex brightness: bright at the horizon, gradually darker toward the zenith. */
	public static float shade(float elevationDeg) {
		return 1.0F - 0.42F * smoothstep(-6.0F, 58.0F, elevationDeg);
	}

	/** Soft sky coverage: strongest close to the horizon, fully faded before the zenith. */
	public static float opacity(float elevationDeg) {
		return 0.78F * (1.0F - smoothstep(18.0F, 58.0F, elevationDeg));
	}

	private static float smoothstep(float edge0, float edge1, float value) {
		float t = clamp((value - edge0) / (edge1 - edge0), 0.0F, 1.0F);
		return t * t * (3.0F - 2.0F * t);
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}

	public static void main(String[] args) {
		check(!isActive(false, 15), "no precipitation in biome");
		check(!isActive(true, 7) && isActive(true, 8), "sky exposure threshold");
		check(strength(0.0F, 1.0F) == 0.0F, "clear weather");
		check(strength(1.0F, 0.0F) == 0.0F, "setting disables fog");
		check(strength(0.5F, 0.8F) == 0.4F, "weather scales setting");
		check(shade(0.0F) > shade(30.0F) && shade(30.0F) > shade(58.0F), "horizon to zenith brightness");
		check(opacity(0.0F) > opacity(30.0F) && opacity(30.0F) > opacity(58.0F), "soft vertical fade");
		check(opacity(58.0F) == 0.0F && opacity(90.0F) == 0.0F, "clear zenith");
		float previous = opacity(-18.0F);
		for (float elevation = -17.9F; elevation <= 90.0F; elevation += 0.1F) {
			float current = opacity(elevation);
			check(current <= previous + 1e-5F, "opacity is monotonic at " + elevation);
			check(current >= 0.0F && current <= 0.78F, "opacity range");
			previous = current;
		}
		System.out.println("PrecipitationFog OK");
	}

	private static void check(boolean ok, String what) {
		if (!ok) throw new AssertionError(what);
	}
}
