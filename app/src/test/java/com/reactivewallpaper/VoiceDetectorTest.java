package com.reactivewallpaper;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

/**
 * Synthetic songs (drums, bass, held chords, plucked notes, a singer), fed
 * through a Visualizer-like FFT into the analyzer: the singing level should
 * follow the singer and mostly ignore the band.
 */
public class VoiceDetectorTest {
    static final int RATE = 44100;
    static final int N = 1024;
    static final double SECONDS = 12;

    interface Part { double at(double t); }

    static double[] render(boolean drums, boolean bass, boolean pad, boolean plucks, boolean vocal, boolean[] singing, long seed) {
        int len = (int) (SECONDS * RATE);
        double[] out = new double[len];
        Random rnd = new Random(seed);
        double beat = 0.5;
        // drums
        if (drums) {
            for (double t0 = 0; t0 < SECONDS; t0 += beat) {
                int b = (int) Math.round(t0 / beat);
                int s0 = (int) (t0 * RATE);
                for (int i = 0; i < 0.25 * RATE && s0 + i < len; i++) {
                    double t = i / (double) RATE;
                    if (b % 2 == 0) {
                        double f = 50 + 80 * Math.exp(-t * 30);
                        out[s0 + i] += 0.9 * Math.sin(2 * Math.PI * f * t) * Math.exp(-t * 12);
                    } else {
                        out[s0 + i] += 0.5 * (rnd.nextDouble() * 2 - 1) * Math.exp(-t * 18)
                                + 0.3 * Math.sin(2 * Math.PI * 190 * t) * Math.exp(-t * 25);
                    }
                }
                int h0 = (int) ((t0 + beat / 2) * RATE);
                for (int i = 0; i < 0.05 * RATE && h0 + i < len; i++) {
                    double t = i / (double) RATE;
                    double n = rnd.nextDouble() * 2 - 1;
                    out[h0 + i] += 0.15 * n * Math.exp(-t * 60);
                }
            }
        }
        double[] roots = {110, 87.3, 130.8, 98};
        if (bass) {
            for (int i = 0; i < len; i++) {
                double t = i / (double) RATE;
                double f = roots[(int) (t / 2) % 4] / 2 * ((int) (t / 0.25) % 4 == 3 ? 2 : 1);
                double ph = (t * f) % 1.0;
                double env = Math.exp(-((t % 0.25)) * 4);
                out[i] += 0.35 * (2 * ph - 1) * env;
            }
        }
        if (pad) {
            double[] mult = {2, 2.52, 3};
            for (int i = 0; i < len; i++) {
                double t = i / (double) RATE;
                double r = roots[(int) (t / 2) % 4];
                double v = 0;
                for (double m : mult) {
                    for (int h = 1; h <= 8; h++) {
                        v += Math.sin(2 * Math.PI * r * m * h * t * (1 + 0.002 * h)) / (h * 1.5);
                    }
                }
                out[i] += 0.06 * v;
            }
        }
        if (plucks) {
            double[] scale = {1, 1.25, 1.5, 2, 2.5, 3};
            for (double t0 = 0; t0 < SECONDS; t0 += 0.25) {
                double f0 = roots[(int) (t0 / 2) % 4] * 2 * scale[rnd.nextInt(scale.length)];
                int s0 = (int) (t0 * RATE);
                for (int i = 0; i < 0.6 * RATE && s0 + i < len; i++) {
                    double t = i / (double) RATE;
                    double v = 0;
                    for (int h = 1; h <= 12; h++) {
                        v += Math.sin(2 * Math.PI * f0 * h * t) / h * Math.exp(-t * (3 + h));
                    }
                    out[s0 + i] += 0.25 * v;
                }
            }
        }
        if (vocal) {
            double[][] vowels = {{730, 1090, 2440}, {270, 2290, 3010}, {300, 870, 2240}, {530, 1840, 2480}, {570, 840, 2410}};
            double t = 0;
            double phase = 0;
            int frame = 0;
            // Syllables: on/off schedule.
            java.util.List<double[]> syl = new java.util.ArrayList<>();
            while (t < SECONDS) {
                if (rnd.nextDouble() < 0.12) {
                    t += 0.8 + rnd.nextDouble();
                }
                double d = 0.18 + rnd.nextDouble() * 0.35;
                syl.add(new double[] {t, d, 196 * Math.pow(2, rnd.nextInt(8) / 12.0), rnd.nextInt(vowels.length)});
                t += d + 0.06 + rnd.nextDouble() * 0.15;
            }
            int si = 0;
            for (int i = 0; i < len; i++) {
                double tt = i / (double) RATE;
                while (si < syl.size() && syl.get(si)[0] + syl.get(si)[1] + 0.08 < tt) {
                    si++;
                }
                if (si >= syl.size()) {
                    break;
                }
                double[] s = syl.get(si);
                double rel = tt - s[0];
                double env;
                if (rel < 0) {
                    env = 0;
                } else if (rel < 0.03) {
                    env = rel / 0.03;
                } else if (rel < s[1]) {
                    env = 1;
                } else {
                    env = Math.max(0, 1 - (rel - s[1]) / 0.08);
                }
                if (singing != null) {
                    int fi = (int) (tt * 20);
                    if (fi < singing.length && env > 0.5) {
                        singing[fi] = true;
                    }
                }
                if (env <= 0) {
                    continue;
                }
                double f0 = s[2] * (1 + 0.015 * Math.sin(2 * Math.PI * 5.5 * tt));
                phase += f0 / RATE;
                double[] fm = vowels[(int) s[3]];
                double v = 0;
                for (int h = 1; h * f0 < 5000; h++) {
                    double f = h * f0;
                    double a = 0.08;
                    for (int k = 0; k < 3; k++) {
                        a += Math.exp(-Math.pow((f - fm[k]) / (80 + 40 * k), 2)) * (k == 0 ? 1 : 0.6);
                    }
                    v += a * Math.sin(2 * Math.PI * h * phase) / Math.sqrt(h);
                }
                out[i] += 0.22 * env * v;
            }
        }
        return out;
    }

