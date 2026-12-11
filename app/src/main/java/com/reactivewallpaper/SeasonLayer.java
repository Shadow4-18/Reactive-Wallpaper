package com.reactivewallpaper;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.Calendar;
import java.util.Random;

/**
 * Seasonal scenes over the wallpaper, in their own natural colors (never
 * tinted by the look): cherry blossom petals, autumn leaves, summer
 * fireflies, winter fairy lights with snow, Halloween embers and bats,
 * and the holidays: New Year's fireworks, Christmas lights, Valentine's
 * hearts and Lunar New Year lanterns. The music nudges each: petals and
 * leaves swirl with the bass, lights glow on the beat, bats flap faster,
 * and fireworks go up on the big beats.
 */
final class SeasonLayer {
    static final int PETALS = 10;
    static final int LEAVES = 11;
    static final int FIREFLIES = 12;
    static final int WINTER = 13;
    static final int HALLOWEEN = 14;
    static final int NEW_YEAR = 15;
    static final int CHRISTMAS = 16;
    static final int VALENTINE = 17;
    static final int LUNAR_NEW_YEAR = 18;

    /** Southern hemisphere (from the saved location), which flips the seasons for "by the date". */
    static volatile boolean southern;

    static boolean isSeason(int kind) {
        return kind >= PETALS && kind <= LUNAR_NEW_YEAR;
    }

    /** Lunar New Year's day (month 1-based, day) for 2025..2040; the festival runs to the Lantern Festival two weeks on. */
    private static final int[][] LUNAR = {
            {2025, 1, 29}, {2026, 2, 17}, {2027, 2, 6}, {2028, 1, 26}, {2029, 2, 13}, {2030, 2, 3},
            {2031, 1, 23}, {2032, 2, 11}, {2033, 1, 31}, {2034, 2, 19}, {2035, 2, 8}, {2036, 1, 28},
            {2037, 2, 15}, {2038, 2, 4}, {2039, 1, 24}, {2040, 2, 12}};

    /** Days from Lunar New Year's day (negative before it), or a large number when unknown or far away. */
    static int daysFromLunarNewYear(Calendar c) {
        int year = c.get(Calendar.YEAR);
        for (int[] d : LUNAR) {
            if (d[0] == year) {
                Calendar day = (Calendar) c.clone();
                day.set(Calendar.MONTH, d[1] - 1);
                day.set(Calendar.DAY_OF_MONTH, d[2]);
                return c.get(Calendar.DAY_OF_YEAR) - day.get(Calendar.DAY_OF_YEAR);
            }
        }
        return 1000;
    }

    /** The holiday for a date, or -1: New Year's (Dec 31 - Jan 1), Christmas (Dec 1-30), Valentine's (Feb 10-14), Lunar New Year (2 days before to the Lantern Festival). */
    static int holidayFor(Calendar c) {
        int month = c.get(Calendar.MONTH);
        int day = c.get(Calendar.DAY_OF_MONTH);
        if ((month == Calendar.DECEMBER && day == 31) || (month == Calendar.JANUARY && day == 1)) {
            return NEW_YEAR;
        }
        if (month == Calendar.DECEMBER) {
            return CHRISTMAS;
        }
        if (month == Calendar.FEBRUARY && day >= 10 && day <= 14) {
            return VALENTINE;
        }
        int lunar = daysFromLunarNewYear(c);
        if (lunar >= -2 && lunar <= 14) {
            return LUNAR_NEW_YEAR;
        }
        return -1;
    }

    /** The scene for a date: spring petals, summer fireflies, autumn leaves (Halloween's last two weeks of October), winter lights. Southern hemisphere seasons are flipped. */
    static int forDate(Calendar c, boolean southern) {
        int holiday = holidayFor(c);
        if (holiday >= 0) {
            return holiday;
        }
        int month = c.get(Calendar.MONTH);
        int day = c.get(Calendar.DAY_OF_MONTH);
        if (month == Calendar.OCTOBER && day >= 15) {
            return HALLOWEEN;
        }
        if (southern) {
            month = (month + 6) % 12;
        }
        switch (month) {
            case Calendar.MARCH:
            case Calendar.APRIL:
            case Calendar.MAY:
                return PETALS;
            case Calendar.JUNE:
            case Calendar.JULY:
            case Calendar.AUGUST:
                return FIREFLIES;
            case Calendar.SEPTEMBER:
            case Calendar.OCTOBER:
            case Calendar.NOVEMBER:
                return LEAVES;
            default:
                return WINTER;
        }
    }

