package skybox.overhaul.client.sky;

/**
 * Shared rain/snow fog shaping, palette and time-based biome transitions.
 * Pure Java so its response curves can be checked without Minecraft.
 */
public final class PrecipitationFog {
	private PrecipitationFog() {}

	/** The vanilla sky-light threshold keeps weather fog out of caves and enclosed spaces. */
	private static final int MIN_SKY_LIGHT = 8;
	/** Horizon/terrain fog colours sampled from the Patch 02 snow and rain palettes. */
	private static final int SNOW_HORIZON = 0xB8CADD;
	private static final int RAIN_HORIZON = 0xA0A39D;
	/** Controls how quickly atmospheric sky fog falls off from the world horizon toward the zenith. */
	public static final float SKY_RAY_FALLOFF = 7.5F;

	public static boolean isActive(boolean precipitationBiome, int skyLight) {
		return precipitationBiome && skyLight >= MIN_SKY_LIGHT;
	}

	/** 0..1: precipitation strength multiplied by the user's master setting. */
	public static float strength(float precipitation, float setting) {
		return clamp(precipitation, 0.0F, 1.0F) * clamp(setting, 0.0F, 1.0F);
	}

	/** Mirrors the sky-ray profile in atmospheric_fog.fsh; the horizon matches full-distance terrain fog. */
	public static float skyRayFogAmount(float worldRayY, float strength) {
		float horizonDensity = (float) Math.exp(-Math.max(worldRayY, 0.0F) * SKY_RAY_FALLOFF);
		float opticalDepth = 1.7F * clamp(strength, 0.0F, 1.0F) * (float) Math.pow(horizonDensity, 1.35F);
		return clamp(1.0F - (float) Math.exp(-opticalDepth), 0.0F, 0.82F);
	}

	/**
	 * Blend the real world fog colour toward the weather palette. snowBlend is continuous:
	 * 0 = rain, 1 = snow. This keeps the terrain fog in step with the sky dome while crossing biomes.
	 */
	public static int tintFog(int vanillaColor, float snowBlend, float strength) {
		float blend = clamp(strength, 0.0F, 1.0F);
		if (blend <= 0.0F) return vanillaColor;
		int weatherColor = mix(RAIN_HORIZON, SNOW_HORIZON, clamp(snowBlend, 0.0F, 1.0F));
		return mix(vanillaColor, weatherColor, blend);
	}

	/**
	 * Smoothly moves between exposed precipitation states. A full transition takes 50 game ticks
	 * (2.5 seconds); smoothstep eases in/out and the current value is used as the next start value,
	 * so reversing direction never snaps. The separate visibility and snow channels let rain<->snow
	 * keep the fog present while only its colour changes.
	 */
	public static final class Transition {
		private static final double DURATION_TICKS = 50.0;
		private final Scalar visibility = new Scalar();
		private final Scalar snow = new Scalar();

		public void update(boolean exposed, boolean snowing, double worldTicks) {
			visibility.update(exposed ? 1.0F : 0.0F, worldTicks);
			snow.update(exposed && snowing ? 1.0F : 0.0F, worldTicks);
		}

		public float visibility() {
			return visibility.value;
		}

		public float snowBlend() {
			return snow.value;
		}

		public void reset() {
			visibility.reset();
			snow.reset();
		}

		private static final class Scalar {
			private boolean initialized;
			private float value;
			private float from;
			private float target;
			private double startTicks;
			private double lastTicks;

			private void update(float nextTarget, double nowTicks) {
				if (!initialized || nowTicks < lastTicks - 1.0) {
					initialized = true;
					value = from = target = nextTarget;
					startTicks = lastTicks = nowTicks;
					return;
				}
				// Multiple fog/sky hooks can see slightly different partial ticks in the same frame.
				// Clamp that sub-tick jitter instead of treating it as a world-time reset.
				nowTicks = Math.max(nowTicks, lastTicks);

				value = sample(nowTicks);
				if (Math.abs(nextTarget - target) > 0.0001F) {
					from = value;
					target = nextTarget;
					startTicks = nowTicks;
					value = from;
				}
				value = sample(nowTicks);
				lastTicks = nowTicks;
			}

			private float sample(double nowTicks) {
				float t = clamp((float) ((nowTicks - startTicks) / DURATION_TICKS), 0.0F, 1.0F);
				t = t * t * (3.0F - 2.0F * t);
				return from + (target - from) * t;
			}

			private void reset() {
				initialized = false;
				value = from = target = 0.0F;
				startTicks = lastTicks = 0.0;
			}
		}
	}

	private static int mix(int a, int b, float t) {
		t = clamp(t, 0.0F, 1.0F);
		int out = 0xFF000000;
		for (int shift = 16; shift >= 0; shift -= 8) {
			float ca = (a >> shift) & 0xFF, cb = (b >> shift) & 0xFF;
			out |= Math.round(ca + (cb - ca) * t) << shift;
		}
		return out;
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
		check(near(skyRayFogAmount(0.0F, 1.0F), 1.0F - (float) Math.exp(-1.7F)), "sky fog meets full-distance terrain fog at the horizon");
		check(skyRayFogAmount(0.25F, 1.0F) < skyRayFogAmount(0.0F, 1.0F), "sky fog fades above the horizon");
		check(skyRayFogAmount(1.0F, 1.0F) < 0.001F, "zenith stays almost unaffected");
		check(skyRayFogAmount(0.0F, 0.0F) == 0.0F, "clear weather leaves the sky unchanged");
		check(tintFog(0xFF000000, 1.0F, 1.0F) == 0xFFB8CADD, "snow fog palette endpoint");
		check(tintFog(0xFF000000, 0.0F, 1.0F) == 0xFFA0A39D, "rain fog palette endpoint");
		check(tintFog(0xFF123456, 0.5F, 0.0F) == 0xFF123456, "no weather leaves vanilla fog unchanged");

		Transition transition = new Transition();
		transition.update(true, false, 0.0); // initial rain state
		check(transition.visibility() == 1.0F && transition.snowBlend() == 0.0F, "initial state is immediate");
		transition.update(true, true, 10.0); // cross into snow
		check(near(transition.snowBlend(), 0.0F), "transition starts at current colour");
		transition.update(true, true, 35.0);
		check(near(transition.snowBlend(), 0.5F), "rain-to-snow midpoint");
		transition.update(true, true, 60.0);
		check(near(transition.snowBlend(), 1.0F), "rain-to-snow completes");
		transition.update(true, false, 70.0); // reverse while active
		transition.update(true, false, 95.0);
		check(near(transition.snowBlend(), 0.5F), "snow-to-rain midpoint");
		transition.update(false, false, 100.0); // fade out in a dry biome
		transition.update(false, false, 125.0);
		check(near(transition.visibility(), 0.5F), "fog visibility fades out");
		transition.update(false, false, 150.0);
		check(near(transition.visibility(), 0.0F), "fog visibility reaches zero");
		transition.update(true, true, 160.0);
		transition.update(true, true, 185.0);
		check(near(transition.visibility(), 0.5F) && near(transition.snowBlend(), 0.5F), "fog fades in smoothly");
		transition.update(true, true, 184.5); // another hook observed a slightly earlier partial tick
		check(near(transition.visibility(), 0.5F) && near(transition.snowBlend(), 0.5F), "partial-tick jitter does not reset transition");
		System.out.println("PrecipitationFog OK");
	}

	private static boolean near(float actual, float expected) {
		return Math.abs(actual - expected) < 0.0001F;
	}

	private static void check(boolean ok, String what) {
		if (!ok) throw new AssertionError(what);
	}
}
