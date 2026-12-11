package com.reactivewallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

import org.junit.Test;

public class RigPlacerTest {
    private static final int W = 200;
    private static final int H = 400;
    private static final int SKIN = 0xFFF0DCD8;
    private static final int HAIR = 0xFF14101A;
    private static final int CLOTHES = 0xFF4060A0;
    private static final int BACK = 0xFF808080;

    private static void ellipse(int[] px, boolean[] subject, float cx, float cy, float rx, float ry, int color) {
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                float dx = (x - cx) / rx;
                float dy = (y - cy) / ry;
                if (dx * dx + dy * dy <= 1f) {
                    px[y * W + x] = color;
                    if (subject != null) {
                        subject[y * W + x] = true;
                    }
                }
            }
        }
    }

    private static void rect(int[] px, boolean[] subject, int x0, int y0, int x1, int y1, int color) {
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                px[y * W + x] = color;
                subject[y * W + x] = true;
            }
        }
    }

    @Test
    public void startsFromTheFaceAndGivesHairOnlyWhereThereIsSome() {
        int[] px = new int[W * H];
        boolean[] subject = new boolean[W * H];
        java.util.Arrays.fill(px, BACK);
        // Clothes, a neck, hair around the head, long hair down the left side only, the face and its eyes.
        rect(px, subject, 60, 120, 140, 380, CLOTHES);
        rect(px, subject, 90, 110, 110, 125, SKIN);
        ellipse(px, subject, 100, 75, 44, 50, HAIR);
        rect(px, subject, 56, 75, 73, 230, HAIR);
        ellipse(px, subject, 100, 85, 30, 36, SKIN);
        ellipse(px, null, 88, 80, 7, 4, 0xFF28202C);
        ellipse(px, null, 112, 80, 7, 4, 0xFF28202C);

        int mw = 100;
        int mh = 200;
        float[] grid = new float[mw * mh];
        for (int y = 0; y < mh; y++) {
            for (int x = 0; x < mw; x++) {
                grid[y * mw + x] = subject[(y * 2) * W + x * 2] ? 1f : 0f;
            }
        }
        RigPlacer.Result placed = RigPlacer.place(px, W, H, Collections.singletonList(grid), mw, mh);
        assertNotNull(placed);
        assertEquals(1, placed.figures);
        assertEquals(1, placed.faces);
        CharacterRig r = placed.rig;
        assertEquals(88f, r.eyeX[0] * W, 3f);
        assertEquals(112f, r.eyeX[1] * W, 3f);
        assertEquals(80f, r.eyeY[0] * H, 3f);
        // The head on the face, the neck below it, the body below that.
        assertEquals(100f, r.x[CharacterRig.HEAD] * W, 4f);
        assertTrue(r.y[CharacterRig.NECK] > r.y[CharacterRig.HEAD]);
        assertTrue(r.y[CharacterRig.HIPS] > r.y[CharacterRig.CHEST]);
        assertTrue("mouth below the eyes", r.mouthY * H > 85f && r.mouthY * H < 110f);
        assertTrue(r.talk);
        // Hair on the left, where it hangs down; none on the right.
        assertTrue(r.used(CharacterRig.L_HAIR1));
        assertTrue(r.x[CharacterRig.L_HAIR2] * W < 76f);
        assertTrue(!r.used(CharacterRig.R_HAIR1));
        // The hair's own layer: the long strand, not the clothes.
        assertNotNull(r.hairMask);
        assertTrue(r.isHairAt(64f / W, 180f / H));
        assertTrue(!r.isHairAt(100f / W, 250f / H));
        assertTrue(!r.isHairAt(100f / W, 95f / H));
        assertTrue(r.hasHairLayer());
    }

    @Test
    public void fallsBackToTheShapeWithoutAFace() {
        int[] px = new int[W * H];
        boolean[] subject = new boolean[W * H];
        java.util.Arrays.fill(px, BACK);
        rect(px, subject, 60, 40, 140, 380, CLOTHES);
        int mw = 100;
        int mh = 200;
        float[] grid = new float[mw * mh];
        for (int y = 0; y < mh; y++) {
            for (int x = 0; x < mw; x++) {
                grid[y * mw + x] = subject[(y * 2) * W + x * 2] ? 1f : 0f;
            }
        }
        RigPlacer.Result placed = RigPlacer.place(px, W, H, Collections.singletonList(grid), mw, mh);
        assertNotNull(placed);
        assertEquals(0, placed.faces);
        assertTrue(placed.rig.y[CharacterRig.HEAD] < placed.rig.y[CharacterRig.HIPS]);
    }
}
