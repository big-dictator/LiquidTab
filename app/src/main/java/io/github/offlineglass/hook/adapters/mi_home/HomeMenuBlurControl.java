package io.github.offlineglass.hook.adapters.mi_home;

import java.util.Locale;

/** Menu-only UI scale. Persisted values remain real dp, never slider position. */
public final class HomeMenuBlurControl {
    private HomeMenuBlurControl() {}
    private static float bounded(float value, float maximum) {
        return Float.isFinite(value) ? Math.max(0f, Math.min(maximum, value)) : 0f;
    }
    public static float progressFromRadius(float radiusDp) {
        return (float) Math.cbrt(bounded(radiusDp, 100f) / 100.0);
    }
    public static float radiusFromProgress(float progress) {
        double p = bounded(progress, 1f);
        return Math.round(1000.0 * p * p * p) / 10f;
    }
    public static String label(float progress) {
        return String.format(Locale.ROOT, "%.1f dp", radiusFromProgress(progress));
    }
    public static int centiDp(float radiusDp) {
        return Math.round(bounded(radiusDp, 100f) * 100f);
    }
}
