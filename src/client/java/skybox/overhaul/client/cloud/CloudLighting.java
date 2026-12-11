package skybox.overhaul.client.cloud;

import skybox.overhaul.client.sky.GlowLayers;

/** Lighting values packed into the existing 44-byte CloudInfo block without extending its UBO. */
public final class CloudLighting {
    private CloudLighting() {}

    /** Share of the evening cloud tint that the morning gets. */
    private static final float DAWN_STRENGTH = 0.65F;

    /** World-X direction of the low sun: east at sunrise (+X), west at sunset (-X). */
    public static float sunSideX(float sunAngle) {
        return GlowLayers.sunInWest(sunAngle) ? -1.0F : 1.0F;
    }

    /** Sun phase 0..1: 1 = sun at/above 2 deg (beige -> gold), 0 = 12 deg below (deep blue-violet). Same at dawn and dusk; clouds.vsh cools the dawn colours. */
    public static float sunWarmth(float sunAngle) {
        return smoothstep(-12.0F, 2.0F, GlowLayers.sunElevationDeg(sunAngle));
    }

    /** Evening glow is stronger; morning is the same but weaker (DAWN_STRENGTH). */
    public static float twilightStrength(float sunAngle, float rain) {
        float elevation = GlowLayers.sunElevationDeg(sunAngle);
        float gold = GlowLayers.weight(GlowLayers.ALL[0], elevation);
        float orange = GlowLayers.weight(GlowLayers.ALL[1], elevation);
        float pink = GlowLayers.weight(GlowLayers.ALL[2], elevation);
        float violet = GlowLayers.weight(GlowLayers.ALL[3], elevation);
        float strength = Math.max(gold,
                Math.max(orange * 0.90F, Math.max(pink * 0.84F, violet * 0.96F)));
        if (sunSideX(sunAngle) > 0.0F) strength *= DAWN_STRENGTH;
        strength *= 0.94F * (1.0F - clamp01(rain) * 0.78F);
        return clamp01(strength);
    }

    /** Subtle moon fill at night, strongest on clear nights. */
    public static float moonlightStrength(float sunAngle, float rain) {
        float elevation = GlowLayers.sunElevationDeg(sunAngle);
        return clamp01(smoothstep(8.0F, 28.0F, -elevation) * 0.20F * (1.0F - clamp01(rain) * 0.88F));
    }

    /** Minecraft's short sky flash timer is 0 when inactive and 2 at the brightest frame. */
    public static float lightningStrength(int skyFlashTime) {
        return clamp01(skyFlashTime * 0.5F);
    }

    /**
     * CloudInfo is 44 bytes in 26.3: CloudColor (0..15), CloudOffset (16..27), CellSize (32..43).
     * Offset 28 is the only spare float, so ALL custom cloud parameters go there and CloudColor.a stays a plain
     * 0..1 alpha. (Packing lighting into CloudColor.a made shader packs, which replace our shader and read
     * that word as ordinary alpha, see a value in [1, 2) = 100% opaque clouds and no working opacity.)
     *
     * Layout of the word. It is built from independent sections OR-ed together by word(); the shader
     * (clouds.vsh, "decode") mirrors this table:
     *
     *   LIGHTING (packLightingBits)
     *     bit 31       sun side: 1 = west (-X, sunset), 0 = east (+X, sunrise)
     *     bits 16..21  warmth     (6 bit)
     *     bits 10..15  twilight   (6 bit)
     *     bits  5..9   moonlight  (5 bit)
     *     bits  0..4   lightning  (5 bit)
     *   SHAPE / STYLE (packShapeBits)
     *     bit  22      fade-out style flag
     *     bits 23..28  thickness code = thickness * THICKNESS_STEPS (0 = unset -> 1.0x); lives in the float's
     *                  exponent field, which is safe because bit 29 is always set and bit 30 always clear:
     *                  exponent = 64..127 = never 0 (denormal) or 255 (inf/NaN), so the word is a normal finite float
     *     bit  29      guard, always 1
     *
     * The word is full. A new parameter either shrinks a channel above or needs another UBO word.
     */
    public static final int FADE_OUT_BIT = 0x00400000;
    private static final int EXPONENT_GUARD_BIT = 0x20000000;
    private static final int THICKNESS_SHIFT = 23;
    /** Thickness code steps per 1.0x: code 21 = 1.0x, 63 = 3.0x. */
    public static final float THICKNESS_STEPS = 21.0F;
    public static final float THICKNESS_MIN = 0.25F;
    public static final float THICKNESS_MAX = 3.0F;

