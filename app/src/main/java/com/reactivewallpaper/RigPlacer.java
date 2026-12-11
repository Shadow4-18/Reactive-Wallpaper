package com.reactivewallpaper;

import java.util.ArrayList;
import java.util.List;

/**
 * Places skeletons on a picture automatically, one figure per subject. It
 * starts from the face: it searches the subject's upper part for a pair of
 * eyes, and from them knows where the head is, how big it is and how it's
 * tilted; the neck, body and arms follow at a figure's proportions along the
 * subject's shape, the hair is traced down either side of the face (a side
 * with no hair gets none), and the hair's own mask is marked from its
 * colors. Without a face it falls back to proportions alone.
 */
final class RigPlacer {
    private RigPlacer() {}

    /** What placing found, for the editor's message. */
    static final class Result {
        CharacterRig rig;
        int figures;
        int faces;
    }

    /**
     * @param px    the picture's pixels (ARGB), {@code w} x {@code h} (a few hundred pixels wide is plenty)
     * @param grids each subject's mask, {@code mw} x {@code mh} (0..1)
     * @return null if there's no subject
     */
    static Result place(int[] px, int w, int h, List<float[]> grids, int mw, int mh) {
        // Biggest subjects first; small bits (a hand at the edge, a pet far off) get no skeleton.
        List<float[]> order = new ArrayList<>(grids);
        order.sort((a, b) -> Integer.compare(area(b), area(a)));
        Result result = new Result();
        int largest = order.isEmpty() ? 0 : area(order.get(0));
        for (float[] grid : order) {
            if (largest == 0 || area(grid) < 0.15f * largest || result.figures >= 4) {
                break;
            }
            float[] mask = scale(grid, mw, mh, w, h);
            EyeFinder.Found face = findFace(px, w, h, mask);
            CharacterRig fig = face != null ? fromFace(px, w, h, mask, face) : null;
            if (fig == null) {
                fig = CharacterRig.guess(grid, mw, mh);
                if (fig == null) {
                    continue;
                }
                fig.guessEyes(w, h);
                if (!EyeFinder.find(px, w, h, fig)) {
                    fig.mouthX = -1f;
                }
            } else {
                result.faces++;
            }
            fig.talk = face != null;
            if (result.rig == null) {
                result.rig = fig;
            } else {
                result.rig.more.add(fig);
            }
            result.figures++;
        }
        if (result.rig != null) {
            markHair(px, w, h, result.rig, order, mw, mh);
        }
        return result.rig == null ? null : result;
    }

    private static int area(float[] grid) {
        int n = 0;
        for (float v : grid) {
            if (v > 0.5f) {
                n++;
            }
        }
        return n;
    }

    /** A subject mask at the picture's size (nearest cell). */
    private static float[] scale(float[] grid, int mw, int mh, int w, int h) {
        float[] m = new float[w * h];
        for (int y = 0; y < h; y++) {
            int gy = Math.min(mh - 1, y * mh / h);
            for (int x = 0; x < w; x++) {
                m[y * w + x] = grid[gy * mw + Math.min(mw - 1, x * mw / w)];
            }
        }
        return m;
    }

    /** The most eye-like pair in the subject's upper part, at any face size; null if there's none. */
    static EyeFinder.Found findFace(int[] px, int w, int h, float[] mask) {
        int[] box = bounds(mask, w, h);
        if (box == null) {
            return null;
        }
        int top = box[1];
        float span = box[3] - box[1] + 1;
        // Faces are high on a figure: only the upper part is searched, and a pair lower down needs to be clearer.
        int lowest = Math.round(top + 0.55f * span);
        Candidate best = new Candidate();
        consider(best, EyeFinder.searchBright(px, w, h, mask, box[0], top, box[2], lowest), 1f, mask, w, h, top,
                span);
        for (float head = Math.min(span / 2f, w * 0.6f); head >= Math.max(14f, span / 12f); head *= 0.8f) {
            float step = Math.max(3f, 0.3f * head);
            for (float hy = top + 0.3f * head; hy < lowest; hy += step) {
                for (float hx = box[0]; hx <= box[2]; hx += step) {
                    int ix = Math.round(hx);
                    int iy = Math.round(hy);
                    if (iy >= h || mask[iy * w + Math.min(w - 1, ix)] < 0.5f) {
                        continue;
                    }
                    consider(best, EyeFinder.search(px, w, h, ix, iy, head), 1f / 0.03f, mask, w, h, top, span);
                }
            }
        }
        return best.score >= 0.15f ? best.face : null;
    }

