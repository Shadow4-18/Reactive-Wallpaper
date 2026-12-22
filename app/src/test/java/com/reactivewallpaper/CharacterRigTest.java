package com.reactivewallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CharacterRigTest {
    /** A standing figure: a round head on a body, in a 96 x 192 mask. */
    private static float[] figure(int w, int h) {
        float[] m = new float[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean head = Math.hypot(x - 48, y - 30) < 12;
                boolean body = y >= 42 && y < 180 && Math.abs(x - 48) < 22;
                m[y * w + x] = head || body ? 1f : 0f;
            }
        }
        return m;
    }

    @Test
    public void guessesAPlausibleSkeletonFromTheShape() {
        CharacterRig r = CharacterRig.guess(figure(96, 192), 96, 192);
        assertNotNull(r);
        // Head above neck above chest above hips, all near the middle.
        assertTrue(r.y[CharacterRig.HEAD] < r.y[CharacterRig.NECK]);
        assertTrue(r.y[CharacterRig.NECK] < r.y[CharacterRig.CHEST]);
        assertTrue(r.y[CharacterRig.CHEST] < r.y[CharacterRig.HIPS]);
        assertEquals(0.5f, r.x[CharacterRig.HEAD], 0.05f);
        // Shoulders either side of the chest.
        assertTrue(r.x[CharacterRig.L_SHOULDER] < r.x[CharacterRig.CHEST]);
        assertTrue(r.x[CharacterRig.R_SHOULDER] > r.x[CharacterRig.CHEST]);
        assertNull(CharacterRig.guess(new float[96 * 192], 96, 192));
    }

    @Test
    public void savedAndReadBack() {
        CharacterRig r = CharacterRig.guess(figure(96, 192), 96, 192);
        r.hair = false;
        CharacterRig back = CharacterRig.decode(r.encode());
        assertNotNull(back);
        assertTrue(back.arms);
        assertTrue(!back.hair);
        for (int j = 0; j < CharacterRig.COUNT; j++) {
            assertEquals(r.x[j], back.x[j], 1e-3f);
            assertEquals(r.y[j], back.y[j], 1e-3f);
        }
        assertNull(CharacterRig.decode(""));
        assertNull(CharacterRig.decode("r1;1;1;nonsense"));
    }

    @Test
    public void standsStillWithoutMotionAndNodsOnTheBeat() {
        int pw = 1000;
        int ph = 2000;
        CharacterRig r = CharacterRig.guess(figure(96, 192), 96, 192);
        r.animate(0.016f, 0f, 0f, -1f, 0f);
        r.prepare(pw, ph);
        float[] head = r.posed(CharacterRig.HEAD, pw, ph);
        assertEquals(r.x[CharacterRig.HEAD] * pw, head[0], 0.5f);
        assertEquals(r.y[CharacterRig.HEAD] * ph, head[1], 0.5f);
        // A beat: the head moves, the hips (the root) hardly.
        for (int i = 0; i < 10; i++) {
            r.animate(0.016f, 0.8f, 1f, -1f, 1f);
        }
        r.prepare(pw, ph);
        float[] nod = r.posed(CharacterRig.HEAD, pw, ph);
        float[] hips = r.posed(CharacterRig.HIPS, pw, ph);
        float moved = (float) Math.hypot(nod[0] - head[0], nod[1] - head[1]);
        assertTrue("head moved " + moved, moved > 3f);
        assertTrue("hips " + hips[1], Math.abs(hips[1] - r.y[CharacterRig.HIPS] * ph) < 0.02f * ph);
    }

    @Test
    public void blinksEveryFewSecondsAndReopens() {
        CharacterRig r = CharacterRig.guess(figure(96, 192), 96, 192);
        r.guessEyes(96, 192);
        r.blink = true;
        float most = 0f;
        int blinks = 0;
        boolean wasShut = false;
        for (int i = 0; i < 60 * 15; i++) {
            r.animate(1f / 60f, 0f, 0f, -1f, 0.5f);
            most = Math.max(most, r.eyesClosed());
            boolean shut = r.eyesClosed() > 0.9f;
            if (shut && !wasShut) {
                blinks++;
            }
            wasShut = shut;
        }
        assertTrue("fully shut at some point", most > 0.95f);
        assertTrue("blinks in 15 s: " + blinks, blinks >= 2 && blinks <= 10);
        // It may stop mid-blink; within half a second the eyes are open again.
        for (int i = 0; i < 30 && r.eyesClosed() > 0f; i++) {
            r.animate(1f / 60f, 0f, 0f, -1f, 0.5f);
        }
        assertEquals(0f, r.eyesClosed(), 1e-3f);
        // Eyes either side of the head's middle, on the head.
        assertTrue(r.eyeX[0] < r.x[CharacterRig.HEAD] && r.eyeX[1] > r.x[CharacterRig.HEAD]);
        CharacterRig back = CharacterRig.decode(r.encode());
        assertEquals(r.eyeX[1], back.eyeX[1], 1e-3f);
        assertTrue(back.blink);
        // Older skeletons (before eyes) still load, without blinking.
        StringBuilder old = new StringBuilder("r1;1;1");
        for (int j = 0; j < CharacterRig.COUNT; j++) {
            old.append(';').append(String.format(java.util.Locale.US, "%.4f,%.4f", r.x[j], r.y[j]));
        }
        CharacterRig legacy = CharacterRig.decode(old.toString());
        assertNotNull(legacy);
        assertEquals(r.x[CharacterRig.HEAD], legacy.x[CharacterRig.HEAD], 1e-3f);
        assertTrue(!legacy.blink);
    }

    @Test
    public void bonesComeAndGoWithWhatHangsFromThem() {
        CharacterRig r = CharacterRig.guess(figure(96, 192), 96, 192);
        r.guessEyes(96, 192);
        // A tail from the hips, two bones long; a strand of hair from the right hair's tip.
        int tail = r.addBone(0, CharacterRig.HIPS, 0.7f, 0.9f, CharacterRig.KIND_SWING);
        r.addBone(-1, tail, 0.8f, 0.95f, CharacterRig.KIND_SWING);
        r.addBone(0, CharacterRig.R_HAIR3, 0.7f, 0.6f, CharacterRig.KIND_HAIR);
        assertEquals(3, r.bones.size());
        // Removing the right hair takes its joints below and the strand hanging from them.
        r.remove(0, CharacterRig.R_HAIR1);
        assertTrue(!r.used(CharacterRig.R_HAIR1) && !r.used(CharacterRig.R_HAIR3));
        assertTrue(r.used(CharacterRig.L_HAIR1));
        assertEquals(2, r.bones.size());
        // Removing the tail's first bone takes the second.
        r.removeBone(0);
        assertEquals(0, r.bones.size());
        // The hips stay.
        r.remove(0, CharacterRig.HIPS);
        assertTrue(r.used(CharacterRig.HIPS));
        r.restore(0, false, true);
        assertTrue(r.used(CharacterRig.R_HAIR3));
    }

    @Test
    public void twoFiguresBonesEyesAndHairSurviveSaving() {
        CharacterRig r = CharacterRig.guess(figure(96, 192), 96, 192);
        r.guessEyes(96, 192);
        r.eyeAngle[1] = 0.3f;
        r.talk = true;
        r.mouthAngle = 0.2f;
        CharacterRig second = r.copy();
        second.x[CharacterRig.HEAD] = 0.8f;
        r.more.add(second);
        r.addBone(1, CharacterRig.HEAD, 0.85f, 0.3f, CharacterRig.KIND_HAIR);
        r.remove(1, CharacterRig.L_ELBOW);
        r.newHairMask(96, 192);
        for (int i = 0; i < r.hairMask.length; i += 7) {
            r.hairMask[i] = 1;
        }
        CharacterRig back = CharacterRig.decode(r.encode());
        assertNotNull(back);
        assertEquals(2, back.figures());
        assertEquals(0.8f, back.figure(1).x[CharacterRig.HEAD], 1e-3f);
        assertTrue(!back.figure(1).used(CharacterRig.L_HAND));
        assertEquals(1, back.bones.size());
        assertEquals(1, back.bones.get(0).parentFigure);
        assertEquals(0.3f, back.eyeAngle[1], 1e-3f);
        assertTrue(back.talk);
        assertEquals(r.mouthX, back.mouthX, 1e-3f);
        assertEquals(r.mouthAngle, back.mouthAngle, 1e-3f);
        assertEquals(java.util.Arrays.toString(r.hairMask), java.util.Arrays.toString(back.hairMask));
        assertTrue(back.hasHairLayer());
        // Removing the second figure takes its bone.
        back.removeFigure(1);
        assertEquals(1, back.figures());
        assertEquals(0, back.bones.size());
    }

    @Test
    public void theMouthOpensWithTheSinging() {
        CharacterRig r = CharacterRig.guess(figure(96, 192), 96, 192);
        r.guessEyes(96, 192);
        r.talk = true;
        assertTrue("mouth below the eyes", r.mouthY > r.eyeY[0]);
        for (int i = 0; i < 30; i++) {
            r.animate(1f / 60f, 0f, 0f, -1f, 0.5f, 0f);
        }
        assertEquals(0f, r.mouthOpen(), 0.01f);
        float most = 0f;
        for (int i = 0; i < 30; i++) {
            r.animate(1f / 60f, 0f, 0f, -1f, 0.5f, 0.9f);
            most = Math.max(most, r.mouthOpen());
        }
        assertTrue("open " + most, most > 0.6f);
        for (int i = 0; i < 30; i++) {
            r.animate(1f / 60f, 0f, 0f, -1f, 0.5f, 0f);
        }
        assertTrue("shut again " + r.mouthOpen(), r.mouthOpen() < 0.1f);
    }

    @Test
    public void theMouthTurnsWithATiltedHead() {
        CharacterRig r = new CharacterRig();
        r.eyeX[0] = 0.40f;
        r.eyeY[0] = 0.30f;
        r.eyeX[1] = 0.60f;
        r.eyeY[1] = 0.40f;
        r.guessMouth(100, 100);
        assertEquals(Math.atan2(10, 20), r.mouthAngle, 1e-3);
        // Still below the eyes, square to them: down and to the left.
        assertTrue(r.mouthY > 0.35f);
        assertTrue(r.mouthX < 0.5f);
        r.mouthX = 0.5f;
        CharacterRig back = CharacterRig.decode(r.encode());
        assertEquals(r.mouthAngle, back.mouthAngle, 1e-3f);
    }

    @Test
    public void addedSwingingPartsMoveOnTheirOwn() {
        int pw = 1000;
        int ph = 2000;
        CharacterRig r = CharacterRig.guess(figure(96, 192), 96, 192);
        int tail = r.addBone(0, CharacterRig.HIPS, 0.75f, 0.85f, CharacterRig.KIND_SWING);
        r.animate(0.016f, 0f, 0f, -1f, 0f);
        r.prepare(pw, ph);
        float travel = 0f;
        for (int i = 0; i < 120; i++) {
            r.animate(1f / 60f, 0.5f, 0f, -1f, 1f);
            r.prepare(pw, ph);
        }
        float[] posed = r.posedBone(tail, pw, ph);
        travel = (float) Math.hypot(posed[0] - 0.75f * pw, posed[1] - 0.85f * ph);
        assertTrue("tail moved " + travel, travel > 2f);
    }
}