    public static int packLightingBits(float sunAngle, float twilight, float moonlight, float lightning) {
        int west = sunSideX(sunAngle) < 0.0F ? 1 : 0;
        int warmth = Math.round(clamp01(sunWarmth(sunAngle)) * 63.0F);
        int t = Math.round(clamp01(twilight) * 63.0F);
        int moon = Math.round(clamp01(moonlight) * 31.0F);
        int flash = Math.round(clamp01(lightning) * 31.0F);
        return (west << 31) | (warmth << 16) | (t << 10) | (moon << 5) | flash;
    }

    /** Cloud shape/style parameters, identical for every layer. Thickness is clamped to THICKNESS_MIN..MAX. */
    public static int packShapeBits(float thickness, boolean fadeOut) {
        float clamped = Math.max(THICKNESS_MIN, Math.min(THICKNESS_MAX, thickness));
        int code = Math.round(clamped * THICKNESS_STEPS);
        return EXPONENT_GUARD_BIT | (code << THICKNESS_SHIFT) | (fadeOut ? FADE_OUT_BIT : 0);
    }

    /** Joins the sections into the float written at CloudInfo offset 28. Use lightingBits = 0 while the sky state is not valid. */
    public static float word(int lightingBits, int shapeBits) {
        return Float.intBitsToFloat(lightingBits | shapeBits);
    }

    /** Final cloud alpha 0..1: the colour's own alpha scaled by an opacity factor, kept as a float (no 8-bit rounding). */
    public static float alphaWithOpacity(int argb, float opacity) {
        return ((argb >>> 24) & 0xFF) / 255.0F * clamp01(opacity);
    }

    public static float stormCap(float rain, float thunder) {
        return (1.0F - 0.38F * clamp01(rain)) * (1.0F - 0.76F * clamp01(thunder));
    }

    public static int stormShade(int argb, float rain, float thunder) {
        float red = (argb >>> 16) & 0xFF;
        float green = (argb >>> 8) & 0xFF;
        float blue = argb & 0xFF;
        float luminance = (0.30F * red + 0.59F * green + 0.11F * blue) / 255.0F;
        float cap = stormCap(rain, thunder);
        if (luminance > cap) {
            float scale = cap / luminance;
            red *= scale; green *= scale; blue *= scale; luminance = cap;
        }
        float cool = 0.35F * clamp01(Math.max(rain, thunder));
        float targetLuminance = (0.30F * 105.0F + 0.59F * 116.0F + 0.11F * 132.0F) / 255.0F;
        float k = luminance / targetLuminance;
        red += (105.0F * k - red) * cool;
        green += (116.0F * k - green) * cool;
        blue += (132.0F * k - blue) * cool;
        return (argb & 0xFF000000) | (to255(red) << 16) | (to255(green) << 8) | to255(blue);
    }

    public static float[] stormCover(float rain, float thunder, float amount) {
        float a = clamp01(amount);
        return new float[] { a * 0.85F * smoothstep(0.10F, 0.85F, rain),
                a * 0.92F * smoothstep(0.05F, 0.85F, thunder) };
    }

    private static int to255(float value) { return Math.max(0, Math.min(255, Math.round(value))); }

    public static int applyOpacity(int argb, float opacity) {
        int alpha = (argb >>> 24) & 0xFF;
        int adjustedAlpha = Math.round(alpha * clamp01(opacity));
        return (argb & 0x00FFFFFF) | (adjustedAlpha << 24);
    }