    private static final int MAX = 90;
    private static final int[] PETAL_COLORS = {0xFFFFC4DA, 0xFFFFB0CC, 0xFFF9D6E4, 0xFFFFE6EF};
    private static final int[] LEAF_COLORS = {0xFFE0662A, 0xFFC8402A, 0xFFE8A33A, 0xFF9E5A2C, 0xFFD9852B};
    private static final int[] LIGHT_COLORS = {0xFFFFD27A, 0xFFFF6B6B, 0xFF7BE0A8, 0xFF7AB8FF, 0xFFFFA8E0};
    private static final int[] HEART_COLORS = {0xFFFF4D6D, 0xFFFF758F, 0xFFFF8FAB, 0xFFE5383B, 0xFFFFB3C6};
    private static final int[] XMAS_COLORS = {0xFFFF3B3B, 0xFF3BD16F, 0xFFFFC93B, 0xFF4DA6FF, 0xFFFFF4E0};
    private static final int[] FIREWORK_COLORS = {0xFFFF5E5E, 0xFFFFD45E, 0xFF6BFF8E, 0xFF5EC8FF, 0xFFC77DFF,
            0xFFFF8AD8, 0xFFFFFFFF};

    private final float density;
    private final Random random = new Random(11);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sprite = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final Path shape = new Path();
    private final float[] x = new float[MAX];
    private final float[] y = new float[MAX];
    private final float[] speed = new float[MAX];
    private final float[] size = new float[MAX];
    private final float[] spin = new float[MAX];
    private final float[] phase = new float[MAX];
    private final int[] color = new int[MAX];
    private Bitmap glow;
    private float time;
    private int lastKind = -1;
    // Bats: a few, crossing now and then.
    private final float[] batX = new float[4];
    private final float[] batY = new float[4];
    private final float[] batSpeed = new float[4];
    private final float[] batSize = new float[4];
    private float nextBat = 0.4f;
    // Fireworks: rockets climbing, then sparks.
    private static final int ROCKETS = 6;
    private static final int SPARKS = 360;
    private final float[] rocketX = new float[ROCKETS];
    private final float[] rocketY = new float[ROCKETS];
    private final float[] rocketTop = new float[ROCKETS];
    private final float[] rocketPower = new float[ROCKETS];
    private final boolean[] rocketLive = new boolean[ROCKETS];
    private final float[] sparkX = new float[SPARKS];
    private final float[] sparkY = new float[SPARKS];
    private final float[] sparkVx = new float[SPARKS];
    private final float[] sparkVy = new float[SPARKS];
    private final float[] sparkLife = new float[SPARKS];
    private final float[] sparkMax = new float[SPARKS];
    private final int[] sparkColor = new int[SPARKS];
    private int nextSpark;
    private float nextRocket = 0.3f;
    private float lastBeat;
    private float rocketCooldown;
    private boolean gentle;
    private float flashX;
    private float flashY;
    private float flashLife;

    SeasonLayer(float density) {
        this.density = density;
    }

    /** For reduced flashing: smaller, softer fireworks and calmer twinkling. */
    void setGentle(boolean gentle) {
        this.gentle = gentle;
    }

    private void respawn(int kind, int i, boolean anywhere) {
        x[i] = random.nextFloat() * 1.2f - 0.1f;
        boolean rising = kind == HALLOWEEN || kind == VALENTINE || kind == LUNAR_NEW_YEAR;
        y[i] = anywhere ? random.nextFloat() : (rising ? 1.05f : -0.06f);
        speed[i] = 0.6f + random.nextFloat() * 0.8f;
        float d = random.nextFloat();
        size[i] = 0.35f + 0.65f * d * d;
        spin[i] = random.nextFloat() * 6.28f;
        phase[i] = random.nextFloat() * 6.28f;
        int[] palette = kind == LEAVES ? LEAF_COLORS : kind == WINTER ? LIGHT_COLORS
                : kind == VALENTINE ? HEART_COLORS : PETAL_COLORS;
        color[i] = palette[random.nextInt(palette.length)];
        if (kind == WINTER) {
            // Fairy lights hang in the upper part of the picture and stay put.
            y[i] = 0.04f + random.nextFloat() * 0.45f;
        }
    }