    static float[] fftMags(double[] x, int start) {
        double[] re = new double[N];
        double[] im = new double[N];
        for (int i = 0; i < N; i++) {
            re[i] = start + i < x.length ? x[start + i] : 0;
        }
        // in-place radix-2
        for (int i = 1, j = 0; i < N; i++) {
            int bit = N >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { double a = re[i]; re[i] = re[j]; re[j] = a; }
        }
        for (int l = 2; l <= N; l <<= 1) {
            double ang = -2 * Math.PI / l;
            for (int i = 0; i < N; i += l) {
                for (int k = 0; k < l / 2; k++) {
                    double wr = Math.cos(ang * k), wi = Math.sin(ang * k);
                    double ur = re[i + k], ui = im[i + k];
                    double vr = re[i + k + l / 2] * wr - im[i + k + l / 2] * wi;
                    double vi = re[i + k + l / 2] * wi + im[i + k + l / 2] * wr;
                    re[i + k] = ur + vr; im[i + k] = ui + vi;
                    re[i + k + l / 2] = ur - vr; im[i + k + l / 2] = ui - vi;
                }
            }
        }
        float[] m = new float[N / 2];
        for (int k = 0; k < N / 2; k++) {
            // Visualizer: bytes, normalized; emulate 8-bit quantization of re/im.
            double sr = Math.max(-128, Math.min(127, Math.round(re[k] / N * 2 * 128 * 4)));
            double si = Math.max(-128, Math.min(127, Math.round(im[k] / N * 2 * 128 * 4)));
            m[k] = (float) (Math.sqrt(sr * sr + si * si) / 128);
        }
        return m;
    }

    static long now;

    static float[] run(double[] audio) {
        // Normalize like SCALING_MODE_NORMALIZED.
        double peak = 1e-9;
        for (double v : audio) peak = Math.max(peak, Math.abs(v));
        double[] a = new double[audio.length];
        for (int i = 0; i < a.length; i++) a[i] = audio[i] / peak;
        AudioAnalyzer an = new AudioAnalyzer(64);
        an.useClock(() -> now);
        an.setNoiseFloor(0.03f);
        int frames = (int) (SECONDS * 20);
        float[] voice = new float[frames];
        now = 1000;
        for (int f = 0; f < frames; f++) {
            an.submit(fftMags(a, f * RATE / 20), RATE);
            float v = 0;
            for (int s = 0; s < 3; s++) {
                now += (s == 2 ? 17 : 16);
                an.update(1 / 60f);
                v = Math.max(v, an.voice());
            }
            voice[f] = v;
        }
        return voice;
    }

    /** Fraction of frames (after the first two seconds) where the mouth would be open, singing or not. */
    static double[] openShare(float[] v, boolean[] sing) {
        int on = 0, onOpen = 0, off = 0, offOpen = 0;
        for (int i = 40; i < v.length; i++) {
            boolean s = sing != null && sing[i];
            boolean open = v[i] > 0.2f;
            if (s) { on++; if (open) onOpen++; } else { off++; if (open) offOpen++; }
        }
        return new double[] {on > 0 ? onOpen / (double) on : 0, off > 0 ? offOpen / (double) off : 0};
    }

    @Test
    public void drumsAndBassDontOpenTheMouth() {
        assertTrue(openShare(run(render(true, true, false, false, false, null, 1)), null)[1] < 0.1);
    }

    @Test
    public void heldChordsDontOpenTheMouth() {
        assertTrue(openShare(run(render(true, true, true, false, false, null, 1)), null)[1] < 0.1);
    }

    @Test
    public void pluckedNotesMostlyDont() {
        double share = openShare(run(render(true, true, true, true, false, null, 1)), null)[1];
        assertTrue("open " + share, share < 0.4);
    }

    @Test
    public void theSingerDoes() {
        boolean[] sing = new boolean[(int) (SECONDS * 20)];
        double[] share = openShare(run(render(true, true, true, true, true, sing, 1)), sing);
        assertTrue("singing " + share[0] + " not " + share[1], share[0] > 0.4 && share[0] > share[1] + 0.2);
    }
}
