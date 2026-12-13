package io.github.offlineglass.hook.adapters.bilibili_ambient;

/** One video layer, one outstanding submission. Crop changes do not retire its displayed frame. */
final class BilibiliAmbientTiming {
    private static final long SETTLE_MS = 160;
    private long revision, submittedRevision, dueAt;
    private boolean pending;

    void resize(long now) {
        ++revision;
        dueAt = now + SETTLE_MS;
    }

    long wakeAt() { return pending ? Long.MAX_VALUE : dueAt; }

    boolean begin(long now, long interval) {
        if (pending || now < dueAt) return false;
        pending = true;
        submittedRevision = revision;
        dueAt = now + interval;
        return true;
    }

    boolean finish() {
        if (!pending) return false;
        pending = false;
        return submittedRevision == revision;
    }

    void reset() {
        pending = false;
        dueAt = 0;
        ++revision;
    }
}
