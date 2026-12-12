package skybox.overhaul.client.sky;

import skybox.overhaul.client.config.SkyboxConfig;

/**
 * Sun height + solar side -> sky colours. s = sin(sun elevation) = cos(vanilla sun angle):
 * 1 noon, 0 horizon, -1 midnight. Horizon colour feeds fog and zenith colour feeds the sky disc.
 * Sunrise has its own cool palette; sunset keeps the warmer palette for a wider elevation range.
 * Pure Java on purpose: self-check with  java -ea SkyPalette.java
 */
public final class SkyPalette {
	private static final float[] S = {1.00F, 0.50F, 0.30F, 0.15F, 0.05F, -0.02F, -0.09F, -0.18F, -0.32F, -1.00F};
	// descending s: noon, day, afternoon, golden hour, sunset approach, sun just set, civil end, nautical, astronomical, night
	// = sun elevation 90, 30, 17, 9, 3, -1, -5, -10, -19, -90 deg.
	// Real-sky keys (day and night unchanged). Sources: sun-altitude table MedAfkir/omarchy-salat#21 (zenith/horizon at
	// -18..90 deg), 16-phase twilight table thalida.com sky-gradient, golden-hour ramps (designyourway.net, adrian-dev.fr),
	// physics: Zagury "The Color of the Sky" (twilight zenith stays blue, pink/red only on the horizon), Lynch antitwilight.
	// Rule: warm colours live on the HORIZON only; the zenith stays blue -> indigo -> black. Fog = horizon colour.
	private static final int[] HORIZON   = {0xBFDDFF, 0xCFE3FA, 0xE8D8C0, 0xF8B864, 0xF59A50, 0xE0664A, 0x8E5272, 0x3A3266, 0x232452, 0x16224C};
	// Dawn: same physics, cleaner air -> cooler: peach -> coral -> dusty pink -> lilac -> blue.
	private static final int[] DAWN_HORIZON = {0xBFDDFF, 0xCFE3FA, 0xDCE4F0, 0xF6CBA0, 0xF0A078, 0xE08C7C, 0x9A6A8C, 0x453E78, 0x242A58, 0x16224C};
	private static final int[] ZENITH    = {0x3F86EE, 0x4F90EE, 0x4A82D8, 0x3E68B8, 0x39529C, 0x2F3C88, 0x1F2858, 0x151C46, 0x0A0E2A, 0x050818};
	private static final int[] DAWN_ZENITH = {0x3F86EE, 0x4F90EE, 0x5A94DC, 0x4F88D2, 0x4468B0, 0x34508F, 0x24336C, 0x182450, 0x0B1030, 0x050818};

	private SkyPalette() {}

	/** Fog colour: vanilla blended toward the directional palette's horizon colour, then the biome tint on top. */
	public static int fog(int vanilla, float sunAngleRad, float rain) {
		int palette = mix(vanilla, sampleForTime(HORIZON, DAWN_HORIZON, sunAngleRad), SkyboxConfig.paletteStrength * (1.0F - rain));
		return BiomeSky.tint(palette, true, sunAngleRad, rain);
	}

	/** Sky disc colour: vanilla blended toward the directional palette's zenith colour, then the biome tint on top. */
	public static int sky(int vanilla, float sunAngleRad, float rain) {
		int palette = mix(vanilla, sampleForTime(ZENITH, DAWN_ZENITH, sunAngleRad), SkyboxConfig.paletteStrength * (1.0F - rain));
		return BiomeSky.tint(palette, false, sunAngleRad, rain);
	}

	/** 0..1 dawn haze boost, strongest while the sun is just below/above the eastern horizon. */
	public static float dawnStrength(float sunAngleRad) {
		if (Math.sin(sunAngleRad) > 0.0F) return 0.0F; // west = evening
		float elevation = (float) Math.toDegrees(Math.asin(clamp((float) Math.cos(sunAngleRad), -1.0F, 1.0F)));
		return smoothstep(-20.0F, -11.0F, elevation) * (1.0F - smoothstep(8.0F, 18.0F, elevation));
	}