    private static float smoothstep(float edge0, float edge1, float value) {
        float t = clamp01((value - edge0) / (edge1 - edge0));
        return t * t * (3.0F - 2.0F * t);
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    public static void main(String[] args) {
        float sunrise = (float) (Math.PI * 1.5);
        float sunset = (float) (Math.PI * 0.5);
        check(sunSideX(sunrise) > 0.0F, "sunrise points east");
        check(sunSideX(sunset) < 0.0F, "sunset points west");
        check(twilightStrength(0.0F, 0.0F) == 0.0F, "noon is neutral");
        check(twilightStrength((float) Math.PI, 0.0F) == 0.0F, "midnight is neutral");
        check(twilightStrength(sunset, 0.0F) > twilightStrength(sunrise, 0.0F), "sunset glow exceeds dawn");
        float lateSunset = sunset + (float) Math.toRadians(15.0);
        check(twilightStrength(lateSunset, 0.0F) > 0.25F, "violet afterglow remains visible below horizon");
        check(twilightStrength(sunset, 1.0F) < twilightStrength(sunset, 0.0F), "rain softens sunset light");
        check(Math.abs(sunWarmth(sunrise) - sunWarmth(sunset)) < 1e-4F && sunWarmth(sunset) > sunWarmth(sunset + (float) Math.toRadians(8.0)), "same phase at dawn and dusk, falls below the horizon");
        check(moonlightStrength((float) Math.PI, 0.0F) > 0.19F, "moonlight at midnight");
        check(moonlightStrength(0.0F, 0.0F) == 0.0F, "no moonlight at noon");
        check(moonlightStrength((float) Math.PI, 1.0F) < moonlightStrength((float) Math.PI, 0.0F), "rain dims moonlight");
        check(lightningStrength(0) == 0.0F && lightningStrength(2) == 1.0F, "short lightning pulse");
        float lateSunAngle = sunset;
        int light = packLightingBits(lateSunAngle, 0.25F, 0.5F, 1.0F);
        check((light >>> 31) == 1, "sunset = west bit set");
        check((packLightingBits(sunrise, 0.0F, 0.0F, 0.0F) >>> 31) == 0, "sunrise = east bit clear");
        check(((light >>> 16) & 0x3F) == Math.round(sunWarmth(lateSunAngle) * 63.0F), "packed warmth channel");
        check(((light >>> 10) & 0x3F) == Math.round(0.25F * 63.0F), "packed twilight channel");
        check(((light >>> 5) & 0x1F) == Math.round(0.5F * 31.0F), "packed moon channel");
        check((light & 0x1F) == 31, "packed lightning channel");
        int allLight = packLightingBits(sunset, 1.0F, 1.0F, 1.0F);
        check((allLight & 0x7FC00000) == 0, "lighting never touches shape bits");

        for (float thickness : new float[] {0.0F, THICKNESS_MIN, 0.5F, 1.0F, 2.0F, THICKNESS_MAX, 99.0F}) {
            for (boolean fade : new boolean[] {false, true}) {
                for (int lightBits : new int[] {0, allLight, light}) {
                    int bits = Float.floatToRawIntBits(word(lightBits, packShapeBits(thickness, fade)));
                    int exponent = (bits >>> 23) & 0xFF;
                    check(exponent >= 64 && exponent <= 127, "word is always a normal finite float");
                    float decoded = ((bits >>> 23) & 0x3F) / THICKNESS_STEPS;
                    float expected = Math.max(THICKNESS_MIN, Math.min(THICKNESS_MAX, thickness));
                    check(Math.abs(decoded - expected) <= 0.5F / THICKNESS_STEPS + 1e-5F, "thickness round trip " + thickness);
                    check(((bits & FADE_OUT_BIT) != 0) == fade, "fade-out flag round trip");
                    check((bits & 0x003FFFFF) == (lightBits & 0x003FFFFF) && (bits >>> 31) == (lightBits >>> 31),
                            "shape bits leave lighting intact");
                }
            }
        }
        check(((Float.floatToRawIntBits(word(0, packShapeBits(1.0F, false))) >>> 23) & 0x3F) == 21, "1.0x = code 21");
        check(alphaWithOpacity(0xFF000000, 1.0F) == 1.0F && alphaWithOpacity(0xFF000000, 0.0F) == 0.0F, "alpha range");
        check(Math.abs(alphaWithOpacity(0x80000000, 0.5F) - 0.25F * (128.0F / 127.5F)) < 1e-4F, "alpha scales linearly");
        check(applyOpacity(0x80ABCDEF, 0.5F) == 0x40ABCDEF, "opacity preserves RGB");
        System.out.println("CloudLighting OK");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
