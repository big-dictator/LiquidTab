package io.github.offlineglass.hook.adapters.systemui;

/** Main-thread pacing for a visible heads-up. Only producer/gesture events
 * extend the burst. A capture completion must never renew its own deadline. */
final class SystemUiHeadsUpCapture {
    private static final long BURST_MS = 112;
    private long until;
    private long lastSignal = -1;
    private boolean sustained;
    private int extraFrames;

    void signal(long now) {
        // Several hooks can report the same change within a single traversal.
        if (now >= until) {
            sustained = false;
            extraFrames = 2;
            lastSignal = now;
        } else if (now - lastSignal >= 4) {
            sustained = true;
            lastSignal = now;
        }
        until = now + BURST_MS;
    }

    void reset() {
        until = 0;
        lastSignal = -1;
        sustained = false;
        extraFrames = 0;
    }

    // The system frame callback sets the actual cadence, including VRR.
    // An isolated change costs at most two extra frames even at high refresh.
    boolean requestNextFrame(long now) {
        if (now >= until) return false;
        if (sustained) return true;
        if (extraFrames == 0) return false;
        extraFrames--;
        return true;
    }

    /** Full width, display origin unchanged. Include lens displacement, the
     * blur kernel and a motion guard. Quantize to avoid changing buffers for
     * every pixel of entry motion. Never crop an unknown or moving launch. */
    static int captureHeight(int display, int bottom, float density, float blurPx, float refractionPx) {
        if (bottom <= 0 || bottom >= display || !(density > 0f)) return display;
        double padding = Math.max(24 * density, refractionPx) + 3 * blurPx + 48 * density + 2;
        double height = Math.ceil((bottom + padding) / 64) * 64;
        return height > bottom && height < display ? (int) height : display;
    }
}
