package local.mocha.offset;

import android.media.audiofx.Visualizer;
import android.os.Handler;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

final class WallpaperFft {
    private static final int[] BAND_EDGES_HZ = {40, 80, 160, 320, 640, 1280, 2560, 5120, 12000};
    static final int BAND_COUNT = BAND_EDGES_HZ.length - 1;
    private static final int INTERVAL_MS = 60;
    private static final float MIN_REFERENCE_POWER = 64f;
    private static final float FULL_HEIGHT_RATIO = 5f;

    private final Handler handler;
    private final BooleanSupplier eligible;
    private final Runnable redraw;
    private final Runnable sample = this::capture;
    private final int[] bandEdges = new int[BAND_EDGES_HZ.length];
    private final int[] previous = new int[BAND_COUNT];
    private final int[] peaks = new int[BAND_COUNT];
    private final float[] levels = new float[BAND_COUNT];
    private final int[] dots = new int[BAND_COUNT];
    private Visualizer effect;
    private byte[] data;
    private boolean attempted;
    private long totalNs, worstNs, totalPeakDots;
    private int runs, frames, nonzero, changed, mask, errors, size, rateMilliHz;
    private int largestPower, tallestColumn;
    private float referencePower;
    private long retryAt;
    private String result = "waiting";

    WallpaperFft(Handler handler, BooleanSupplier eligible, Runnable redraw) {
        this.handler = handler;
        this.eligible = eligible;
        this.redraw = redraw;
    }

    boolean active() { return effect != null; }

    int dots(int band) { return dots[band]; }

    void update() {
        if (!eligible.getAsBoolean()) {
            stop();
        } else if (!attempted && SystemClock.uptimeMillis() >= retryAt) {
            start();
        }
    }

    private void start() {
        attempted = true;
        runs++;
        frames = nonzero = changed = mask = errors = size = rateMilliHz = largestPower = tallestColumn = 0;
        totalNs = worstNs = totalPeakDots = 0;
        referencePower = 0;
        try {
            effect = new Visualizer(0);
            requireSuccess("scaling", effect.setScalingMode(Visualizer.SCALING_MODE_AS_PLAYED));
            if (!effect.getEnabled()) {
                int[] range = Visualizer.getCaptureSizeRange();
                int target = Math.max(range[0], Math.min(1024, range[1]));
                requireSuccess("size", effect.setCaptureSize(target));
                requireSuccess("enable", effect.setEnabled(true));
            }
            size = effect.getCaptureSize();
            data = new byte[size];
            result = "sampling";
            handler.post(sample);
        } catch (RuntimeException unavailable) {
            errors++;
            finish("start-" + unavailable.getClass().getSimpleName());
            // Retry later rather than leaving the spectrum off until the next pause.
            attempted = false;
            retryAt = SystemClock.uptimeMillis() + 5000;
        }
    }

    private static void requireSuccess(String operation, int status) {
        if (status != Visualizer.SUCCESS) throw new IllegalStateException(operation + "=" + status);
    }

    private void capture() {
        if (!eligible.getAsBoolean()) {
            stop();
            return;
        }
        long next = SystemClock.uptimeMillis() + INTERVAL_MS;
        boolean repaint = false;
        try {
            long startNs = System.nanoTime();
            int status = effect.getFft(data);
            long elapsedNs = System.nanoTime() - startNs;
            if (status != Visualizer.SUCCESS) {
                readFailed("read-" + status);
            } else {
                totalNs += elapsedNs;
                worstNs = Math.max(worstNs, elapsedNs);
                repaint = measure(effect.getSamplingRate());
            }
        } catch (RuntimeException unavailable) {
            readFailed("read-" + unavailable.getClass().getSimpleName());
        }
        if (repaint || !active()) redraw.run();
        if (active()) handler.postAtTime(sample, next);
    }

    private void readFailed(String outcome) {
        errors++;
        finish(outcome);
        attempted = false;
        retryAt = SystemClock.uptimeMillis() + 5000;
    }

    private boolean measure(int samplingRate) {
        if (samplingRate <= 0) throw new IllegalStateException("sampling rate");
        if (samplingRate != rateMilliHz) {
            rateMilliHz = samplingRate;
            for (int i = 0; i < bandEdges.length; i++) {
                int bin = (int) Math.ceil(BAND_EDGES_HZ[i] * 1000.0 * size / samplingRate);
                bandEdges[i] = Math.max(1, Math.min(size / 2, bin));
            }
        }
        int framePeak = 0;
        for (int band = 0; band < BAND_COUNT; band++) {
            int peak = 0;
            for (int bin = bandEdges[band]; bin < bandEdges[band + 1]; bin++) {
                int real = data[2 * bin];
                int imaginary = data[2 * bin + 1];
                peak = Math.max(peak, real * real + imaginary * imaginary);
            }
            if (peak > 0) mask |= 1 << band;
            framePeak = Math.max(framePeak, peak);
            peaks[band] = peak;
        }
        if (framePeak > 0) nonzero++;
        if (frames > 0 && !Arrays.equals(peaks, previous)) changed++;
        System.arraycopy(peaks, 0, previous, 0, BAND_COUNT);
        frames++;
        largestPower = Math.max(largestPower, framePeak);

        if (framePeak >= MIN_REFERENCE_POWER / 4) {
            if (referencePower == 0) referencePower = framePeak;
            else referencePower += (framePeak - referencePower) * (nonzero <= 20 ? 0.12f : 0.003f);
        }
        float scale = Math.max(MIN_REFERENCE_POWER, referencePower) * FULL_HEIGHT_RATIO;
        boolean repaint = false;
        int peakDots = 0;
        for (int band = 0; band < BAND_COUNT; band++) {
            float target = (float) Math.pow(Math.min(1f, peaks[band] / scale), 0.53);
            levels[band] += (target - levels[band]) * (target > levels[band] ? 0.72f : 0.42f);
            int count = Math.round(levels[band] * Layout.spectrumDots);
            repaint |= count != dots[band];
            dots[band] = count;
            peakDots = Math.max(peakDots, count);
        }
        totalPeakDots += peakDots;
        tallestColumn = Math.max(tallestColumn, peakDots);
        return repaint;
    }

    void stop() {
        attempted = false;
        if (effect != null) finish("inactive");
    }

    private void finish(String outcome) {
        handler.removeCallbacks(sample);
        if (effect != null) effect.release();
        effect = null;
        data = null;
        Arrays.fill(levels, 0);
        Arrays.fill(dots, 0);
        Arrays.fill(previous, 0);
        result = outcome;
    }

    String summary() {
        return "result=" + result + " running=" + (effect != null) + " runs=" + runs + " frames=" + frames
                + " nonzero=" + nonzero + " changed=" + changed + " bands=" + Integer.bitCount(mask)
                + " errors=" + errors + " avgUs=" + (totalNs / Math.max(1, frames) / 1000)
                + " worstUs=" + (worstNs / 1000) + " rateHz=" + (rateMilliHz / 1000) + " size=" + size
                + " refPower=" + Math.round(referencePower) + " peakPower=" + largestPower
                + " meanPeakDots=" + (totalPeakDots / (double) Math.max(1, frames)) + " maxDots=" + tallestColumn;
    }
}
