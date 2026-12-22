package com.reactivewallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Draws a simple drawn face with its mouth shut, half open and wide open,
 * level and on a tilted head, to check the singing mouth by eye.
 */
@RunWith(AndroidJUnit4.class)
public class MouthSnapshotTest {
    private static final int S = 600;

    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    /** A face: skin, hair over the top, two eyes and a closed mouth line, turned by {@code degrees}. */
    private static Bitmap face(float degrees) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF1B1830);
        c.rotate(degrees, S / 2f, S / 2f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFF6D9C8);
        c.drawRect(250, 420, 350, 600, p);
        c.drawOval(new RectF(150, 110, 450, 470), p);
        p.setColor(0xFF2A2233);
        c.drawArc(new RectF(130, 70, 470, 330), 180, 180, true, p);
        p.setColor(Color.WHITE);
        c.drawOval(new RectF(200, 255, 270, 305), p);
        c.drawOval(new RectF(330, 255, 400, 305), p);
        p.setColor(0xFFB0303A);
        c.drawCircle(235, 280, 18, p);
        c.drawCircle(365, 280, 18, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5);
        p.setColor(0xFF2A1015);
        c.drawLine(178, 258, 280, 252, p);
        c.drawLine(320, 252, 422, 258, p);
        p.setColor(0xFF9A3A44);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawArc(new RectF(270, 360, 330, 392), 20, 140, false, p);
        return b;
    }

    private CharacterRig rig(float degrees) {
        float[] grid = new float[96 * 96];
        for (int y = 10; y < 96; y++) {
            for (int x = 20; x < 76; x++) {
                grid[y * 96 + x] = 1f;
            }
        }
        CharacterRig r = CharacterRig.guess(grid, 96, 96);
        double a = Math.toRadians(degrees);
        float[][] at = {{235, 280}, {365, 280}, {300, 380}};
        float[][] turned = new float[3][];
        for (int i = 0; i < 3; i++) {
            float dx = at[i][0] - S / 2f;
            float dy = at[i][1] - S / 2f;
            turned[i] = new float[] {(float) (S / 2f + dx * Math.cos(a) - dy * Math.sin(a)),
                    (float) (S / 2f + dx * Math.sin(a) + dy * Math.cos(a))};
        }
        for (int side = 0; side < 2; side++) {
            r.eyeX[side] = turned[side][0] / S;
            r.eyeY[side] = turned[side][1] / S;
            r.eyeW[side] = 70f / S;
            r.eyeH[side] = 50f / S;
            r.eyeAngle[side] = (float) a;
        }
        r.mouthX = turned[2][0] / S;
        r.mouthY = turned[2][1] / S;
        r.mouthW = 70f / S;
        r.mouthAngle = (float) a;
        r.talk = true;
        r.blink = false;
        return r;
    }

    @Test
    public void singing() throws Exception {
        float[] opens = {0f, 0.5f, 1f};
        float[] tilts = {0f, 22f};
        Bitmap out = Bitmap.createBitmap(S * opens.length, S * tilts.length, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        for (int row = 0; row < tilts.length; row++) {
            Bitmap picture = face(tilts[row]);
            for (int col = 0; col < opens.length; col++) {
                CharacterRig r = rig(tilts[row]);
                r.animate(1f / 60f, 0f, 0f, -1f, 0f, 0f);
                r.holdMouth(opens[col]);
                r.prepare(S, S);
                Matrix m = new Matrix();
                m.setTranslate(col * S, row * S);
                canvas.drawBitmap(picture, m, paint);
                r.draw(canvas, picture, m, paint);
                r.drawEyes(canvas, picture, m, paint);
                r.drawMouth(canvas, picture, m, paint);
            }
        }
        TestScenes.saveShot(context, "render_mouth_singing", out);
    }
}
