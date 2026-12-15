package local.mocha.offset;

final class Gallery {
    static final int BUILTIN = 3;
    private static final long PERIOD = 30000;
    private static final long SLIDE = 480;
    private static final long PAUSE_GRACE = 30000;
    static final class Pause {
        private long since = -1;

        void observe(boolean paused, long updated, long now) {
            if (!paused) since = -1;
            else if (since < 0) since = updated > 0 && updated <= now ? updated : now;
        }

        long remaining(long now) {
            return since < 0 ? -1 : Math.max(0, since + PAUSE_GRACE - now);
        }
    }

    private long start = -1;
    private int initial, direction;
    int pages = BUILTIN;
    int index;
    float shift;
    long delay;

    void reset(int count) {
        pages = Math.max(1, count);
        index = 0;
        initial = direction = 0;
        start = -1;
        shift = 0;
        delay = 0;
    }

    void step(long now, int delta) {
        if (pages <= 1) return;
        initial = (index + delta + pages) % pages;
        direction = delta;
        start = now;
        update(now, true);
    }

    void update(long now, boolean show) {
        if (!show) {
            start = -1;
            initial = direction = 0;
            delay = 0;
            return;
        }
        if (start < 0) start = now;
        long elapsed = now - start;
        long phase = elapsed % PERIOD;
        shift = 0;
        if (pages <= 1) {
            index = 0;
            delay = PERIOD;
            return;
        }
        index = (int) ((initial + elapsed / PERIOD) % pages);
        delay = PERIOD - phase;
        if (elapsed >= PERIOD) direction = 1;
        if (direction != 0 && phase < SLIDE) {
            float t = phase / (float) SLIDE;
            shift = direction * (1 - t*t*(3 - 2*t));
            delay = 16;
        }
    }
}
