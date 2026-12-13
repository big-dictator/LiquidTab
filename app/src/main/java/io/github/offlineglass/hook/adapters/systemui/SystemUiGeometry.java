package io.github.offlineglass.hook.adapters.systemui;

/** Native notification draw bounds; independent of internal names and class loaders. */
public final class SystemUiGeometry {
    private SystemUiGeometry() {}
    public static int height(int actual, int topClip, int topOverlap, int bottomClip,
            int bottomOverlap, int extraClip, boolean expanding, boolean rounded, boolean clips) {
        if (!expanding && Math.max(topClip, topOverlap) + Math.max(Math.max(bottomClip, bottomOverlap), extraClip) >= actual) return 0;
        int result = actual;
        if (!expanding && rounded && clips) result -= Math.max(bottomClip, bottomOverlap);
        if (extraClip > 0) result = Math.min(result, actual - extraClip);
        return Math.max(0, result);
    }
    public static int left(int measured, int actual, boolean expanding, boolean alignedRight) {
        return expanding ? (int)((measured - actual) / 2f) : alignedRight ? measured - actual : 0;
    }
    public static int materialHeight(int drawableHeight, int outlineBottom, boolean launching) {
        if (launching || outlineBottom < 0) return drawableHeight;
        return Math.min(drawableHeight, outlineBottom);
    }
}