    /** The eyes nearest a tapped point (between the eyes, or on the face); null if there are none clear. */
    static EyeFinder.Found findFaceNear(int[] px, int w, int h, float[] mask, float tapX, float tapY) {
        int[] box = bounds(mask, w, h);
        float span = box == null ? h : box[3] - box[1] + 1;
        float reach = Math.max(12f, Math.min(0.18f * w, 0.12f * span + 10f));
        Candidate best = new Candidate();
        EyeFinder.Found bright = EyeFinder.searchBright(px, w, h, null, Math.round(tapX - reach),
                Math.round(tapY - reach), Math.round(tapX + reach), Math.round(tapY + reach));
        considerNear(best, bright, 1f, tapX, tapY, reach);
        for (float head = Math.min(span / 2f, w * 0.6f); head >= 14f; head *= 0.85f) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    EyeFinder.Found f = EyeFinder.search(px, w, h, Math.round(tapX + dx * 0.15f * head),
                            Math.round(tapY + dy * 0.15f * head), head);
                    considerNear(best, f, 1f / 0.03f, tapX, tapY, reach);
                }
            }
        }
        return best.score >= 0.1f ? best.face : null;
    }

    private static final class Candidate {
        EyeFinder.Found face;
        float score;
    }

    private static void consider(Candidate best, EyeFinder.Found f, float scale, float[] mask, int w, int h, int top,
            float span) {
        if (f == null) {
            return;
        }
        // The eyes must be on the subject.
        for (int side = 0; side < 2; side++) {
            int x = Math.max(0, Math.min(w - 1, Math.round(f.x[side])));
            int y = Math.max(0, Math.min(h - 1, Math.round(f.y[side])));
            if (mask[y * w + x] < 0.5f) {
                return;
            }
        }
        float eyeY = (f.y[0] + f.y[1]) / 2f;
        float score = Math.min(1f, f.score * scale) * Math.max(0f, 1f - 1.3f * (eyeY - top) / span);
        if (score > best.score) {
            best.score = score;
            best.face = f;
        }
    }

    private static void considerNear(Candidate best, EyeFinder.Found f, float scale, float tapX, float tapY,
            float reach) {
        if (f == null) {
            return;
        }
        float mx = (f.x[0] + f.x[1]) / 2f;
        float my = (f.y[0] + f.y[1]) / 2f;
        float away = (float) Math.hypot(mx - tapX, my - tapY) / Math.max(reach, f.spacing());
        float score = Math.min(1f, f.score * scale) * Math.max(0f, 1f - away);
        if (score > best.score) {
            best.score = score;
            best.face = f;
        }
    }

    /** The subject's bounding box {left, top, right, bottom}, or null if it's empty. */
    private static int[] bounds(float[] mask, int w, int h) {
        int top = -1;
        int bottom = -1;
        int left = w;
        int right = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (mask[y * w + x] > 0.5f) {
                    if (top < 0) {
                        top = y;
                    }
                    bottom = y;
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
            }
        }
        return top < 0 ? null : new int[] {left, top, right, bottom};
    }

    /**
     * A figure whose face is where the user tapped: from the eyes there if
     * they can be found, otherwise with the head on the tap, sized by how far
     * the subject reaches above it.
     */
    static CharacterRig fromTap(int[] px, int w, int h, float[] mask, float tapX, float tapY) {
        EyeFinder.Found face = findFaceNear(px, w, h, mask, tapX, tapY);
        if (face != null) {
            CharacterRig r = fromFace(px, w, h, mask, face);
            if (r != null) {
                r.talk = true;
                return r;
            }
        }
        int[] box = bounds(mask, w, h);
        float span = box == null ? h : box[3] - box[1] + 1;
        int col = Math.max(0, Math.min(w - 1, Math.round(tapX)));
        int colTop = Math.round(tapY);
        for (int y = 0; y < Math.round(tapY); y++) {
            if (mask[y * w + col] > 0.5f) {
                colTop = y;
                break;
            }
        }
        float head = Math.max(span / 10f, Math.min(span / 3f, tapY - colTop));
        EyeFinder.Found guess = new EyeFinder.Found();
        float spacing = 0.34f * head;
        for (int side = 0; side < 2; side++) {
            guess.x[side] = tapX + (side == 0 ? -0.5f : 0.5f) * spacing;
            guess.y[side] = tapY;
            guess.width[side] = 0.45f * spacing;
            guess.height[side] = 0.3f * spacing;
        }
        CharacterRig r = fromFace(px, w, h, mask, guess);
        if (r != null) {
            r.talk = true;
        }
        return r;
    }

    /** A figure built down from its face. */
    static CharacterRig fromFace(int[] px, int w, int h, float[] mask, EyeFinder.Found face) {
        float spacing = face.spacing();
        if (spacing < 3f) {
            return null;
        }
        // A drawn head is about three eye-spacings tall.
        float head = spacing / 0.34f;
        float tilt = face.tilt();
        float downX = -(float) Math.sin(tilt);
        float downY = (float) Math.cos(tilt);
        float mx = (face.x[0] + face.x[1]) / 2f;
        float my = (face.y[0] + face.y[1]) / 2f;
        CharacterRig r = new CharacterRig();
        put(r, CharacterRig.HEAD, mx + downX * 0.05f * head, my + downY * 0.05f * head, w, h);
        float neckX = mx + downX * 0.65f * head;
        float neckY = my + downY * 0.65f * head;
        put(r, CharacterRig.NECK, neckX, neckY, w, h);
        int bottom = lowest(mask, w, h);
        // The body hangs straight down from the neck, along the middle of the subject there.
        float chestY = Math.min(bottom, neckY + 0.85f * head);
        float chestX = middleNear(mask, w, h, chestY, neckX, 1.3f * head);
        put(r, CharacterRig.CHEST, chestX, chestY, w, h);
        float hipsY = Math.min(bottom, neckY + 2.3f * head);
        float hipsX = middleNear(mask, w, h, hipsY, chestX, 1.5f * head);
        put(r, CharacterRig.HIPS, hipsX, hipsY, w, h);
        float shoulderY = neckY + 0.35f * head;
        float[][] arm = {{CharacterRig.L_SHOULDER, -0.8f, 0f}, {CharacterRig.L_ELBOW, -1.05f, 1.2f},
                {CharacterRig.L_HAND, -1.15f, 2.3f}, {CharacterRig.R_SHOULDER, 0.8f, 0f},
                {CharacterRig.R_ELBOW, 1.05f, 1.2f}, {CharacterRig.R_HAND, 1.15f, 2.3f}};
        for (float[] a : arm) {
            float ay = Math.min(bottom, shoulderY + a[2] * head);
            float ax = neckX + a[1] * head;
            put(r, (int) a[0], onSubject(mask, w, h, ax, ay, chestX), ay, w, h);
        }
        face.applyTo(r, w, h);
        traceHair(px, w, h, mask, r, face, head);
        return r;
    }

    /**
     * Follows the hair down either side of the face, by the hair's colors (read
     * above the eyes); a side where it soon runs out loses its hair joints.
     */
    private static void traceHair(int[] px, int w, int h, float[] mask, CharacterRig r, EyeFinder.Found face,
            float head) {
        int[][] hairColors = hairColors(px, w, h, face, head);
        float mx = (face.x[0] + face.x[1]) / 2f;
        float my = (face.y[0] + face.y[1]) / 2f;
        float[] depth = {0.5f, 1.3f, 2.1f};
        for (int side = 0; side < 2; side++) {
            int first = side == 0 ? CharacterRig.L_HAIR1 : CharacterRig.R_HAIR1;
            float dir = side == 0 ? -1f : 1f;
            int found = 0;
            for (int k = 0; k < 3; k++) {
                int row = Math.round(my + depth[k] * head);
                if (row >= h || hairColors.length == 0) {
                    break;
                }
                float x0 = mx + dir * 0.35f * head;
                float x1 = mx + dir * 1.7f * head;
                float sum = 0f;
                int count = 0;
                int seen = 0;
                for (float x = Math.min(x0, x1); x <= Math.max(x0, x1); x += 1f) {
                    int ix = Math.round(x);
                    if (ix < 0 || ix >= w) {
                        continue;
                    }
                    seen++;
                    int i = row * w + ix;
                    if (mask[i] > 0.5f && isHairColor(px[i], hairColors, face.skin)) {
                        sum += x;
                        count++;
                    }
                }
                if (seen == 0 || count < 0.08f * seen) {
                    break;
                }
                put(r, first + k, sum / count, row, w, h);
                found++;
            }
            if (found == 0) {
                r.remove(0, first);
            } else if (found < 3) {
                // Shorter hair: the joints past its end go.
                r.remove(0, first + found);
            }
        }
    }

    /** The colors just above the eyes and over the head (not skin): the hair's. */
    private static int[][] hairColors(int[] px, int w, int h, EyeFinder.Found face, float head) {
        float tilt = face.tilt();
        float upX = (float) Math.sin(tilt);
        float upY = -(float) Math.cos(tilt);
        float alongX = (float) Math.cos(tilt);
        float alongY = (float) Math.sin(tilt);
        float mx = (face.x[0] + face.x[1]) / 2f;
        float my = (face.y[0] + face.y[1]) / 2f;
        List<int[]> colors = new ArrayList<>();
        for (float up : new float[] {0.45f, 0.6f, 0.75f}) {
            for (float along = -0.6f; along <= 0.61f; along += 0.15f) {
                int x = Math.round(mx + (upX * up + alongX * along) * head);
                int y = Math.round(my + (upY * up + alongY * along) * head);
                if (x < 0 || y < 0 || x >= w || y >= h) {
                    continue;
                }
                int c = px[y * w + x];
                if (face.skin != null && skinLike(c, face.skin)) {
                    continue;
                }
                colors.add(new int[] {(c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF});
            }
        }
        return colors.toArray(new int[0][]);
    }

    private static boolean skinLike(int c, int[] skin) {
        int dr = ((c >> 16) & 0xFF) - skin[0];
        int dg = ((c >> 8) & 0xFF) - skin[1];
        int db = (c & 0xFF) - skin[2];
        return dr * dr + dg * dg + db * db < 50 * 50;
    }

    static boolean isHairColor(int c, int[][] hairColors, int[] skin) {
        if (skin != null && skinLike(c, skin)) {
            return false;
        }
        int r = (c >> 16) & 0xFF;
        int g = (c >> 8) & 0xFF;
        int b = c & 0xFF;
        for (int[] h : hairColors) {
            int dr = r - h[0];
            int dg = g - h[1];
            int db = b - h[2];
            if (dr * dr + dg * dg + db * db < 55 * 55) {
                return true;
            }
        }
        return false;
    }

    /**
     * Marks the hair layer: subject pixels of the hair's colors that join up
     * with the hair over each face, near enough to it, smoothed a little.
     */
    static void markHair(int[] px, int w, int h, CharacterRig rig, List<float[]> grids, int mw, int mh) {
        rig.newHairMask(w, h);
        int gw = rig.hairW;
        int gh = rig.hairH;
        float[] subject = new float[gw * gh];
        for (float[] grid : grids) {
            for (int y = 0; y < gh; y++) {
                for (int x = 0; x < gw; x++) {
                    float v = grid[Math.min(mh - 1, y * mh / gh) * mw + Math.min(mw - 1, x * mw / gw)];
                    subject[y * gw + x] = Math.max(subject[y * gw + x], v);
                }
            }
        }
        boolean any = false;
        for (int f = 0; f < rig.figures(); f++) {
            CharacterRig fig = rig.figure(f);
            float spacing = (float) Math.hypot((fig.eyeX[1] - fig.eyeX[0]) * w, (fig.eyeY[1] - fig.eyeY[0]) * h);
            if (spacing < 3f || fig.mouthX < 0f) {
                continue;
            }
            EyeFinder.Found face = new EyeFinder.Found();
            for (int side = 0; side < 2; side++) {
                face.x[side] = fig.eyeX[side] * w;
                face.y[side] = fig.eyeY[side] * h;
            }
            face.skin = skinAt(px, w, h, fig);
            float head = spacing / 0.34f;
            int[][] colors = hairColors(px, w, h, face, head);
            if (colors.length == 0) {
                continue;
            }
            // Which cells could be hair: on the subject, the hair's colors, within reach of the head.
            float mx = (face.x[0] + face.x[1]) / 2f;
            float my = (face.y[0] + face.y[1]) / 2f;
            boolean[] cand = new boolean[gw * gh];
            for (int y = 0; y < gh; y++) {
                for (int x = 0; x < gw; x++) {
                    int i = y * gw + x;
                    float cx = (x + 0.5f) * w / gw;
                    float cy = (y + 0.5f) * h / gh;
                    if (subject[i] < 0.5f || Math.hypot(cx - mx, (cy - my) * (cy < my ? 1f : 0.6f)) > 3.2f * head) {
                        continue;
                    }
                    int c = px[Math.min(h - 1, (int) cy) * w + Math.min(w - 1, (int) cx)];
                    cand[i] = isHairColor(c, colors, face.skin);
                }
            }
            // Joined up with the hair over the head (where its colors were read).
            int[] queue = new int[gw * gh];
            int head0 = 0;
            int tail = 0;
            boolean[] seen = new boolean[gw * gh];
            for (float along = -0.6f; along <= 0.61f; along += 0.1f) {
                float up = 0.6f;
                float tilt = face.tilt();
                float sx = mx + ((float) Math.sin(tilt) * up + (float) Math.cos(tilt) * along) * head;
                float sy = my + (-(float) Math.cos(tilt) * up + (float) Math.sin(tilt) * along) * head;
                int gx = Math.round(sx * gw / w);
                int gy = Math.round(sy * gh / h);
                if (gx < 0 || gy < 0 || gx >= gw || gy >= gh) {
                    continue;
                }
                int i = gy * gw + gx;
                if (cand[i] && !seen[i]) {
                    seen[i] = true;
                    queue[tail++] = i;
                }
            }
            while (head0 < tail) {
                int i = queue[head0++];
                rig.hairMask[i] = 1;
                any = true;
                int x = i % gw;
                int y = i / gw;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx;
                        int ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= gw || ny >= gh) {
                            continue;
                        }
                        int j = ny * gw + nx;
                        if (cand[j] && !seen[j]) {
                            seen[j] = true;
                            queue[tail++] = j;
                        }
                    }
                }
            }
        }
        if (!any) {
            rig.hairMask = null;
            return;
        }
        // Close small gaps (highlights, strands of another color) inside the hair.
        byte[] grown = morph(rig.hairMask, gw, gh, true);
        byte[] closed = morph(grown, gw, gh, false);
        for (int i = 0; i < closed.length; i++) {
            rig.hairMask[i] = (byte) (closed[i] != 0 && subject[i] > 0.5f ? 1 : 0);
        }
    }

    private static byte[] morph(byte[] m, int w, int h, boolean grow) {
        byte[] out = new byte[m.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean v = !grow;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = Math.max(0, Math.min(w - 1, x + dx));
                        int ny = Math.max(0, Math.min(h - 1, y + dy));
                        boolean on = m[ny * w + nx] != 0;
                        v = grow ? v || on : v && on;
                    }
                }
                out[y * w + x] = (byte) (v ? 1 : 0);
            }
        }
        return out;
    }

    /** The skin color under a figure's eyes (its cheeks), or null. */
    private static int[] skinAt(int[] px, int w, int h, CharacterRig fig) {
        float x = (fig.eyeX[0] + fig.eyeX[1]) / 2f * w;
        float y = Math.max(fig.eyeY[0], fig.eyeY[1]) * h;
        float spacing = Math.abs(fig.eyeX[1] - fig.eyeX[0]) * w;
        int ix = Math.round(x);
        int iy = Math.round(y + 0.35f * spacing);
        if (ix < 0 || iy < 0 || ix >= w || iy >= h) {
            return null;
        }
        int c = px[iy * w + ix];
        return new int[] {(c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF};
    }

    private static int lowest(float[] mask, int w, int h) {
        for (int y = h - 1; y >= 0; y--) {
            for (int x = 0; x < w; x++) {
                if (mask[y * w + x] > 0.5f) {
                    return y;
                }
            }
        }
        return h - 1;
    }

    /** The middle of the subject along a row, looking only within {@code reach} of {@code cx}. */
    private static float middleNear(float[] mask, int w, int h, float rowY, float cx, float reach) {
        int row = Math.max(0, Math.min(h - 1, Math.round(rowY)));
        int left = -1;
        int right = -1;
        for (int x = Math.max(0, Math.round(cx - reach)); x <= Math.min(w - 1, Math.round(cx + reach)); x++) {
            if (mask[row * w + x] > 0.5f) {
                if (left < 0) {
                    left = x;
                }
                right = x;
            }
        }
        return left < 0 ? cx : (left + right) / 2f;
    }

    private static float onSubject(float[] mask, int w, int h, float px, float py, float cx) {
        return CharacterRig.onSubject(mask, w, h, px, py, cx);
    }

    private static void put(CharacterRig r, int j, float px, float py, int w, int h) {
        CharacterRig.set(r, j, px, py, w, h);
    }
}