    void draw(Canvas canvas, int w, int h, int kind, float strength, float wind, float bass, float beat, float dt) {
        time += dt;
        if (kind != lastKind) {
            lastKind = kind;
            for (int i = 0; i < MAX; i++) {
                respawn(kind, i, true);
            }
            for (int b = 0; b < batX.length; b++) {
                batX[b] = -1f;
            }
            for (int r = 0; r < ROCKETS; r++) {
                rocketLive[r] = false;
            }
            for (int k = 0; k < SPARKS; k++) {
                sparkLife[k] = 0f;
            }
        }
        if (strength <= 0.01f) {
            return;
        }
        int count = Math.round(MAX * Math.min(1f, 0.25f + 0.75f * strength));
        switch (kind) {
            case PETALS:
            case LEAVES:
                drawFalling(canvas, w, h, kind, count, wind, bass, dt);
                break;
            case FIREFLIES:
                drawFireflies(canvas, w, h, count / 2, beat, dt);
                break;
            case WINTER:
                drawLights(canvas, w, h, count / 2, beat);
                break;
            case HALLOWEEN:
                drawEmbers(canvas, w, h, count, bass, dt, false);
                drawBats(canvas, w, h, beat, dt);
                break;
            case NEW_YEAR:
                drawFireworks(canvas, w, h, strength, beat, dt);
                break;
            case CHRISTMAS:
                drawStrands(canvas, w, h, beat);
                break;
            case VALENTINE:
                drawHearts(canvas, w, h, count / 3, bass, beat, dt);
                break;
            case LUNAR_NEW_YEAR:
                drawEmbers(canvas, w, h, count / 2, bass, dt, true);
                drawLanterns(canvas, w, h, beat);
                break;
            default:
                break;
        }
    }

    /** Petals and leaves: fall, sway and tumble (they flip as they turn), swirling more with the bass. */
    private void drawFalling(Canvas canvas, int w, int h, int kind, int count, float wind, float bass, float dt) {
        boolean leaf = kind == LEAVES;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        for (int i = 0; i < count; i++) {
            float fall = (leaf ? 0.09f : 0.06f) * speed[i] * (0.6f + 0.6f * size[i]);
            y[i] += fall * dt;
            float sway = (float) Math.sin(time * (0.8f + 0.4f * speed[i]) + phase[i]);
            x[i] += ((wind + 0.15f) * 0.04f + sway * (0.03f + 0.03f * bass)) * dt;
            spin[i] += dt * (1.2f + 1.5f * speed[i]) * (1f + bass);
            if (y[i] > 1.06f) {
                respawn(kind, i, false);
            }
            if (x[i] < -0.1f) {
                x[i] += 1.2f;
            } else if (x[i] > 1.1f) {
                x[i] -= 1.2f;
            }
            float r = (leaf ? 13f : 10f) * density * (0.55f + 0.65f * size[i]);
            canvas.save();
            canvas.translate(x[i] * w, y[i] * h);
            canvas.rotate((float) Math.toDegrees(spin[i] * 0.6f));
            // Tumbling: the shape narrows as it turns edge-on.
            canvas.scale(0.25f + 0.75f * Math.abs((float) Math.cos(spin[i])), 1f);
            paint.setColor(color[i]);
            paint.setAlpha((int) (205 + 50 * size[i]));
            if (leaf) {
                leafShape(r);
                canvas.drawPath(shape, paint);
                // A darker vein.
                paint.setColor(0x55000000);
                paint.setStrokeWidth(0.8f * density);
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawLine(0, -r, 0, r, paint);
                paint.setStyle(Paint.Style.FILL);
            } else {
                petalShape(r);
                canvas.drawPath(shape, paint);
            }
            canvas.restore();
        }
    }

    /** A cherry petal: rounded, with the little notch at its tip. */
    private void petalShape(float r) {
        shape.reset();
        shape.moveTo(0, r);
        shape.cubicTo(-r * 0.9f, r * 0.4f, -r * 0.8f, -r * 0.8f, -r * 0.18f, -r);
        shape.lineTo(0, -r * 0.72f);
        shape.lineTo(r * 0.18f, -r);
        shape.cubicTo(r * 0.8f, -r * 0.8f, r * 0.9f, r * 0.4f, 0, r);
        shape.close();
    }

