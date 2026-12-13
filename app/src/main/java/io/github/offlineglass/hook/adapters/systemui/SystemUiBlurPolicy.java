package io.github.offlineglass.hook.adapters.systemui;

public final class SystemUiBlurPolicy {
    private SystemUiBlurPolicy() {}
    public static int scaledRadius(int nativeRequest, float fraction) {
        float value = Float.isFinite(fraction) ? Math.max(0f, Math.min(1f, fraction)) : 1f;
        return Math.round(Math.max(0, nativeRequest) * value);
    }

    /** The shade rounds each maximum first, then truncates the animated radius.
     * Freeze the originating panel, since it may switch off behind the modal. */
    public static final class NotificationInput {
        private final int background, small, large;
        private final float blurRatio, glassRatio, scale;

        public NotificationInput(int background, int small, int large, float blurRatio, float glassRatio, float scale) {
            this.background = background;
            this.small = small;
            this.large = large;
            this.blurRatio = blurRatio;
            this.glassRatio = glassRatio;
            this.scale = scale;
        }

        public int radius(int channel, int original, float fraction, float progress) {
            // A zero request clears that channel, including both glass channels
            // on the classic material and all channels on dismissal.
            if (original <= 0 || !Float.isFinite(progress) || progress <= 0f) return 0;
            int maximum = channel == 0 ? background : channel == 1 ? small : large;
            float ratio = channel == 0 ? blurRatio : glassRatio;
            return (int) (scaledRadius(maximum, fraction) * ratio * Math.min(1f, progress));
        }

        public float scale(float nativeScale, float initialScale) {
            if (nativeScale <= 0f || initialScale <= 0f) return nativeScale;
            return nativeScale == initialScale ? scale : scale * (nativeScale / initialScale);
        }
    }
}
