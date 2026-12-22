package com.reactivewallpaper;

/**
 * Guesses how much singing there is in a mixed song from its spectrum, for
 * lip-sync. With only the final mix to go on it can't separate a voice
 * perfectly; it keeps what sounds like one and drops what clearly isn't:
 * <ul>
 * <li>drums and other noisy hits (no clear pitched peaks, or peaks that are
 *     gone by the next frame),</li>
 * <li>bass (below the voice's range),</li>
 * <li>pads, held chords and other steady sound (each pitch's own slow
 *     baseline is taken off, so only what comes and goes is left),</li>
 * <li>plucked and struck notes (guitar, piano, synth plucks): a note that is
 *     fading counts less than one that is held or swelling, as sung ones are.</li>
 * </ul>
 */
final class VoiceDetector {
    private static final float LOW_HZ = 250f;
    private static final float HIGH_HZ = 4000f;
    /** Below this the voice shares its range with the bass's overtones, so it counts for less. */
    private static final float FORMANT_HZ = 700f;

    private float[] peaks = new float[0];
    private float[] previous = new float[0];
    private float[] older = new float[0];
    private float[] base = new float[0];
    private final float[] window = new float[9];
    private float ownPeak;
    private float presence;

    /**
     * @param mags FFT magnitudes, bin k at k × binHz
     * @return how much singing there is now, 0..1
     */
    float analyze(float[] mags, int binCount, float binHz, float dt) {
        if (peaks.length != binCount) {
            peaks = new float[binCount];
            previous = new float[binCount];
            older = new float[binCount];
            base = new float[binCount];
            ownPeak = 0f;
        }
        int lo = Math.max(5, (int) Math.ceil(LOW_HZ / binHz));
        int hi = Math.min(binCount - 5, (int) (HIGH_HZ / binHz));
        if (hi <= lo) {
            return 0f;
        }
        float up = 1f - (float) Math.exp(-dt / 3f);
        float down = 1f - (float) Math.exp(-dt / 0.35f);
        float perFrame = 0.05f / Math.max(0.01f, dt);
        float voiced = 0f;
        float total = 0f;
        for (int k = lo; k <= hi; k++) {
            float x = mags[k];
            float weight = k * binHz < FORMANT_HZ ? 0.25f : 1f;
            total += x * weight;
            // A clear pitched peak stands well above the spectrum around it.
            float peak = 0f;
            if (x > mags[k - 1] && x >= mags[k + 1]) {
                float median = median9(mags, k);
                if (x > 1.6f * median) {
                    // With its neighbours, so a note wavering between bins (vibrato) stays steady.
                    peak = Math.max(0f, x + 0.7f * (mags[k - 1] + mags[k + 1]) - 2.4f * median);
                }
            }
            peaks[k] = peak;
            // Held: there for the last two frames too (allowing a bin of drift for vibrato).
            float before = Math.max(previous[k], Math.max(previous[k - 1], previous[k + 1]));
            float earlier = Math.max(older[k], Math.max(older[k - 1], older[k + 1]));
            float held = Math.min(peak, Math.min(before, earlier));
            if (held > 0f) {
                // Fading notes (plucked, struck) count less than held or swelling ones.
                // Per 50 ms, so it means the same at any frame rate.
                float ratio = (float) Math.pow(Math.min(peak / before, before / earlier), perFrame);
                held *= clamp01((ratio - 0.8f) / 0.12f);
            }
            // Steady sound (pads, drones) sinks into the baseline.
            base[k] += (held - base[k]) * (held > base[k] ? up : down);
            float fresh = held - 1.15f * base[k];
            if (fresh > 0f) {
                voiced += fresh * weight;
            }
        }
        float[] spare = older;
        older = previous;
        previous = spare;
        System.arraycopy(peaks, lo, previous, lo, hi - lo + 1);
        ownPeak = Math.max(voiced, ownPeak * (float) Math.pow(0.5, dt));
        float share = voiced / Math.max(ownPeak, 1e-5f);
        float now = total > 1e-4f ? voiced / total : 0f;
        presence += (now - presence) * Math.min(1f, dt * 12f);
        if (total < 1e-3f) {
            return 0f;
        }
        return smooth(clamp01((presence - 0.015f) / 0.04f)) * clamp01((share - 0.15f) / 0.45f);
    }

    void reset() {
        java.util.Arrays.fill(previous, 0f);
        java.util.Arrays.fill(older, 0f);
        java.util.Arrays.fill(base, 0f);
        ownPeak = 0f;
        presence = 0f;
    }

    private float median9(float[] m, int k) {
        for (int i = 0; i < 9; i++) {
            float v = m[k - 4 + i];
            int j = i - 1;
            while (j >= 0 && window[j] > v) {
                window[j + 1] = window[j];
                j--;
            }
            window[j + 1] = v;
        }
        return window[4];
    }

    private static float smooth(float t) {
        return t * t * (3f - 2f * t);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }
}