    /** A simple pointed leaf. */
    private void leafShape(float r) {
        shape.reset();
        shape.moveTo(0, -r);
        shape.cubicTo(r * 0.8f, -r * 0.5f, r * 0.7f, r * 0.5f, 0, r);
        shape.cubicTo(-r * 0.7f, r * 0.5f, -r * 0.8f, -r * 0.5f, 0, -r);
        shape.close();
    }

    private Bitmap glow() {
        if (glow == null) {
            int s = 64;
            glow = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new RadialGradient(s / 2f, s / 2f, s / 2f,
                    new int[] {0xFFFFFFFF, 0xAAFFFFFF, 0x33FFFFFF, 0x00FFFFFF}, new float[] {0f, 0.15f, 0.45f, 1f},
                    Shader.TileMode.CLAMP));
            new Canvas(glow).drawCircle(s / 2f, s / 2f, s / 2f, p);
        }
        return glow;
    }

    private final java.util.Map<Integer, android.graphics.ColorFilter> tints = new java.util.HashMap<>();

    private void drawGlow(Canvas canvas, float px, float py, float r, int rgb, float alpha) {
        android.graphics.ColorFilter tint = tints.get(rgb);
        if (tint == null) {
            tint = new android.graphics.PorterDuffColorFilter(rgb | 0xFF000000, android.graphics.PorterDuff.Mode.MULTIPLY);
            tints.put(rgb, tint);
        }
        sprite.setColorFilter(tint);
        sprite.setAlpha((int) (255 * Math.max(0f, Math.min(1f, alpha))));
        dst.set(px - r, py - r, px + r, py + r);
        canvas.drawBitmap(glow(), null, dst, sprite);
    }

    /** Fireflies wander slowly in the lower part of the picture, each blinking on its own, all brighter on the beat. */
    private void drawFireflies(Canvas canvas, int w, int h, int count, float beat, float dt) {
        for (int i = 0; i < count; i++) {
            float px = (float) (0.5f + 0.48f * Math.sin(time * 0.05f * speed[i] + phase[i] * 3f)
                    + 0.04f * Math.sin(time * 0.7f + phase[i])) * w;
            float py = (float) (0.55f + 0.38f * Math.sin(time * 0.04f * speed[i] + phase[i] * 2f)
                    + 0.03f * Math.cos(time * 0.9f + phase[i])) * h;
            float blink = (float) Math.max(0, Math.sin(time * (0.7f + 0.5f * speed[i]) + phase[i] * 5f));
            float glowAmount = Math.min(1f, 0.12f + blink * blink * (1.0f + 0.6f * beat));
            float r = (11f + 13f * size[i]) * density * (0.8f + 0.4f * glowAmount);
            drawGlow(canvas, px, py, r, 0xFFEFFF8A, glowAmount);
            // The bright little body inside the glow.
            drawGlow(canvas, px, py, r * 0.3f, 0xFFFFFFE0, glowAmount);
        }
    }

    /** Fairy lights hang still and twinkle, brighter on the beat (the snow falling past them is the Snow weather's). */
    private void drawLights(Canvas canvas, int w, int h, int count, float beat) {
        for (int i = 0; i < count; i++) {
            float twinkle = 0.55f + 0.45f * (float) Math.sin(time * (1.1f + speed[i]) + phase[i]);
            float r = (10f + 18f * size[i]) * density;
            float lit = Math.min(1f, twinkle * (0.8f + 0.5f * beat));
            drawGlow(canvas, x[i] * w, y[i] * h, r, color[i], lit);
            drawGlow(canvas, x[i] * w, y[i] * h, r * 0.3f, 0xFFFFFFFF, lit * 0.9f);
        }
    }

    /** Embers rise and flicker out, more with the bass. */
    private void drawEmbers(Canvas canvas, int w, int h, int count, float bass, float dt, boolean gold) {
        for (int i = 0; i < count; i++) {
            y[i] -= (0.05f + 0.06f * speed[i]) * (1f + 0.8f * bass) * dt;
            x[i] += 0.015f * (float) Math.sin(time * 1.3f + phase[i]) * dt;
            if (y[i] < -0.05f) {
                respawn(gold ? LUNAR_NEW_YEAR : HALLOWEEN, i, false);
            }
            float flicker = 0.6f + 0.4f * (float) Math.sin(time * 9f + phase[i] * 7f);
            float fade = Math.min(1f, y[i] * 1.6f);
            float r = (7f + 10f * size[i]) * density;
            float lit = Math.min(1f, 1.6f * flicker * fade);
            int c = gold ? (i % 3 == 0 ? 0xFFFF5A3C : 0xFFFFD06A) : (i % 3 == 0 ? 0xFFFFC35A : 0xFFFF7A2E);
            drawGlow(canvas, x[i] * w, y[i] * h, gold ? r * 0.7f : r, c, gold ? lit * 0.8f : lit);
            drawGlow(canvas, x[i] * w, y[i] * h, r * 0.35f, 0xFFFFF0C0, lit);
        }
    }

    /** Now and then a bat or a few flap across, their wings beating faster with the music. */
    private void drawBats(Canvas canvas, int w, int h, float beat, float dt) {
        nextBat -= dt;
        if (nextBat <= 0f) {
            int flock = 1 + random.nextInt(3);
            float startY = 0.1f + random.nextFloat() * 0.35f;
            for (int b = 0, made = 0; b < batX.length && made < flock; b++) {
                if (batX[b] < 0f) {
                    batX[b] = -0.05f - made * 0.08f;
                    batY[b] = startY + made * 0.04f;
                    batSpeed[b] = 0.12f + random.nextFloat() * 0.08f;
                    batSize[b] = 0.7f + random.nextFloat() * 0.6f;
                    made++;
                }
            }
            nextBat = 4f + random.nextFloat() * 7f;
        }
        for (int b = 0; b < batX.length; b++) {
            if (batX[b] < -0.5f) {
                continue;
            }
            batX[b] += batSpeed[b] * dt;
            if (batX[b] > 1.15f) {
                batX[b] = -1f;
                continue;
            }
            // A quick downstroke and a slower upstroke; the body rises a little on each beat of the wings.
            float cycle = (float) ((time * (2.2f + 1.6f * beat) + b * 0.37f) % 1.0);
            float flap = cycle < 0.4f
                    ? 1f - 2f * smooth(cycle / 0.4f)
                    : -1f + 2f * smooth((cycle - 0.4f) / 0.6f);
            float s = 16f * density * batSize[b];
            float bx = batX[b] * w;
            float by = (batY[b] + 0.03f * (float) Math.sin(time * 2.5f + b)) * h + flap * s * 0.12f;
            Path bat = batShape(s, flap);
            canvas.save();
            canvas.translate(bx, by);
            // Lit warm from below by the embers, so a dark bat reads on a dark sky.
            drawGlow(canvas, 0, 0, s * 2.4f, 0xFFFF8A3A, 0.3f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(2f * density);
            paint.setColor(0xB3FF9A4A);
            canvas.drawPath(bat, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xF2100812);
            canvas.drawPath(bat, paint);
            canvas.restore();
        }
    }

    private static float smooth(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    private final Path wing = new Path();
    private final Path batPath = new Path();
    private final android.graphics.Matrix mirror = new android.graphics.Matrix();

    /**
     * One bat as a single outline (body, head with ears, and both wings merged),
     * so its rim light runs only around the outside. {@code flap} is -1 (wings
     * down) .. 1 (up); the wings look narrower at either end of the stroke.
     */
    private Path batShape(float s, float flap) {
        batPath.reset();
        // Body and head with two pointed ears.
        batPath.addOval(-0.17f * s, -0.28f * s, 0.17f * s, 0.38f * s, Path.Direction.CW);
        batPath.addCircle(0, -0.36f * s, 0.15f * s, Path.Direction.CW);
        Path ears = new Path();
        ears.moveTo(-0.13f * s, -0.4f * s);
        ears.lineTo(-0.1f * s, -0.62f * s);
        ears.lineTo(-0.02f * s, -0.45f * s);
        ears.close();
        ears.moveTo(0.13f * s, -0.4f * s);
        ears.lineTo(0.1f * s, -0.62f * s);
        ears.lineTo(0.02f * s, -0.45f * s);
        ears.close();
        batPath.op(ears, Path.Op.UNION);
        // The right wing: leading edge out to the wrist and tip, then a scalloped trailing edge back.
        float span = 1f - 0.22f * Math.abs(flap);
        float wristY = -0.18f * s - 0.5f * s * flap;
        float tipY = -0.1f * s - 0.85f * s * flap;
        wing.reset();
        wing.moveTo(0.08f * s, -0.18f * s);
        wing.quadTo(0.4f * s * span, wristY - 0.12f * s, 0.72f * s * span, wristY);
        wing.lineTo(1.38f * s * span, tipY);
        wing.quadTo(1.12f * s * span, tipY + 0.12f * s, 1.02f * s * span, tipY + 0.38f * s);
        wing.quadTo(0.86f * s * span, wristY + 0.22f * s, 0.7f * s * span, wristY + 0.5f * s);
        wing.quadTo(0.48f * s * span, 0.08f * s, 0.34f * s * span, 0.28f * s);
        wing.quadTo(0.2f * s, 0.14f * s, 0.08f * s, 0.22f * s);
        wing.close();
        batPath.op(wing, Path.Op.UNION);
        // The left wing is its mirror.
        mirror.setScale(-1f, 1f);
        wing.transform(mirror);
        batPath.op(wing, Path.Op.UNION);
        return batPath;
    }

    // ---- New Year's fireworks ----

    /** Rockets go up on the big beats (and now and then in quiet), climb, and burst into falling sparks. */
    private void drawFireworks(Canvas canvas, int w, int h, float strength, float beat, float dt) {
        rocketCooldown -= dt;
        nextRocket -= dt;
        boolean onBeat = beat > 0.55f && lastBeat <= 0.55f && rocketCooldown <= 0f;
        lastBeat = beat;
        if (onBeat || nextRocket <= 0f) {
            launch(onBeat ? 0.8f + 0.4f * beat : 0.7f + 0.3f * random.nextFloat());
            rocketCooldown = gentle ? 1.2f : 0.45f;
            nextRocket = 2.5f + random.nextFloat() * 3f;
        }
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        // Rockets: a bright head with a short fading trail.
        for (int r = 0; r < ROCKETS; r++) {
            if (!rocketLive[r]) {
                continue;
            }
            float climb = 0.75f * dt;
            rocketY[r] -= climb;
            float px = rocketX[r] * w;
            float py = rocketY[r] * h;
            paint.setStrokeWidth(2.5f * density);
            paint.setColor(0xCCFFE2B0);
            canvas.drawLine(px, py, px, py + 0.06f * h, paint);
            drawGlow(canvas, px, py, 12f * density, 0xFFFFE8C0, 1f);
            if (rocketY[r] <= rocketTop[r]) {
                rocketLive[r] = false;
                burst(rocketX[r], rocketY[r], rocketPower[r], strength, w / (float) h);
                flashX = px;
                flashY = py;
                flashLife = 0.35f;
            }
        }
        // A soft bloom where a rocket just burst (none in gentle mode).
        if (flashLife > 0f) {
            flashLife -= dt;
            if (!gentle) {
                drawGlow(canvas, flashX, flashY, 90f * density, 0xFFFFF0D0, Math.max(0f, flashLife / 0.35f) * 0.5f);
            }
        }
        // Sparks: fly out, slow down, fall and fade; each draws a short streak behind it.
        float drag = (float) Math.pow(0.25, dt);
        for (int k = 0; k < SPARKS; k++) {
            if (sparkLife[k] <= 0f) {
                continue;
            }
            sparkLife[k] -= dt;
            sparkVx[k] *= drag;
            sparkVy[k] = sparkVy[k] * drag + 0.09f * dt;
            sparkX[k] += sparkVx[k] * dt;
            sparkY[k] += sparkVy[k] * dt;
            float life = Math.max(0f, sparkLife[k] / sparkMax[k]);
            // Twinkle as they die out (not in gentle mode).
            float twinkle = gentle || life > 0.35f ? 1f : 0.5f + 0.5f * (float) Math.sin(time * 40f + k);
            float a = Math.min(1f, life * 1.6f) * twinkle;
            float px = sparkX[k] * w;
            float py = sparkY[k] * h;
            paint.setStrokeWidth(2.2f * density);
            paint.setColor(sparkColor[k] & 0x00FFFFFF | ((int) (235 * a) << 24));
            canvas.drawLine(px, py, px - sparkVx[k] * w * 0.12f, py - sparkVy[k] * h * 0.12f, paint);
            drawGlow(canvas, px, py, 10f * density * (0.6f + 0.6f * life), sparkColor[k], a);
            drawGlow(canvas, px, py, 3f * density, 0xFFFFFFFF, a * 0.8f);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void launch(float power) {
        for (int r = 0; r < ROCKETS; r++) {
            if (!rocketLive[r]) {
                rocketLive[r] = true;
                rocketX[r] = 0.15f + random.nextFloat() * 0.7f;
                rocketY[r] = 1.02f;
                rocketTop[r] = 0.12f + random.nextFloat() * 0.3f;
                rocketPower[r] = power;
                return;
            }
        }
    }

    /** A ring of sparks in one or two colors; stronger beats make bigger bursts. */
    private void burst(float bx, float by, float power, float strength, float aspect) {
        int n = Math.round((gentle ? 36 : 64) * (0.5f + 0.5f * strength) * (0.7f + 0.5f * power));
        int c1 = FIREWORK_COLORS[random.nextInt(FIREWORK_COLORS.length)];
        int c2 = random.nextFloat() < 0.4f ? FIREWORK_COLORS[random.nextInt(FIREWORK_COLORS.length)] : c1;
        float speed = (gentle ? 0.28f : 0.42f) * (0.7f + 0.5f * power);
        float turn = random.nextFloat() * 6.28f;
        for (int i = 0; i < n; i++) {
            int k = nextSpark;
            nextSpark = (nextSpark + 1) % SPARKS;
            float angle = turn + 6.28f * i / n;
            float v = speed * (0.85f + 0.3f * random.nextFloat());
            sparkX[k] = bx;
            sparkY[k] = by;
            // Speeds in screen widths, so the burst is round on any screen shape.
            sparkVx[k] = (float) Math.cos(angle) * v;
            sparkVy[k] = (float) Math.sin(angle) * v * aspect;
            sparkMax[k] = 1.4f + random.nextFloat() * 0.7f;
            sparkLife[k] = sparkMax[k];
            sparkColor[k] = i % 2 == 0 ? c1 : c2;
        }
    }

    // ---- Christmas lights ----

    /** Three strands of bulbs droop across the top; the colors chase along each strand, stepping on the beat. */
    private void drawStrands(Canvas canvas, int w, int h, float beat) {
        paint.setShader(null);
        int bulbs = 14;
        int step = (int) (time * (gentle ? 1.2f : 2.5f));
        for (int strand = 0; strand < 3; strand++) {
            float top = (0.03f + strand * 0.11f) * h;
            float sag = (0.05f + 0.015f * strand) * h;
            float shift = strand * 0.33f;
            // The wire.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.4f * density);
            paint.setColor(0xCC1E2A1E);
            shape.reset();
            shape.moveTo(-0.05f * w, top);
            shape.quadTo((0.5f + shift - 0.33f) * w, top + 2f * sag, 1.05f * w, top);
            canvas.drawPath(shape, paint);
            paint.setStyle(Paint.Style.FILL);
            for (int b = 0; b < bulbs; b++) {
                float t = (b + 0.5f) / bulbs;
                // A point on the same curve: quadratic Bezier.
                float cx = (0.5f + shift - 0.33f) * w;
                float px = (1 - t) * (1 - t) * (-0.05f * w) + 2 * (1 - t) * t * cx + t * t * 1.05f * w;
                float py = (1 - t) * (1 - t) * top + 2 * (1 - t) * t * (top + 2f * sag) + t * t * top;
                int c = XMAS_COLORS[(b + strand + step) % XMAS_COLORS.length];
                boolean chase = (b + step) % 3 == 0;
                float lit = chase ? Math.min(1f, 0.85f + 0.4f * beat) : 0.55f + 0.2f * beat;
                float r = 15f * density;
                drawGlow(canvas, px, py + 4f * density, r, c, lit);
                // The bulb itself: a little teardrop hanging from the wire, and a socket.
                paint.setColor(0xFF2B3A2B);
                canvas.drawRect(px - 1.8f * density, py - 1f * density, px + 1.8f * density, py + 2.5f * density,
                        paint);
                paint.setColor(c);
                paint.setAlpha((int) (150 + 105 * lit));
                canvas.drawOval(px - 3f * density, py + 1.5f * density, px + 3f * density, py + 9.5f * density,
                        paint);
                drawGlow(canvas, px, py + 5f * density, 3.2f * density, 0xFFFFFFFF, lit * 0.8f);
            }
        }
    }

    // ---- Valentine's hearts ----

    /** Hearts drift up and sway, each beating a little bigger on the beat. */
    private void drawHearts(Canvas canvas, int w, int h, int count, float bass, float beat, float dt) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < count; i++) {
            y[i] -= (0.035f + 0.04f * speed[i]) * (1f + 0.4f * bass) * dt;
            x[i] += 0.02f * (float) Math.sin(time * (0.7f + 0.3f * speed[i]) + phase[i]) * dt;
            if (y[i] < -0.08f) {
                respawn(VALENTINE, i, false);
            }
            float fade = Math.min(1f, y[i] * 2.2f) * Math.min(1f, (1.05f - y[i]) * 6f);
            if (fade <= 0f) {
                continue;
            }
            float pump = 1f + (gentle ? 0.06f : 0.16f) * beat;
            float r = (9f + 12f * size[i]) * density * pump;
            float px = x[i] * w;
            float py = y[i] * h;
            drawGlow(canvas, px, py, r * 2.2f, color[i], 0.35f * fade);
            canvas.save();
            canvas.translate(px, py);
            canvas.rotate(12f * (float) Math.sin(time * 0.9f + phase[i]));
            heartShape(r);
            paint.setColor(color[i]);
            paint.setAlpha((int) (235 * fade));
            canvas.drawPath(shape, paint);
            // A soft highlight on the upper left lobe.
            paint.setColor(0xFFFFFFFF);
            paint.setAlpha((int) (90 * fade));
            canvas.drawCircle(-0.45f * r, -0.35f * r, 0.18f * r, paint);
            canvas.restore();
        }
    }

    /** A heart about 2r wide, centered on the origin. */
    private void heartShape(float r) {
        shape.reset();
        shape.moveTo(0, 0.9f * r);
        shape.cubicTo(-1.3f * r, 0.05f * r, -1.05f * r, -1.05f * r, 0, -0.45f * r);
        shape.cubicTo(1.05f * r, -1.05f * r, 1.3f * r, 0.05f * r, 0, 0.9f * r);
        shape.close();
    }

    // ---- Lunar New Year lanterns ----

    private final RectF oval = new RectF();

    /** Red lanterns hang from the top and swing gently, glowing warmer on the beat. */
    private void drawLanterns(Canvas canvas, int w, int h, float beat) {
        int n = 5;
        paint.setShader(null);
        for (int i = 0; i < n; i++) {
            float ax = (i + 0.5f) / n * w;
            float hang = (0.08f + 0.07f * ((i * 7) % 3)) * h;
            float swing = (gentle ? 3f : 6f) * (float) Math.sin(time * 0.8f + i * 1.7f) + (gentle ? 0f : 3f * beat);
            float r = 26f * density * (i % 2 == 0 ? 1f : 0.82f);
            canvas.save();
            canvas.translate(ax, 0);
            canvas.rotate(swing);
            // The cord.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * density);
            paint.setColor(0xFFB8862B);
            canvas.drawLine(0, 0, 0, hang - r * 0.85f, paint);
            float cy = hang;
            float lit = Math.min(1f, 0.7f + 0.35f * beat);
            drawGlow(canvas, 0, cy, r * 2.6f, 0xFFFF5030, 0.45f * lit);
            // The body: a round red paper lantern with darker ribs.
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(0, cy, r * 1.2f, new int[] {0xFFFFB347, 0xFFE8281E, 0xFF9E1010},
                    new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            oval.set(-r * 1.15f, cy - r * 0.85f, r * 1.15f, cy + r * 0.85f);
            canvas.drawOval(oval, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.1f * density);
            paint.setColor(0x66600000);
            for (float k : new float[] {0.35f, 0.7f}) {
                oval.set(-r * 1.15f * k, cy - r * 0.85f, r * 1.15f * k, cy + r * 0.85f);
                canvas.drawOval(oval, paint);
            }
            // Gold caps top and bottom, and a tassel.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFE8B84A);
            canvas.drawRect(-r * 0.45f, cy - r * 0.98f, r * 0.45f, cy - r * 0.78f, paint);
            canvas.drawRect(-r * 0.45f, cy + r * 0.78f, r * 0.45f, cy + r * 0.98f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.2f * density);
            paint.setColor(0xFFD9342B);
            for (int t = -2; t <= 2; t++) {
                canvas.drawLine(t * 1.6f * density, cy + r * 0.98f, t * 2.2f * density, cy + r * 1.7f, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            canvas.restore();
        }
    }

    void release() {
        if (glow != null) {
            glow.recycle();
            glow = null;
        }
    }
}