	private static int sampleForTime(int[] sunsetColors, int[] dawnColors, float sunAngleRad) {
		float s = clamp((float) Math.cos(sunAngleRad), -1.0F, 1.0F);
		if (Math.sin(sunAngleRad) > 0.0F) {
			// Compress the effective solar elevation around the horizon: warm colours start earlier
			// and the orange-to-violet afterglow lasts longer. The warp fades to 1 at noon (s = 0.5 and up)
			// and at midnight (s = -1), so there is no colour pop where it switches on or the day wraps.
			s *= 1.0F - 0.10F * (1.0F - smoothstep(0.30F, 0.50F, s)) * smoothstep(-1.0F, -0.45F, s);
			return sample(sunsetColors, s);
		}

		int normal = sample(sunsetColors, s);
		// No fade-out on the high side: dawn and normal palettes share the s >= 0.5 keys, so they meet there.
		float dawn = smoothstep(-20.0F, -11.0F, (float) Math.toDegrees(Math.asin(s)));
		return dawn <= 0.0F ? normal : mix(normal, sample(dawnColors, s), dawn);
	}

	private static int sample(int[] colors, float s) {
		int i = 0;
		while (s < S[i + 1]) i++; // s >= -1 == S[last], never overruns
		return mix(colors[i + 1], colors[i], (s - S[i + 1]) / (S[i] - S[i + 1]));
	}

	/** Per-channel lerp, result always opaque. */
	static int mix(int a, int b, float t) {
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
		check(sample(ZENITH, 1.0F) == 0xFF3F86EE, "noon zenith");
		check(sample(HORIZON, -1.0F) == 0xFF16224C, "midnight horizon");
		check(fog(0x123456, 0.0F, 1.0F) == 0xFF123456, "rain = vanilla");
		check(mix(0x000000, 0xFFFFFF, 0.5F) == 0xFF808080, "mix midpoint");
		float sunrise = (float) (Math.PI * 1.5);
		float sunset = (float) (Math.PI * 0.5);
		check(dawnStrength(sunrise) > 0.9F, "dawn mist around sunrise");
		check(dawnStrength(sunset) == 0.0F, "no dawn mist at sunset");
		check(sampleForTime(HORIZON, DAWN_HORIZON, sunrise) != sampleForTime(HORIZON, DAWN_HORIZON, sunset), "dawn differs from sunset");
		float eps = 1e-4F; // no colour pops where the warp starts (s = 0.5) or the day wraps (midnight, noon)
		for (float a : new float[] {(float) Math.PI, 0.0F, (float) Math.acos(0.5)}) {
			check(maxDelta(sampleForTime(HORIZON, DAWN_HORIZON, a - eps), sampleForTime(HORIZON, DAWN_HORIZON, a + eps)) <= 2, "horizon pop at " + a);
			check(maxDelta(sampleForTime(ZENITH, DAWN_ZENITH, a - eps), sampleForTime(ZENITH, DAWN_ZENITH, a + eps)) <= 2, "zenith pop at " + a);
		}
		for (float a = 0; a < 6.3F; a += 0.01F) {
			check((sky(0x78A7FF, a, 0.0F) >>> 24) == 0xFF && (fog(0xC0D8FF, a, 0.3F) >>> 24) == 0xFF, "sweep " + a);
		}
		System.out.println("SkyPalette OK");
	}

	private static int maxDelta(int a, int b) {
		int d = 0;
		for (int shift = 16; shift >= 0; shift -= 8) d = Math.max(d, Math.abs(((a >> shift) & 0xFF) - ((b >> shift) & 0xFF)));
		return d;
	}

	private static void check(boolean ok, String what) {
		if (!ok) throw new AssertionError(what);
	}
}
