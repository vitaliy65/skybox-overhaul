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
	/** Per-channel multipliers land on the requested zenith colours without shifting the horizon hue. */
	private static final float[] SNOW_ZENITH_RGB = {130.0F / 184.0F, 152.0F / 202.0F, 181.0F / 221.0F};
	private static final float[] RAIN_ZENITH_RGB = {95.0F / 160.0F, 101.0F / 163.0F, 98.0F / 157.0F};

	public static boolean isActive(boolean precipitationBiome, int skyLight) {
		return precipitationBiome && skyLight >= MIN_SKY_LIGHT;
	}

	/** 0..1: precipitation strength multiplied by the user's master setting. */
	public static float strength(float precipitation, float setting) {
		return clamp(precipitation, 0.0F, 1.0F) * clamp(setting, 0.0F, 1.0F);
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

	/** Per-channel vertex tint: exact palette hue at the horizon, smoothly easing toward its zenith colour. */
	public static int shadeColor(float elevationDeg, boolean snow) {
		float[] zenith = snow ? SNOW_ZENITH_RGB : RAIN_ZENITH_RGB;
		float t = smoothstep(-6.0F, 62.0F, elevationDeg);
		int r = Math.round(255.0F * (1.0F + (zenith[0] - 1.0F) * t));
		int g = Math.round(255.0F * (1.0F + (zenith[1] - 1.0F) * t));
		int b = Math.round(255.0F * (1.0F + (zenith[2] - 1.0F) * t));
		return (r << 16) | (g << 8) | b;
	}

	/**
	 * Per-dome alpha factors for the two-pass colour crossfade. Rain is drawn first, snow second;
	 * this correction keeps their combined opacity constant at the horizon despite alpha blending.
	 */
	public static float rainLayerStrength(float strength, float snowBlend) {
		float amount = clamp(strength, 0.0F, 1.0F);
		float snow = clamp(snowBlend, 0.0F, 1.0F);
		return amount * (1.0F - snow) / Math.max(0.001F, 1.0F - amount * snow * 0.82F);
	}

	public static float snowLayerStrength(float strength, float snowBlend) {
		return clamp(strength, 0.0F, 1.0F) * clamp(snowBlend, 0.0F, 1.0F);
	}

	/** Soft sky coverage: strongest close to the horizon, gradually fading well above the skyline. */
	public static float opacity(float elevationDeg) {
		return 0.82F * (1.0F - smoothstep(25.0F, 70.0F, elevationDeg));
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
		check(near(rainLayerStrength(0.8F, 0.0F), 0.8F), "rain layer endpoint");
		check(near(snowLayerStrength(0.8F, 1.0F), 0.8F), "snow layer endpoint");
		float rainAlpha = opacity(0.0F) * rainLayerStrength(0.8F, 0.5F);
		float snowAlpha = opacity(0.0F) * snowLayerStrength(0.8F, 0.5F);
		float compositeAlpha = rainAlpha + snowAlpha * (1.0F - rainAlpha);
		check(near(compositeAlpha, opacity(0.0F) * 0.8F), "crossfade preserves horizon opacity");
		check(near(snowAlpha / compositeAlpha, 0.5F), "crossfade preserves palette ratio");
		for (int i = 0; i <= 100; i++) {
			float palette = i / 100.0F;
			check(rainLayerStrength(1.0F, palette) <= 1.0F, "rain layer alpha range");
		}
		check(tintFog(0xFF000000, 1.0F, 1.0F) == 0xFFB8CADD, "snow fog palette endpoint");
		check(tintFog(0xFF000000, 0.0F, 1.0F) == 0xFFA0A39D, "rain fog palette endpoint");
		check(tintFog(0xFF123456, 0.5F, 0.0F) == 0xFF123456, "no weather leaves vanilla fog unchanged");
		check(shadeColor(-6.0F, true) == 0xFFFFFF, "snow horizon keeps palette hue");
		check(shadeColor(62.0F, true) == 0xB4C0D1, "snow zenith multiplier");
		check(shadeColor(62.0F, false) == 0x979E9F, "rain zenith multiplier");
		check(opacity(0.0F) > opacity(30.0F) && opacity(30.0F) > opacity(58.0F), "soft vertical fade");
		check(opacity(70.0F) == 0.0F && opacity(90.0F) == 0.0F, "clear zenith");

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

		float previous = opacity(-18.0F);
		for (float elevation = -17.9F; elevation <= 90.0F; elevation += 0.1F) {
			float current = opacity(elevation);
			check(current <= previous + 1e-5F, "opacity is monotonic at " + elevation);
			check(current >= 0.0F && current <= 0.82F, "opacity range");
			previous = current;
		}
		System.out.println("PrecipitationFog OK");
	}

	private static boolean near(float actual, float expected) {
		return Math.abs(actual - expected) < 0.0001F;
	}

	private static void check(boolean ok, String what) {
		if (!ok) throw new AssertionError(what);
	}
}
