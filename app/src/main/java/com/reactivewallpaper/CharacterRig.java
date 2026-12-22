package com.reactivewallpaper;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Skeletons for the characters in a picture, so they move with the music:
 * they breathe and sway, nod on the beat, their hair swings with a little
 * physics, their eyes blink and their mouths move with the singing.
 *
 * <p>Each figure has the standard joints (hips up to the head, arms, two
 * strands of hair) and its own eyes and mouth; any joint can be removed, and
 * extra bones (more hair, a tail, tentacles, ribbons) can hang from any joint.
 * The joints sit on the picture (0..1 each way); each part of the picture
 * follows the bones nearest it (smooth skinning over a mesh), so the cut-out
 * bends rather than splitting into pieces. With a hair mask, the hair is its
 * own layer: hair bones move only the hair, and the body's bones never pull
 * on it.
 *
 * <p>This object is the first figure; {@link #more} holds any others. Saved
 * as a short text in the look, next to the picture it belongs to.
 */
final class CharacterRig {
    static final int HIPS = 0;
    static final int CHEST = 1;
    static final int NECK = 2;
    static final int HEAD = 3;
    static final int L_SHOULDER = 4;
    static final int L_ELBOW = 5;
    static final int L_HAND = 6;
    static final int R_SHOULDER = 7;
    static final int R_ELBOW = 8;
    static final int R_HAND = 9;
    static final int L_HAIR1 = 10;
    static final int L_HAIR2 = 11;
    static final int L_HAIR3 = 12;
    static final int R_HAIR1 = 13;
    static final int R_HAIR2 = 14;
    static final int R_HAIR3 = 15;
    static final int COUNT = 16;

    static final int[] PARENT = {-1, HIPS, CHEST, NECK, CHEST, L_SHOULDER, L_ELBOW, CHEST, R_SHOULDER, R_ELBOW,
            HEAD, L_HAIR1, L_HAIR2, HEAD, R_HAIR1, R_HAIR2};
    static final String[] NAMES = {"Hips", "Chest", "Neck", "Head", "Left shoulder", "Left elbow", "Left hand",
            "Right shoulder", "Right elbow", "Right hand", "Hair (left)", "Hair (left)", "Hair tip (left)",
            "Hair (right)", "Hair (right)", "Hair tip (right)"};

    /** Added bones: hair (on the hair layer, swings with the head) or a swinging part (tail, tentacle, ribbon). */
    static final int KIND_HAIR = 0;
    static final int KIND_SWING = 1;

    static boolean isArm(int j) {
        return j >= L_SHOULDER && j <= R_HAND;
    }

    static boolean isHair(int j) {
        return j >= L_HAIR1;
    }

    /** A bone added in the editor. */
    static final class Bone {
        float x;
        float y;
        /** The figure whose joint {@link #parentIndex} it hangs from, or -1 when it hangs from added bone {@link #parentIndex}. */
        int parentFigure;
        int parentIndex;
        int kind;

        Bone copy() {
            Bone b = new Bone();
            b.x = x;
            b.y = y;
            b.parentFigure = parentFigure;
            b.parentIndex = parentIndex;
            b.kind = kind;
            return b;
        }
    }

    // ---- this figure ----

    /** Joint positions on the picture, 0..1. */
    final float[] x = new float[COUNT];
    final float[] y = new float[COUNT];
    /** Joints taken off this figure (and everything hanging from them). */
    final boolean[] removed = new boolean[COUNT];
    boolean arms = true;
    boolean hair = true;
    /** Eye centers on the picture (left, right), 0..1. */
    final float[] eyeX = new float[2];
    final float[] eyeY = new float[2];
    /** Each eye's width and height, as fractions of the picture's width. */
    final float[] eyeW = {0.03f, 0.03f};
    final float[] eyeH = {0.021f, 0.021f};
    /** Each eye's turn (radians, clockwise), for tilted heads. */
    final float[] eyeAngle = new float[2];
    boolean blink = true;
    /** The mouth's middle (0..1; x < 0 for none) and width (a fraction of the picture's width). */
    float mouthX = -1f;
    float mouthY;
    float mouthW = 0.04f;
    /** The mouth's turn (radians, clockwise), for tilted heads. */
    float mouthAngle;
    /** Moves the mouth with the vocals. */
    boolean talk;

    // ---- the whole rig (kept on the first figure) ----

    /** Figures after this one. */
    final ArrayList<CharacterRig> more = new ArrayList<>();
    /** Added bones; a bone's parent bone always comes before it. */
    final ArrayList<Bone> bones = new ArrayList<>();
    /** Which parts of the picture are hair (1) on a {@link #hairW} x {@link #hairH} grid, or null for no hair layer. */
    byte[] hairMask;
    int hairW;
    int hairH;

    int figures() {
        return 1 + more.size();
    }

    CharacterRig figure(int f) {
        return f == 0 ? this : more.get(f - 1);
    }

    boolean used(int j) {
        return !removed[j] && !(isArm(j) && !arms) && !(isHair(j) && !hair);
    }

    CharacterRig copy() {
        CharacterRig r = copyFigure();
        for (CharacterRig f : more) {
            r.more.add(f.copyFigure());
        }
        for (Bone b : bones) {
            r.bones.add(b.copy());
        }
        r.hairMask = hairMask == null ? null : hairMask.clone();
        r.hairW = hairW;
        r.hairH = hairH;
        return r;
    }

    /** Takes another figure's joints, eyes, mouth and switches (for placing a figure again). */
    void copyFigureFrom(CharacterRig src) {
        CharacterRig c = src.copyFigure();
        System.arraycopy(c.x, 0, x, 0, COUNT);
        System.arraycopy(c.y, 0, y, 0, COUNT);
        System.arraycopy(c.removed, 0, removed, 0, COUNT);
        arms = c.arms;
        hair = c.hair;
        System.arraycopy(c.eyeX, 0, eyeX, 0, 2);
        System.arraycopy(c.eyeY, 0, eyeY, 0, 2);
        System.arraycopy(c.eyeW, 0, eyeW, 0, 2);
        System.arraycopy(c.eyeH, 0, eyeH, 0, 2);
        System.arraycopy(c.eyeAngle, 0, eyeAngle, 0, 2);
        blink = c.blink;
        mouthX = c.mouthX;
        mouthY = c.mouthY;
        mouthW = c.mouthW;
        mouthAngle = c.mouthAngle;
        talk = c.talk;
    }

    private CharacterRig copyFigure() {
        CharacterRig r = new CharacterRig();
        System.arraycopy(x, 0, r.x, 0, COUNT);
        System.arraycopy(y, 0, r.y, 0, COUNT);
        System.arraycopy(removed, 0, r.removed, 0, COUNT);
        r.arms = arms;
        r.hair = hair;
        System.arraycopy(eyeX, 0, r.eyeX, 0, 2);
        System.arraycopy(eyeY, 0, r.eyeY, 0, 2);
        System.arraycopy(eyeW, 0, r.eyeW, 0, 2);
        System.arraycopy(eyeH, 0, r.eyeH, 0, 2);
        System.arraycopy(eyeAngle, 0, r.eyeAngle, 0, 2);
        r.blink = blink;
        r.mouthX = mouthX;
        r.mouthY = mouthY;
        r.mouthW = mouthW;
        r.mouthAngle = mouthAngle;
        r.talk = talk;
        return r;
    }

    /** Eyes where they usually are on a face: level with the head dot, either side. And the mouth below them. */
    void guessEyes(int pictureWidth, int pictureHeight) {
        float head = Math.abs(y[NECK] - y[HEAD]) * pictureHeight;
        // (Proportions of a drawn face, which has big eyes; the editor's dots fix any picture.)
        float ex = 0.36f * head / pictureWidth;
        float size = Math.max(0.01f, Math.min(0.08f, 0.36f * head / pictureWidth));
        for (int side = 0; side < 2; side++) {
            eyeW[side] = size;
            eyeH[side] = size * 0.7f;
            eyeX[side] = clamp01(x[HEAD] + (side == 0 ? -ex : ex));
            eyeY[side] = clamp01(y[HEAD]);
            eyeAngle[side] = 0f;
        }
        guessMouth(pictureWidth, pictureHeight);
    }

    /** The mouth below the eyes, at a drawn face's proportions. */
    void guessMouth(int pictureWidth, int pictureHeight) {
        float ax = eyeX[0] * pictureWidth;
        float ay = eyeY[0] * pictureHeight;
        float bx = eyeX[1] * pictureWidth;
        float by = eyeY[1] * pictureHeight;
        float spacing = (float) Math.hypot(bx - ax, by - ay);
        if (spacing < 1f) {
            return;
        }
        // Down from between the eyes, square to the line through them (so it follows a tilted head).
        float nx = -(by - ay) / spacing;
        float ny = (bx - ax) / spacing;
        float drop = 0.62f * spacing;
        mouthX = clamp01(((ax + bx) / 2f + nx * drop) / pictureWidth);
        mouthY = clamp01(((ay + by) / 2f + ny * drop) / pictureHeight);
        mouthW = clampEye(0.34f * spacing / pictureWidth);
        float turn = (float) Math.atan2(by - ay, bx - ax);
        mouthAngle = Math.abs(turn) > 0.08f ? clampAngle(turn) : 0f;
    }

    // ---- adding and removing ----

    /** Takes a joint (and everything hanging from it) off figure {@code f}; the hips stay. */
    void remove(int f, int role) {
        if (role == HIPS) {
            return;
        }
        CharacterRig fig = figure(f);
        fig.removed[role] = true;
        for (int j = 0; j < COUNT; j++) {
            for (int p = PARENT[j]; p >= 0; p = PARENT[p]) {
                if (p == role) {
                    fig.removed[j] = true;
                }
            }
        }
        dropOrphans();
    }

    /** Puts back a figure's joints that were removed (as for switching arms or hair back on). */
    void restore(int f, boolean armsToo, boolean hairToo) {
        CharacterRig fig = figure(f);
        for (int j = 0; j < COUNT; j++) {
            if ((armsToo && isArm(j)) || (hairToo && isHair(j))) {
                fig.removed[j] = false;
            }
        }
    }

    /** Removes added bone {@code b} and the bones hanging from it. */
    void removeBone(int b) {
        if (b < 0 || b >= bones.size()) {
            return;
        }
        boolean[] gone = new boolean[bones.size()];
        gone[b] = true;
        for (int i = b + 1; i < bones.size(); i++) {
            Bone bone = bones.get(i);
            if (bone.parentFigure < 0 && gone[bone.parentIndex]) {
                gone[i] = true;
            }
        }
        keepBones(gone);
    }

    /** Adds a bone hanging from figure {@code f}'s joint (or from added bone {@code index} when f is -1); returns its index. */
    int addBone(int f, int index, float bx, float by, int kind) {
        Bone b = new Bone();
        b.parentFigure = f;
        b.parentIndex = index;
        b.x = clamp01(bx);
        b.y = clamp01(by);
        b.kind = kind;
        bones.add(b);
        return bones.size() - 1;
    }

    /** Removes figure {@code f} (not the first) and the bones hanging from it. */
    void removeFigure(int f) {
        if (f <= 0 || f >= figures()) {
            return;
        }
        boolean[] gone = new boolean[bones.size()];
        for (int i = 0; i < bones.size(); i++) {
            Bone bone = bones.get(i);
            gone[i] = bone.parentFigure == f || (bone.parentFigure < 0 && gone[bone.parentIndex]);
        }
        keepBones(gone);
        more.remove(f - 1);
        for (Bone bone : bones) {
            if (bone.parentFigure > f) {
                bone.parentFigure--;
            }
        }
    }

    /** Drops added bones hanging (directly or not) from a removed joint. */
    private void dropOrphans() {
        boolean[] gone = new boolean[bones.size()];
        for (int i = 0; i < bones.size(); i++) {
            Bone bone = bones.get(i);
            gone[i] = bone.parentFigure >= 0 ? !figure(bone.parentFigure).used(bone.parentIndex)
                    && figure(bone.parentFigure).removed[bone.parentIndex] : gone[bone.parentIndex];
        }
        keepBones(gone);
    }

    private void keepBones(boolean[] gone) {
        int[] newIndex = new int[bones.size()];
        ArrayList<Bone> kept = new ArrayList<>();
        for (int i = 0; i < bones.size(); i++) {
            newIndex[i] = gone[i] ? -1 : kept.size();
            if (!gone[i]) {
                kept.add(bones.get(i));
            }
        }
        for (Bone bone : kept) {
            if (bone.parentFigure < 0) {
                bone.parentIndex = newIndex[bone.parentIndex];
            }
        }
        bones.clear();
        bones.addAll(kept);
    }

    // ---- the hair layer ----

    boolean hasHairLayer() {
        if (hairMask == null || hairW <= 0 || hairH <= 0) {
            return false;
        }
        for (int f = 0; f < figures(); f++) {
            for (int j = L_HAIR1; j < COUNT; j++) {
                if (figure(f).used(j)) {
                    return true;
                }
            }
        }
        for (Bone b : bones) {
            if (b.kind == KIND_HAIR) {
                return true;
            }
        }
        return false;
    }

    /** Whether the picture at (u, v) (0..1) is marked as hair. */
    boolean isHairAt(float u, float v) {
        if (hairMask == null) {
            return false;
        }
        int i = Math.max(0, Math.min(hairW - 1, (int) (u * hairW)));
        int j = Math.max(0, Math.min(hairH - 1, (int) (v * hairH)));
        return hairMask[j * hairW + i] != 0;
    }

    /** A new, empty hair mask for a picture of this shape. */
    void newHairMask(int pictureWidth, int pictureHeight) {
        hairW = 96;
        hairH = Math.max(8, Math.min(256, Math.round(96f * pictureHeight / Math.max(1, pictureWidth))));
        hairMask = new byte[hairW * hairH];
    }

    // ---- saving ----

    String encode() {
        try {
            JSONObject o = new JSONObject();
            JSONArray figs = new JSONArray();
            for (int f = 0; f < figures(); f++) {
                CharacterRig fig = figure(f);
                JSONObject jf = new JSONObject();
                JSONArray joints = new JSONArray();
                for (int j = 0; j < COUNT; j++) {
                    joints.put(round(fig.x[j])).put(round(fig.y[j]));
                }
                jf.put("j", joints);
                JSONArray rm = new JSONArray();
                for (int j = 0; j < COUNT; j++) {
                    if (fig.removed[j]) {
                        rm.put(j);
                    }
                }
                jf.put("rm", rm);
                jf.put("a", fig.arms ? 1 : 0).put("h", fig.hair ? 1 : 0).put("b", fig.blink ? 1 : 0);
                JSONArray eyes = new JSONArray();
                for (int side = 0; side < 2; side++) {
                    eyes.put(round(fig.eyeX[side])).put(round(fig.eyeY[side])).put(round(fig.eyeW[side]))
                            .put(round(fig.eyeH[side])).put(round(fig.eyeAngle[side]));
                }
                jf.put("e", eyes);
                jf.put("m", new JSONArray().put(round(fig.mouthX)).put(round(fig.mouthY)).put(round(fig.mouthW))
                        .put(round(fig.mouthAngle)));
                jf.put("t", fig.talk ? 1 : 0);
                figs.put(jf);
            }
            o.put("f", figs);
            JSONArray bs = new JSONArray();
            for (Bone b : bones) {
                bs.put(new JSONArray().put(round(b.x)).put(round(b.y)).put(b.parentFigure).put(b.parentIndex)
                        .put(b.kind));
            }
            o.put("b", bs);
            if (hairMask != null) {
                o.put("hw", hairW).put("hh", hairH).put("hm", packMask(hairMask));
            }
            return "r4;" + o;
        } catch (Exception e) {
            return "";
        }
    }

    private static double round(float v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    /** Run lengths (alternating, starting with 0s), as base-128 numbers, in Base64. */
    static String packMask(byte[] mask) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int i = 0;
        byte value = 0;
        while (i < mask.length) {
            int run = 0;
            while (i < mask.length && (mask[i] != 0) == (value != 0)) {
                run++;
                i++;
            }
            while (run >= 0x80) {
                out.write((run & 0x7F) | 0x80);
                run >>>= 7;
            }
            out.write(run);
            value = (byte) (value == 0 ? 1 : 0);
        }
        return java.util.Base64.getEncoder().encodeToString(out.toByteArray());
    }

    static byte[] unpackMask(String text, int size) {
        byte[] data = java.util.Base64.getDecoder().decode(text);
        byte[] mask = new byte[size];
        int pos = 0;
        int k = 0;
        byte value = 0;
        while (k < data.length) {
            int run = 0;
            int shift = 0;
            int b;
            do {
                b = data[k++] & 0xFF;
                run |= (b & 0x7F) << shift;
                shift += 7;
            } while ((b & 0x80) != 0 && k < data.length);
            for (int n = 0; n < run && pos < size; n++) {
                mask[pos++] = value;
            }
            value = (byte) (value == 0 ? 1 : 0);
        }
        return mask;
    }

    /** The rig saved with {@link #encode}, or null for none (or anything unreadable). */
    static CharacterRig decode(String text) {
        if (text == null) {
            return null;
        }
        if (text.startsWith("r4;")) {
            return decode4(text.substring(3));
        }
        boolean v3 = text.startsWith("r3;");
        boolean v2 = v3 || text.startsWith("r2;");
        if (!v2 && !text.startsWith("r1;")) {
            return null;
        }
        String[] parts = text.split(";");
        int first = v2 ? 5 : 3;
        if (parts.length != first + COUNT + (v2 ? 2 : 0)) {
            return null;
        }
        try {
            CharacterRig r = new CharacterRig();
            r.arms = "1".equals(parts[1]);
            r.hair = "1".equals(parts[2]);
            for (int j = 0; j < COUNT; j++) {
                String[] xy = parts[first + j].split(",");
                r.x[j] = clamp01(Float.parseFloat(xy[0]));
                r.y[j] = clamp01(Float.parseFloat(xy[1]));
            }
            if (v2) {
                r.blink = "1".equals(parts[3]);
                String[] sizes = parts[4].split(",");
                if (v3) {
                    for (int side = 0; side < 2; side++) {
                        r.eyeW[side] = clampEye(Float.parseFloat(sizes[side * 2]));
                        r.eyeH[side] = clampEye(Float.parseFloat(sizes[side * 2 + 1]));
                    }
                } else {
                    float size = clampEye(Float.parseFloat(sizes[0]));
                    for (int side = 0; side < 2; side++) {
                        r.eyeW[side] = size;
                        r.eyeH[side] = size * 0.7f;
                    }
                }
                for (int side = 0; side < 2; side++) {
                    String[] xy = parts[first + COUNT + side].split(",");
                    r.eyeX[side] = clamp01(Float.parseFloat(xy[0]));
                    r.eyeY[side] = clamp01(Float.parseFloat(xy[1]));
                }
            } else {
                // Saved before eyes existed: guess them, but don't start blinking unasked.
                r.guessEyes(1000, 1000);
                r.blink = false;
                r.mouthX = -1f;
            }
            return r;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static CharacterRig decode4(String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONArray figs = o.getJSONArray("f");
            if (figs.length() < 1 || figs.length() > 8) {
                return null;
            }
            CharacterRig r = null;
            for (int f = 0; f < figs.length(); f++) {
                JSONObject jf = figs.getJSONObject(f);
                CharacterRig fig = new CharacterRig();
                JSONArray joints = jf.getJSONArray("j");
                for (int j = 0; j < COUNT; j++) {
                    fig.x[j] = clamp01((float) joints.getDouble(j * 2));
                    fig.y[j] = clamp01((float) joints.getDouble(j * 2 + 1));
                }
                JSONArray rm = jf.optJSONArray("rm");
                if (rm != null) {
                    for (int i = 0; i < rm.length(); i++) {
                        int j = rm.getInt(i);
                        if (j > HIPS && j < COUNT) {
                            fig.removed[j] = true;
                        }
                    }
                }
                fig.arms = jf.optInt("a", 1) == 1;
                fig.hair = jf.optInt("h", 1) == 1;
                fig.blink = jf.optInt("b", 1) == 1;
                JSONArray eyes = jf.getJSONArray("e");
                for (int side = 0; side < 2; side++) {
                    fig.eyeX[side] = clamp01((float) eyes.getDouble(side * 5));
                    fig.eyeY[side] = clamp01((float) eyes.getDouble(side * 5 + 1));
                    fig.eyeW[side] = clampEye((float) eyes.getDouble(side * 5 + 2));
                    fig.eyeH[side] = clampEye((float) eyes.getDouble(side * 5 + 3));
                    fig.eyeAngle[side] = clampAngle((float) eyes.getDouble(side * 5 + 4));
                }
                JSONArray m = jf.getJSONArray("m");
                float mx = (float) m.getDouble(0);
                fig.mouthX = mx < 0f ? -1f : clamp01(mx);
                fig.mouthY = clamp01((float) m.getDouble(1));
                fig.mouthW = clampEye((float) m.getDouble(2));
                fig.mouthAngle = clampAngle((float) m.optDouble(3, 0));
                fig.talk = jf.optInt("t", 0) == 1;
                if (r == null) {
                    r = fig;
                } else {
                    r.more.add(fig);
                }
            }
            JSONArray bs = o.optJSONArray("b");
            if (bs != null) {
                for (int i = 0; i < bs.length(); i++) {
                    JSONArray jb = bs.getJSONArray(i);
                    Bone b = new Bone();
                    b.x = clamp01((float) jb.getDouble(0));
                    b.y = clamp01((float) jb.getDouble(1));
                    b.parentFigure = jb.getInt(2);
                    b.parentIndex = jb.getInt(3);
                    b.kind = jb.getInt(4) == KIND_SWING ? KIND_SWING : KIND_HAIR;
                    boolean valid = b.parentFigure >= 0
                            ? b.parentFigure < r.figures() && b.parentIndex >= 0 && b.parentIndex < COUNT
                            : b.parentFigure == -1 && b.parentIndex >= 0 && b.parentIndex < i;
                    if (!valid) {
                        return null;
                    }
                    r.bones.add(b);
                }
            }
            if (o.has("hm")) {
                int hw = o.getInt("hw");
                int hh = o.getInt("hh");
                if (hw > 0 && hh > 0 && hw <= 512 && hh <= 1024) {
                    r.hairW = hw;
                    r.hairH = hh;
                    r.hairMask = unpackMask(o.getString("hm"), hw * hh);
                }
            }
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    static float clampEye(float v) {
        return Math.max(0.004f, Math.min(0.15f, v));
    }

    static float clampAngle(float a) {
        return Math.max(-1.2f, Math.min(1.2f, a));
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    // ---- placing it from the subject's shape ----

    /**
     * A first guess from the subject mask's shape (w x h, 0..1), by ordinary
     * figure proportions: the figure's height in head-heights tells where
     * neck, shoulders, chest, hips, elbows and hands fall; a picture cut off at
     * the bottom is taken as half-length. Hair falls either side of the head,
     * on the subject. Null if the mask is empty. ({@link RigPlacer} does better
     * when it can find the face.)
     */
    static CharacterRig guess(float[] mask, int w, int h) {
        int top = -1;
        int bottom = -1;
        for (int yy = 0; yy < h; yy++) {
            for (int xx = 0; xx < w; xx++) {
                if (mask[yy * w + xx] > 0.5f) {
                    if (top < 0) {
                        top = yy;
                    }
                    bottom = yy;
                    break;
                }
            }
        }
        if (top < 0 || bottom - top < 4) {
            return null;
        }
        float span = bottom - top;
        boolean halfLength = bottom >= h - 2;
        // A whole figure is about 7 heads tall; a picture cut at the waist or hips shows about 3.3.
        float head = span / (halfLength ? 3.3f : 7.2f);
        CharacterRig r = new CharacterRig();
        float headY = top + 0.5f * head;
        float cx = middle(mask, w, Math.round(headY + 0.6f * head));
        set(r, HEAD, middle(mask, w, Math.round(headY)), headY, w, h);
        set(r, NECK, cx, top + 1.0f * head, w, h);
        set(r, CHEST, cx, top + 1.8f * head, w, h);
        set(r, HIPS, cx, Math.min(h - 1f, top + 3.0f * head), w, h);
        float[][] side = {
                {L_SHOULDER, 1.3f, 0.55f}, {L_ELBOW, 2.4f, 0.75f}, {L_HAND, 3.5f, 0.95f},
                {R_SHOULDER, 1.3f, 0.55f}, {R_ELBOW, 2.4f, 0.75f}, {R_HAND, 3.5f, 0.95f},
                {L_HAIR1, 1.0f, 0.7f}, {L_HAIR2, 1.8f, 0.85f}, {L_HAIR3, 2.7f, 0.9f},
                {R_HAIR1, 1.0f, 0.7f}, {R_HAIR2, 1.8f, 0.85f}, {R_HAIR3, 2.7f, 0.9f},
        };
        for (float[] s : side) {
            int j = (int) s[0];
            boolean left = j == L_SHOULDER || j == L_ELBOW || j == L_HAND || (j >= L_HAIR1 && j <= L_HAIR3);
            float py = Math.min(h - 1f, top + s[1] * head);
            float px = cx + (left ? -1f : 1f) * s[2] * head;
            set(r, j, onSubject(mask, w, h, px, py, cx), py, w, h);
        }
        return r;
    }

    /** Moves a point toward the middle until it's on the subject (so dots don't start in empty space). */
    static float onSubject(float[] mask, int w, int h, float px, float py, float cx) {
        int row = Math.max(0, Math.min(h - 1, Math.round(py)));
        float x = px;
        for (int step = 0; step < w; step++) {
            int col = Math.max(0, Math.min(w - 1, Math.round(x)));
            if (mask[row * w + col] > 0.5f || Math.abs(x - cx) < 1f) {
                return x;
            }
            x += x < cx ? 1f : -1f;
        }
        return px;
    }

    /** The middle of the subject along a row (or of the picture if the row is empty). */
    static float middle(float[] mask, int w, int row) {
        int h = mask.length / w;
        row = Math.max(0, Math.min(h - 1, row));
        int left = -1;
        int right = -1;
        for (int xx = 0; xx < w; xx++) {
            if (mask[row * w + xx] > 0.5f) {
                if (left < 0) {
                    left = xx;
                }
                right = xx;
            }
        }
        return left < 0 ? (w - 1) / 2f : (left + right) / 2f;
    }

    static void set(CharacterRig r, int j, float px, float py, int w, int h) {
        r.x[j] = clamp01(px / Math.max(1, w - 1));
        r.y[j] = clamp01(py / Math.max(1, h - 1));
    }

    // ---- the joints of every figure in one list ----

    // Figure f's joint j is f * COUNT + j; added bone b is figures() * COUNT + b.
    private int total;
    private float[] jx;
    private float[] jy;
    private int[] jparent;
    private int[] jfigure;
    private boolean[] jused;
    private boolean[] jhair;
    private boolean[] jswing;
    private int[] jdepth;

    private void flatten() {
        int figs = figures();
        total = figs * COUNT + bones.size();
        jx = new float[total];
        jy = new float[total];
        jparent = new int[total];
        jfigure = new int[total];
        jused = new boolean[total];
        jhair = new boolean[total];
        jswing = new boolean[total];
        jdepth = new int[total];
        for (int f = 0; f < figs; f++) {
            CharacterRig fig = figure(f);
            for (int j = 0; j < COUNT; j++) {
                int k = f * COUNT + j;
                jx[k] = fig.x[j];
                jy[k] = fig.y[j];
                jparent[k] = PARENT[j] < 0 ? -1 : f * COUNT + PARENT[j];
                jfigure[k] = f;
                jused[k] = fig.used(j);
                jhair[k] = isHair(j);
            }
        }
        for (int b = 0; b < bones.size(); b++) {
            Bone bone = bones.get(b);
            int k = figs * COUNT + b;
            int p = bone.parentFigure >= 0 ? bone.parentFigure * COUNT + bone.parentIndex : figs * COUNT + bone.parentIndex;
            jx[k] = bone.x;
            jy[k] = bone.y;
            jparent[k] = p;
            jfigure[k] = jfigure[p];
            jused[k] = jused[p];
            jhair[k] = bone.kind == KIND_HAIR;
            jswing[k] = bone.kind == KIND_SWING;
            jdepth[k] = jdepth[p] + 1;
        }
    }

    // ---- moving it ----

    /** Joint angles this frame (radians, about each bone's start), and the whole body's bounce. */
    private float[] angle = new float[0];
    private float[] swingVel = new float[0];
    private float[] lastHead = new float[0];
    private float time;
    private float bounce;
    private float groove;
    private float blinkIn = 2.5f;
    private float blinkAge = -1f;
    private boolean doubleBlink;
    /** 0 = eyes open .. 1 = shut. */
    private float closed;
    /** 0 = mouth shut .. 1 = wide open. */
    private float open;
    private float voiceLevel;
    private final java.util.Random random = new java.util.Random();

    void animate(float dt, float bass, float beat, float phase, float amount) {
        animate(dt, bass, beat, phase, amount, 0f);
    }

    /**
     * Advances the motion: a gentle, whole-body sway that never bends far at
     * any one joint (so nothing stretches), a smooth bob in time with the song
     * (on the learned tempo when there is one), hair and swinging parts that
     * follow with a little physics, now and then a blink, and the mouth with
     * the vocals.
     *
     * @param phase  0..1 through the current beat of the learned tempo, or -1 if it isn't known
     * @param amount 0..1, how much it moves
     * @param voice  0..1, how much singing there is (see {@link AudioAnalyzer#voice})
     */
    void animate(float dt, float bass, float beat, float phase, float amount, float voice) {
        if (jx == null) {
            flatten();
        }
        if (angle.length != total) {
            angle = new float[total];
            swingVel = new float[total];
        }
        if (lastHead.length != figures()) {
            lastHead = new float[figures()];
        }
        time += dt;
        // At full amount this is still a light move: big angles stretch a flat picture.
        float a = 0.65f * amount;
        // The groove: smoothed bass (rises quickly, falls slowly).
        groove += (bass - groove) * Math.min(1f, dt * (bass > groove ? 8f : 2f));
        float target;
        if (phase >= 0f) {
            // On the tempo: down on the beat, up between, as a smooth wave.
            target = 0.5f + 0.5f * (float) Math.cos(2 * Math.PI * phase);
            target *= Math.min(1f, 0.35f + groove);
        } else {
            target = beat;
        }
        bounce += (target - bounce) * Math.min(1f, dt * 9f);
        for (int f = 0; f < figures(); f++) {
            // Each figure sways on its own; they all bob to the same music.
            float t = time + 1.7f * f;
            int o = f * COUNT;
            angle[o + HIPS] = 0f;
            angle[o + CHEST] = a * (0.018f * (float) Math.sin(t * 0.55f) + 0.012f * groove);
            angle[o + NECK] = a * 0.012f * (float) Math.sin(t * 0.43f + 1f);
            angle[o + HEAD] = a * (0.03f * (float) Math.sin(t * 0.7f + 0.4f) + 0.035f * bounce);
            angle[o + L_SHOULDER] = a * 0.025f * (float) Math.sin(t * 0.8f);
            angle[o + R_SHOULDER] = -a * 0.025f * (float) Math.sin(t * 0.8f + 0.9f);
            angle[o + L_ELBOW] = a * 0.03f * (float) Math.sin(t * 1.1f + 0.3f);
            angle[o + R_ELBOW] = -a * 0.03f * (float) Math.sin(t * 1.1f + 1.5f);
            angle[o + L_HAND] = 0f;
            angle[o + R_HAND] = 0f;
        }
        float[] headSpeed = new float[figures()];
        for (int f = 0; f < figures(); f++) {
            int o = f * COUNT;
            float headTurn = angle[o + HEAD] + angle[o + NECK] + angle[o + CHEST];
            headSpeed[f] = dt > 0f ? (headTurn - lastHead[f]) / dt : 0f;
            lastHead[f] = headTurn;
        }
        // Hair lags behind the head and swings a little on its own; tails and tentacles wave slower and wider,
        // each bone further down the chain a little later, so the motion travels along it.
        for (int k = 0; k < total; k++) {
            boolean hairJoint = jhair[k];
            if (!hairJoint && !jswing[k]) {
                continue;
            }
            float target2;
            float limit;
            if (hairJoint) {
                target2 = a * 0.045f * (1f + 0.6f * groove) * (float) Math.sin(time * 1.2f + k)
                        - 0.12f * headSpeed[jfigure[k]];
                limit = 0.25f;
            } else {
                target2 = a * 0.08f * (1f + 0.5f * groove) * (float) Math.sin(time * 0.9f - 0.8f * jdepth[k] + k * 0.37f)
                        - 0.1f * headSpeed[jfigure[k]];
                limit = 0.35f;
            }
            float accel = 22f * (target2 - angle[k]) - 4.5f * swingVel[k];
            swingVel[k] += accel * dt;
            angle[k] = Math.max(-limit, Math.min(limit, angle[k] + swingVel[k] * dt));
        }
        animateBlink(dt);
        animateMouth(dt, voice);
    }

    /** Blinks every 2 to 6 seconds, sometimes twice: shuts fast, opens a little slower. */
    private void animateBlink(float dt) {
        if (blinkAge < 0f) {
            blinkIn -= dt;
            if (blinkIn <= 0f) {
                blinkAge = 0f;
                doubleBlink = random.nextFloat() < 0.2f;
            }
            closed = 0f;
            return;
        }
        blinkAge += dt;
        float shut = 0.07f;
        float opening = 0.13f;
        if (blinkAge < shut) {
            closed = blinkAge / shut;
        } else if (blinkAge < shut + 0.04f) {
            closed = 1f;
        } else if (blinkAge < shut + 0.04f + opening) {
            closed = 1f - (blinkAge - shut - 0.04f) / opening;
        } else {
            closed = 0f;
            blinkAge = -1f;
            if (doubleBlink) {
                doubleBlink = false;
                blinkIn = 0.12f;
            } else {
                blinkIn = 2f + random.nextFloat() * 4f;
            }
        }
    }

    /** The mouth opens with the singing: quickly on each syllable, closing between them. */
    private void animateMouth(float dt, float voice) {
        voiceLevel += (voice - voiceLevel) * Math.min(1f, dt * (voice > voiceLevel ? 30f : 14f));
        float want = Math.max(0f, Math.min(1f, (voiceLevel - 0.15f) / 0.55f));
        // Eased, so the jaw swings rather than snaps.
        want = want * want * (3f - 2f * want);
        open += (want - open) * Math.min(1f, dt * (want > open ? 18f : 10f));
    }

    /** How shut the eyes are now, 0..1 (for tests). */
    float eyesClosed() {
        return blink ? closed : 0f;
    }

    /** Holds the mouths this open, 0..1 (for tests). */
    void holdMouth(float amount) {
        open = amount;
    }

    /** How open the mouths are now, 0..1 (for tests). */
    float mouthOpen() {
        return open;
    }

    // ---- skinning ----

    static final int COLS = 40;
    static final int ROWS = 64;
    private static final int INFLUENCES = 3;
    private static final int BODY = 0;
    private static final int HAIR_LAYER = 1;

    private int weightsW;
    private int weightsH;
    private final int[][] boneOf = new int[2][];
    private final float[][] weightOf = new float[2][];
    private final float[] points = new float[(COLS + 1) * (ROWS + 1) * 2];
    private final float[] verts = new float[(COLS + 1) * (ROWS + 1) * 2];
    /** Each joint's 2x3 transform this frame, in picture pixels. */
    private float[][] transform = new float[0][6];
    private boolean hairLayer;

    /** Whether joint k moves the given layer's mesh. */
    private boolean moves(int k, int layer) {
        if (!jused[k]) {
            return false;
        }
        if (!hairLayer) {
            return layer == BODY;
        }
        if (layer == BODY) {
            return !jhair[k];
        }
        // The hair: its own bones, and the head and neck it hangs from.
        int role = k < figures() * COUNT ? k % COUNT : -1;
        return jhair[k] || role == HEAD || role == NECK;
    }

    /** Which bones move each mesh point, and how much (worked out once per picture size). */
    private void weigh(int pw, int ph) {
        if (boneOf[BODY] != null && weightsW == pw && weightsH == ph) {
            return;
        }
        weightsW = pw;
        weightsH = ph;
        hairLayer = hasHairLayer();
        int n = (COLS + 1) * (ROWS + 1);
        for (int layer = 0; layer < 2; layer++) {
            if (layer == HAIR_LAYER && !hairLayer) {
                boneOf[layer] = null;
                weightOf[layer] = null;
                continue;
            }
            int[] bone = new int[n * INFLUENCES];
            float[] weight = new float[n * INFLUENCES];
            int k = 0;
            for (int j = 0; j <= ROWS; j++) {
                for (int i = 0; i <= COLS; i++, k++) {
                    nearest(pw * i / (float) COLS, ph * j / (float) ROWS, pw, ph, layer);
                    for (int slot = 0; slot < INFLUENCES; slot++) {
                        bone[k * INFLUENCES + slot] = near[slot];
                        weight[k * INFLUENCES + slot] = nearW[slot];
                    }
                }
            }
            boneOf[layer] = bone;
            weightOf[layer] = weight;
        }
    }

    private static float segmentDistance(float px, float py, float ax, float ay, float bx, float by) {
        float vx = bx - ax;
        float vy = by - ay;
        float len = vx * vx + vy * vy;
        float t = len > 0f ? Math.max(0f, Math.min(1f, ((px - ax) * vx + (py - ay) * vy) / len)) : 0f;
        float dx = px - (ax + vx * t);
        float dy = py - (ay + vy * t);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    /** Forward kinematics: each bone turns about its start, on top of its parent's motion. */
    private void pose(int pw, int ph) {
        if (transform.length != total) {
            transform = new float[total][6];
        }
        float[] own = new float[6];
        for (int k = 0; k < total; k++) {
            float[] t = transform[k];
            int p = jparent[k];
            float px;
            float py;
            if (p < 0) {
                px = jx[k] * pw;
                py = jy[k] * ph;
            } else {
                px = jx[p] * pw;
                py = jy[p] * ph;
            }
            float c = (float) Math.cos(angle[k]);
            float s = (float) Math.sin(angle[k]);
            // Rotation about (px, py).
            own[0] = c;
            own[1] = -s;
            own[2] = px - c * px + s * py;
            own[3] = s;
            own[4] = c;
            own[5] = py - s * px - c * py;
            if (p < 0) {
                // The whole body dips a little with the bob.
                own[5] += bounce * 0.004f * ph;
                System.arraycopy(own, 0, t, 0, 6);
            } else {
                multiply(transform[p], own, t);
            }
        }
    }

    private static void multiply(float[] a, float[] b, float[] out) {
        float o0 = a[0] * b[0] + a[1] * b[3];
        float o1 = a[0] * b[1] + a[1] * b[4];
        float o2 = a[0] * b[2] + a[1] * b[5] + a[2];
        float o3 = a[3] * b[0] + a[4] * b[3];
        float o4 = a[3] * b[1] + a[4] * b[4];
        float o5 = a[3] * b[2] + a[4] * b[5] + a[5];
        out[0] = o0;
        out[1] = o1;
        out[2] = o2;
        out[3] = o3;
        out[4] = o4;
        out[5] = o5;
    }

    /** Call once per frame (after {@link #animate}) before drawing, with the picture's size. */
    void prepare(int pictureWidth, int pictureHeight) {
        if (jx == null) {
            flatten();
        }
        if (angle.length != total) {
            angle = new float[total];
            swingVel = new float[total];
        }
        weigh(pictureWidth, pictureHeight);
        pose(pictureWidth, pictureHeight);
    }

    /**
     * Draws {@code bitmap} (covering the whole picture, at any size) bent by the
     * skeleton, placed by {@code matrix} (bitmap pixels to the screen). With a
     * hair layer, call {@link #drawHair} after it (and after the eyes and mouth).
     */
    void draw(Canvas canvas, Bitmap bitmap, Matrix matrix, Paint paint) {
        drawMesh(canvas, bitmap, matrix, paint, BODY);
    }

    /** The hair layer on top: only the hair, moved by the hair's own bones. Nothing without a hair layer. */
    void drawHair(Canvas canvas, Bitmap bitmap, Matrix matrix, Paint paint) {
        if (!hairLayer || weightOf[HAIR_LAYER] == null) {
            return;
        }
        Bitmap layer = hairOnly(bitmap);
        if (layer != null) {
            drawMesh(canvas, layer, matrix, paint, HAIR_LAYER);
        }
    }

    private void drawMesh(Canvas canvas, Bitmap bitmap, Matrix matrix, Paint paint, int layer) {
        int pw = weightsW;
        int ph = weightsH;
        float sx = bitmap.getWidth() / (float) pw;
        float sy = bitmap.getHeight() / (float) ph;
        int[] bone = boneOf[layer];
        float[] weight = weightOf[layer];
        int k = 0;
        for (int j = 0; j <= ROWS; j++) {
            for (int i = 0; i <= COLS; i++, k++) {
                float px = pw * i / (float) COLS;
                float py = ph * j / (float) ROWS;
                float ox = 0f;
                float oy = 0f;
                for (int slot = 0; slot < INFLUENCES; slot++) {
                    float w = weight[k * INFLUENCES + slot];
                    float[] t = transform[bone[k * INFLUENCES + slot]];
                    ox += w * (t[0] * px + t[1] * py + t[2]);
                    oy += w * (t[3] * px + t[4] * py + t[5]);
                }
                points[k * 2] = ox * sx;
                points[k * 2 + 1] = oy * sy;
            }
        }
        matrix.mapPoints(verts, points);
        canvas.drawBitmapMesh(bitmap, COLS, ROWS, verts, 0, null, 0, paint);
    }

    private final java.util.WeakHashMap<Bitmap, Bitmap> hairLayers = new java.util.WeakHashMap<>();

    /** {@code bitmap} with everything but the hair cleared (soft-edged), made once per bitmap. */
    private Bitmap hairOnly(Bitmap bitmap) {
        Bitmap layer = hairLayers.get(bitmap);
        if (layer != null) {
            return layer;
        }
        try {
            int[] alpha = new int[hairW * hairH];
            for (int i = 0; i < alpha.length; i++) {
                alpha[i] = hairMask[i] != 0 ? 0xFF000000 : 0;
            }
            Bitmap small = Bitmap.createBitmap(alpha, hairW, hairH, Bitmap.Config.ARGB_8888);
            layer = Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(layer);
            c.drawBitmap(bitmap, 0, 0, null);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            c.drawBitmap(small, null, new android.graphics.Rect(0, 0, bitmap.getWidth(), bitmap.getHeight()), p);
            small.recycle();
        } catch (OutOfMemoryError e) {
            layer = null;
        }
        if (layer != null) {
            hairLayers.put(bitmap, layer);
        }
        return layer;
    }

    // ---- eyes ----

    private static final int EYE_MESH = 12;
    private final java.util.WeakHashMap<Bitmap, Bitmap[]> patchesFor = new java.util.WeakHashMap<>();
    private final java.util.WeakHashMap<Bitmap, android.graphics.Rect[]> rectsFor = new java.util.WeakHashMap<>();
    private final float[] eyePoints = new float[(EYE_MESH + 1) * (EYE_MESH + 1) * 2];
    private final float[] eyeVerts = new float[(EYE_MESH + 1) * (EYE_MESH + 1) * 2];
    private final int[] near = new int[INFLUENCES];
    private final float[] nearW = new float[INFLUENCES];

    /**
     * The patches of the picture each figure's eyes (two each) and mouth (one,
     * below its middle) are drawn from, cut once per bitmap.
     */
    private Bitmap[] patches(Bitmap bitmap, int pw, int ph) {
        Bitmap[] patches = patchesFor.get(bitmap);
        if (patches != null) {
            return patches;
        }
        float sx = bitmap.getWidth() / (float) pw;
        float sy = bitmap.getHeight() / (float) ph;
        int figs = figures();
        patches = new Bitmap[figs * 3];
        android.graphics.Rect[] rects = new android.graphics.Rect[figs * 3];
        for (int f = 0; f < figs; f++) {
            CharacterRig fig = figure(f);
            for (int side = 0; side < 3; side++) {
                float left;
                float top;
                float right;
                float bottom;
                if (side < 2) {
                    // Around the eye, big enough for it turned any way.
                    float rx = fig.eyeW[side] * pw / 2f * 1.7f;
                    float ry = Math.max(fig.eyeH[side] * pw / 2f * 2.4f, rx * 0.6f);
                    float r = fig.eyeAngle[side] == 0f ? 0f : Math.max(rx, ry);
                    float ex = fig.eyeX[side] * pw;
                    float ey = fig.eyeY[side] * ph;
                    left = ex - Math.max(rx, r);
                    right = ex + Math.max(rx, r);
                    top = ey - Math.max(ry, r);
                    bottom = ey + Math.max(ry, r);
                } else {
                    if (fig.mouthX >= 0f) {
                        patches[f * 3 + 2] = mouthPatch(bitmap, fig, pw, ph);
                    }
                    continue;
                }
                android.graphics.Rect rect = new android.graphics.Rect(Math.max(0, Math.round(left * sx)),
                        Math.max(0, Math.round(top * sy)),
                        Math.min(bitmap.getWidth(), Math.round(right * sx)),
                        Math.min(bitmap.getHeight(), Math.round(bottom * sy)));
                rects[f * 3 + side] = rect;
                if (rect.width() > 2 && rect.height() > 2) {
                    patches[f * 3 + side] = Bitmap.createBitmap(bitmap, rect.left, rect.top, rect.width(),
                            rect.height());
                }
            }
        }
        patchesFor.put(bitmap, patches);
        rectsFor.put(bitmap, rects);
        return patches;
    }

    /**
     * Draws the blink over {@code bitmap} as drawn by {@link #draw}: around each
     * eye a small patch of the picture is squeezed toward the lid line (across
     * the eye, however it's turned), so the eyelid slides down over the eye and
     * the lashes close to a line. Nothing is drawn while the eyes are open.
     */
    void drawEyes(Canvas canvas, Bitmap bitmap, Matrix matrix, Paint paint) {
        if (closed <= 0.01f || weightOf[BODY] == null) {
            return;
        }
        int pw = weightsW;
        int ph = weightsH;
        float sx = bitmap.getWidth() / (float) pw;
        float sy = bitmap.getHeight() / (float) ph;
        Bitmap[] patches = patches(bitmap, pw, ph);
        android.graphics.Rect[] rects = rectsFor.get(bitmap);
        for (int f = 0; f < figures(); f++) {
            CharacterRig fig = figure(f);
            if (!fig.blink) {
                continue;
            }
            for (int side = 0; side < 2; side++) {
                Bitmap patch = patches[f * 3 + side];
                if (patch == null) {
                    continue;
                }
                android.graphics.Rect r = rects[f * 3 + side];
                float ex = fig.eyeX[side] * pw;
                float ey = fig.eyeY[side] * ph;
                float hw = fig.eyeW[side] * pw / 2f * 1.7f;
                float hh = Math.max(fig.eyeH[side] * pw / 2f * 2.4f, hw * 0.6f);
                float cos = (float) Math.cos(fig.eyeAngle[side]);
                float sin = (float) Math.sin(fig.eyeAngle[side]);
                // The lids meet a little below the eye's middle, as upper lids do most of the work.
                float lid = 0.3f * fig.eyeH[side] * pw / 2f;
                float left = r.left / sx;
                float top = r.top / sy;
                float right = r.right / sx;
                float bottom = r.bottom / sy;
                int k = 0;
                for (int j = 0; j <= EYE_MESH; j++) {
                    for (int i = 0; i <= EYE_MESH; i++, k++) {
                        float px = left + (right - left) * i / EYE_MESH;
                        float py = top + (bottom - top) * j / EYE_MESH;
                        // Along (a) and across (b) the eye.
                        float a = (px - ex) * cos + (py - ey) * sin;
                        float b = -(px - ex) * sin + (py - ey) * cos;
                        // 1 at the eye's middle, 0 toward the patch's edges (which stay put).
                        float u = a / hw;
                        float v = b / hh;
                        float fade = Math.max(0f, 1f - u * u) * Math.max(0f, 1f - v * v);
                        float nb = lid + (b - lid) * (1f - closed * fade);
                        float qx = ex + a * cos - nb * sin;
                        float qy = ey + a * sin + nb * cos;
                        nearest(px, py, pw, ph, BODY);
                        float ox = 0f;
                        float oy = 0f;
                        for (int slot = 0; slot < INFLUENCES; slot++) {
                            float[] tr = transform[near[slot]];
                            ox += nearW[slot] * (tr[0] * qx + tr[1] * qy + tr[2]);
                            oy += nearW[slot] * (tr[3] * qx + tr[4] * qy + tr[5]);
                        }
                        eyePoints[k * 2] = ox * sx;
                        eyePoints[k * 2 + 1] = oy * sy;
                    }
                }
                matrix.mapPoints(eyeVerts, eyePoints);
                canvas.drawBitmapMesh(patch, EYE_MESH, EYE_MESH, eyeVerts, 0, null, 0, paint);
            }
        }
    }

    // ---- the mouth ----

    /** The jaw patch's grid: fine across, so its top edge follows the opening's curve. */
    private static final int MOUTH_U = 24;
    private static final int MOUTH_V = 8;
    /** The jaw patch reaches this far either side of the mouth's middle, and this far down (times its width). */
    private static final float MOUTH_SIDE = 0.9f;
    private static final float MOUTH_DOWN = 1.1f;
    private final Path mouthPath = new Path();
    private final Path tonguePath = new Path();
    private final Paint mouthPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] mouthPoint = new float[2];
    private final float[] mouthVerts = new float[(MOUTH_U + 1) * (MOUTH_V + 1) * 2];
    private final float[] mouthPoints = new float[(MOUTH_U + 1) * (MOUTH_V + 1) * 2];

    /** The picture from the lips' line down toward the chin, cut square to the mouth's turn. */
    private static Bitmap mouthPatch(Bitmap bitmap, CharacterRig fig, int pw, int ph) {
        float sx = bitmap.getWidth() / (float) pw;
        float sy = bitmap.getHeight() / (float) ph;
        float mw = fig.mouthW * pw;
        int w = Math.round(2f * MOUTH_SIDE * mw * sx);
        int h = Math.round(MOUTH_DOWN * mw * sy);
        if (w < 3 || h < 3) {
            return null;
        }
        Bitmap patch = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Matrix m = new Matrix();
        m.setTranslate(-fig.mouthX * pw * sx, -fig.mouthY * ph * sy);
        m.postRotate((float) -Math.toDegrees(fig.mouthAngle));
        m.postTranslate(w / 2f, 0f);
        new Canvas(patch).drawBitmap(bitmap, m, new Paint(Paint.FILTER_BITMAP_FLAG));
        return patch;
    }

    /** How far the jaw drops across the mouth (-1..1 from corner to corner): round at the bottom, none at the corners. */
    private static float jawShape(float across) {
        float t = 1f - across * across;
        return t <= 0f ? 0f : (float) Math.pow(t, 0.6);
    }

    /**
     * Opens each talking figure's mouth: the lower lip and jaw (a patch from
     * the lips' line down) drop, rounder in the middle, and the gap they leave
     * is filled with the inside of a mouth. Everything follows the mouth's turn.
     */
    void drawMouth(Canvas canvas, Bitmap bitmap, Matrix matrix, Paint paint) {
        if (open <= 0.02f || weightOf[BODY] == null) {
            return;
        }
        int pw = weightsW;
        int ph = weightsH;
        float sx = bitmap.getWidth() / (float) pw;
        float sy = bitmap.getHeight() / (float) ph;
        Bitmap[] patches = patches(bitmap, pw, ph);
        for (int f = 0; f < figures(); f++) {
            CharacterRig fig = figure(f);
            Bitmap patch = patches[f * 3 + 2];
            if (!fig.talk || fig.mouthX < 0f || patch == null) {
                continue;
            }
            float mw = fig.mouthW * pw;
            float mx = fig.mouthX * pw;
            float my = fig.mouthY * ph;
            float ux = (float) Math.cos(fig.mouthAngle);
            float uy = (float) Math.sin(fig.mouthAngle);
            float side = MOUTH_SIDE * mw;
            float down = MOUTH_DOWN * mw;
            float lips = 0.5f * mw;
            float drop = open * 0.42f * mw;
            nearest(mx, my, pw, ph, BODY);
            int k = 0;
            for (int j = 0; j <= MOUTH_V; j++) {
                float v = (float) j / MOUTH_V;
                // The chin moves less than the lip.
                float fall = (1f - v) * (1f - v);
                for (int i = 0; i <= MOUTH_U; i++, k++) {
                    float u = -side + 2f * side * i / MOUTH_U;
                    float d = v * down + drop * jawShape(u / lips) * fall;
                    skin(mx + u * ux - d * uy, my + u * uy + d * ux, mouthPoint);
                    mouthPoints[k * 2] = mouthPoint[0] * sx;
                    mouthPoints[k * 2 + 1] = mouthPoint[1] * sy;
                }
            }
            matrix.mapPoints(mouthVerts, 0, mouthPoints, 0, (MOUTH_U + 1) * (MOUTH_V + 1));
            // The opening: between the lips' line and the dropped lip, reaching a
            // little under the lip (the jaw patch covers that), so no seam shows.
            mouthPath.reset();
            float under = 1.5f / Math.max(0.01f, sy);
            int first = -1;
            int last = -1;
            for (int i = 0; i <= MOUTH_U; i++) {
                float u = -side + 2f * side * i / MOUTH_U;
                if (jawShape(u / lips) > 0f || (i < MOUTH_U && jawShape((u + 2f * side / MOUTH_U) / lips) > 0f)) {
                    if (first < 0) {
                        first = i;
                    }
                    last = i;
                }
            }
            if (first < 0) {
                continue;
            }
            last = Math.min(MOUTH_U, last + 1);
            for (int i = first; i <= last; i++) {
                float u = -side + 2f * side * i / MOUTH_U;
                skin(mx + u * ux, my + u * uy, mouthPoint);
                mouthPoint[0] *= sx;
                mouthPoint[1] *= sy;
                matrix.mapPoints(mouthPoint);
                if (i == first) {
                    mouthPath.moveTo(mouthPoint[0], mouthPoint[1]);
                } else {
                    mouthPath.lineTo(mouthPoint[0], mouthPoint[1]);
                }
            }
            for (int i = last; i >= first; i--) {
                float u = -side + 2f * side * i / MOUTH_U;
                float shape = jawShape(u / lips);
                float d = shape > 0f ? drop * shape + under : 0f;
                skin(mx + u * ux - d * uy, my + u * uy + d * ux, mouthPoint);
                mouthPoint[0] *= sx;
                mouthPoint[1] *= sy;
                matrix.mapPoints(mouthPoint);
                mouthPath.lineTo(mouthPoint[0], mouthPoint[1]);
            }
            mouthPath.close();
            int alpha = paint.getAlpha();
            mouthPaint.setStyle(Paint.Style.FILL);
            mouthPaint.setColor(0xFF2A0A12);
            mouthPaint.setAlpha(alpha);
            canvas.drawPath(mouthPath, mouthPaint);
            // A tongue at the bottom once it's open enough to see.
            if (open > 0.3f) {
                int mid = MOUTH_U / 2;
                float bx = mouthVerts[mid * 2];
                float by = mouthVerts[mid * 2 + 1];
                float tx = mouthVerts[(mid + MOUTH_U / 6) * 2] - mouthVerts[(mid - MOUTH_U / 6) * 2];
                float ty = mouthVerts[(mid + MOUTH_U / 6) * 2 + 1] - mouthVerts[(mid - MOUTH_U / 6) * 2 + 1];
                float r = (float) Math.hypot(tx, ty) * 0.75f;
                canvas.save();
                canvas.clipPath(mouthPath);
                mouthPaint.setStyle(Paint.Style.FILL);
                mouthPaint.setColor(0xFFB24A5C);
                mouthPaint.setAlpha(Math.round(alpha * Math.min(1f, (open - 0.3f) / 0.4f) * 0.85f));
                tonguePath.reset();
                float len = Math.max(1f, (float) Math.hypot(tx, ty));
                tonguePath.addCircle(bx - ty / len * r * 0.35f, by + tx / len * r * 0.35f, r, Path.Direction.CW);
                canvas.drawPath(tonguePath, mouthPaint);
                canvas.restore();
            }
            canvas.drawBitmapMesh(patch, MOUTH_U, MOUTH_V, mouthVerts, 0, null, 0, paint);
        }
    }

    /** Moves a picture point with the body's bones (the ones last found by {@link #nearest}). */
    private void skin(float px, float py, float[] out) {
        float ox = 0f;
        float oy = 0f;
        for (int slot = 0; slot < INFLUENCES; slot++) {
            float[] tr = transform[near[slot]];
            ox += nearW[slot] * (tr[0] * px + tr[1] * py + tr[2]);
            oy += nearW[slot] * (tr[3] * px + tr[4] * py + tr[5]);
        }
        out[0] = ox;
        out[1] = oy;
    }

    private float[] dist = new float[0];

    /** The bones moving a point in a layer's mesh (into {@link #near} and {@link #nearW}). */
    private void nearest(float px, float py, int pw, int ph, int layer) {
        if (dist.length != total) {
            dist = new float[total];
        }
        // Wide, soft blending between bones, so a bend spreads out instead of kinking.
        float soft = 0.06f * (float) Math.hypot(pw, ph);
        for (int k = 0; k < total; k++) {
            if (!moves(k, layer)) {
                dist[k] = Float.MAX_VALUE;
                continue;
            }
            float bx = jx[k] * pw;
            float by = jy[k] * ph;
            float ax;
            float ay;
            int p = jparent[k];
            if (p < 0) {
                // A root holds everything below it.
                ax = bx;
                ay = by;
                by = ph * 2f;
            } else {
                ax = jx[p] * pw;
                ay = jy[p] * ph;
            }
            dist[k] = segmentDistance(px, py, ax, ay, bx, by);
        }
        float sum = 0f;
        for (int slot = 0; slot < INFLUENCES; slot++) {
            int best = 0;
            float bestD = Float.MAX_VALUE;
            for (int k = 0; k < total; k++) {
                if (dist[k] < bestD) {
                    bestD = dist[k];
                    best = k;
                }
            }
            float dd = bestD == Float.MAX_VALUE ? 1e6f : bestD;
            near[slot] = best;
            nearW[slot] = 1f / (float) Math.pow(dd * dd + soft * soft, 2);
            sum += nearW[slot];
            if (bestD < Float.MAX_VALUE) {
                dist[best] = Float.MAX_VALUE;
            }
        }
        for (int slot = 0; slot < INFLUENCES; slot++) {
            nearW[slot] /= sum;
        }
    }

    /** Where figure 0's joint is drawn this frame, in picture pixels (for tests and the editor). */
    float[] posed(int j, int pw, int ph) {
        float[] t = transform[j];
        float px = x[j] * pw;
        float py = y[j] * ph;
        return new float[] {t[0] * px + t[1] * py + t[2], t[3] * px + t[4] * py + t[5]};
    }

    /** Where added bone {@code b}'s end is drawn this frame, in picture pixels (for tests). */
    float[] posedBone(int b, int pw, int ph) {
        float[] t = transform[figures() * COUNT + b];
        Bone bone = bones.get(b);
        float px = bone.x * pw;
        float py = bone.y * ph;
        return new float[] {t[0] * px + t[1] * py + t[2], t[3] * px + t[4] * py + t[5]};
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "CharacterRig(%d figures, %d bones)", figures(), bones.size());
    }
}
