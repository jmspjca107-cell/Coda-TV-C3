package com.coda.tv;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.util.LruCache;

/**
 * Port of Coda's ArtworkPalette.swift:
 * Downsamples artwork to 10x10 and computes saturation + mid-brightness weighted
 * circular mean hue to produce cohesive deep-ambient fluid background colors.
 */
final class ArtworkPalette {
    static final class Colors {
        final int primary;
        final int secondary;
        final int accent;
        final int deepBg;

        Colors(int primary, int secondary, int accent, int deepBg) {
            this.primary = primary;
            this.secondary = secondary;
            this.accent = accent;
            this.deepBg = deepBg;
        }

        static final Colors FALLBACK = new Colors(
            Color.rgb(34, 62, 118),
            Color.rgb(18, 28, 56),
            Color.rgb(58, 134, 255),
            Color.rgb(10, 14, 24)
        );
    }

    private static final LruCache<String, Colors> CACHE = new LruCache<>(128);

    static Colors extract(Bitmap bitmap, String cacheKey) {
        if (cacheKey != null && !cacheKey.isEmpty()) {
            Colors cached = CACHE.get(cacheKey);
            if (cached != null) return cached;
        }
        if (bitmap == null || bitmap.isRecycled()) return Colors.FALLBACK;
        Colors computed = compute(bitmap);
        if (cacheKey != null && !cacheKey.isEmpty()) {
            CACHE.put(cacheKey, computed);
        }
        return computed;
    }

    private static Colors compute(Bitmap source) {
        try {
            Bitmap tiny = Bitmap.createScaledBitmap(source, 10, 10, true);
            int[] pixels = new int[100];
            tiny.getPixels(pixels, 0, 10, 0, 0, 10, 10);
            if (tiny != source) tiny.recycle();

            double sinSum = 0;
            double cosSum = 0;
            double weightSum = 0;
            double satSum = 0;
            double brightSum = 0;
            float[] hsv = new float[3];

            for (int pixel : pixels) {
                if (Color.alpha(pixel) < 26) continue;
                Color.colorToHSV(pixel, hsv);
                float h = hsv[0] / 360f;
                float s = hsv[1];
                float v = hsv[2];
                double weight = Math.max(0.01, s * (1.0 - Math.abs(v - 0.55)));
                double angle = h * 2.0 * Math.PI;
                sinSum += Math.sin(angle) * weight;
                cosSum += Math.cos(angle) * weight;
                satSum += s * weight;
                brightSum += v * weight;
                weightSum += weight;
            }

            if (weightSum <= 0.0001) return Colors.FALLBACK;

            double hue = Math.atan2(sinSum, cosSum) / (2.0 * Math.PI);
            if (hue < 0) hue += 1.0;
            float deg = (float) (hue * 360.0);
            float sat = (float) Math.min((satSum / weightSum) * 1.18, 0.76);
            float bright = (float) (brightSum / weightSum);

            int primary = Color.HSVToColor(new float[]{
                deg,
                sat,
                clamp(bright, 0.30f, 0.50f)
            });
            int secondary = Color.HSVToColor(new float[]{
                (deg + 24f) % 360f,
                Math.min(sat * 1.12f, 0.82f),
                clamp(bright * 0.54f, 0.14f, 0.28f)
            });
            int accent = Color.HSVToColor(new float[]{
                (deg + 338f) % 360f,
                Math.max(0.45f, Math.min(sat * 1.25f, 0.88f)),
                clamp(bright * 1.25f, 0.58f, 0.88f)
            });
            int deepBg = Color.HSVToColor(new float[]{
                deg,
                Math.min(sat * 0.85f, 0.55f),
                clamp(bright * 0.22f, 0.06f, 0.12f)
            });
            return new Colors(primary, secondary, accent, deepBg);
        } catch (Throwable ignored) {
            return Colors.FALLBACK;
        }
    }

    static int lerpColor(int from, int to, float t) {
        float k = clamp(t, 0f, 1f);
        int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * k);
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * k);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * k);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * k);
        return Color.argb(a, r, g, b);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
