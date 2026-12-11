package com.reactivewallpaper;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;

/** Draws the image plus the audio-reactive effects. Shared by the wallpaper and the in-app preview. */
final class WallpaperRenderer {
    private static final float[] DEFAULT_HUES = {185f, 300f};
    private static final PorterDuffXfermode ADD = new PorterDuffXfermode(PorterDuff.Mode.ADD);
    /**
     * Album covers are flat, bright designs rather than neon art: full glow piles up on
     * their large light areas and washes them to white, so they glow more gently.
     */
    private static final float ALBUM_ART_GLOW = 0.35f;

    private final float density;
    private final Paint imagePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backgroundPaint = new Paint();
    private final Matrix matrix = new Matrix();
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final float[] hsv = new float[3];

    private Bitmap image;
    private Bitmap mask;
    /** A tiny copy of the image, scaled up behind it as a soft blurred backdrop. */
    private Bitmap backdrop;
    private final Paint backdropPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix backdropMatrix = new Matrix();
    /** False for backgrounds already made for the screen (album art), which ignore framing. */
    private boolean framed = true;
    /** True once the launcher reports more than one home-screen page. */
    private boolean paged;
    private final CameraRig camera = new CameraRig();
    private TapEffects taps;
    /** GPU effects over the whole frame; created when first needed (Android 13+). */
    private ShaderEffects fx;
    private MediaBackground media;
    private Bitmap mediaFrame;
    private final Matrix mediaMatrix = new Matrix();
    private final Matrix bloomMatrix = new Matrix();
    private final Paint mediaGlowPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private float mediaBreathePhase;
    private float glowFilterCoverage = Float.NaN;
    private float glowFilterHue = Float.NaN;
    private ColorMatrixColorFilter mediaGlowFilter;
    private LivingImage living;
    /** The picture's subject, drawn in front of the effects; null when none is marked. */
    private SubjectLayer subject;
    private final Matrix subjectMatrix = new Matrix();
    private final Matrix auraMatrix = new Matrix();
    private final Paint auraPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final float[] point = new float[2];
    private VisualizerStyles styles;
    /** Unlock intro and charging wave; created when first played. */
    private MomentEffects moments;
    private WallpaperSettings paletteSettings;
    private final VisualizerStyles.Palette palette = position -> colorAt(paletteSettings, position);
    private int auraTint;
    private final Paint rimPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private int rimTint;
    /** This frame's beat, for drawing code that isn't handed it. */
    private float beatLevel;
    private float[] accentHues = DEFAULT_HUES;
    private float time;
    private float swayPhase;
    private int gradientHeight = -1;

    // Parallax inputs (-1..1) and their smoothed values.
    private float tiltX;
    private float tiltY;
    private float swipe;
    private float smoothTiltX;
    private float smoothTiltY;
    private float smoothSwipe;
    /**
     * How the picture moved this frame around the ring's center (shift, zoom,
     * turn), so a ring visualizer can move exactly with the artwork under it;
     * {@code ringFollows} is false when there's no picture.
     */
    private boolean ringFollows;
    private float ringShiftX;
    private float ringShiftY;
    private float ringZoom = 1f;
    private float ringAngle;
    private float parallaxX;
    private float parallaxY;

    private float cyclePhase;
    private float appliedHue = Float.NaN;
    private ColorMatrixColorFilter hueFilter;
    private boolean saving;

    WallpaperRenderer(float density) {
        this.density = density;
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    /**
     * Takes ownership of the image and its painted glow mask (may be null);
     * the previous ones are recycled.
     */
    void setImage(Bitmap bitmap, Bitmap glowMask) {
        if (image != null && image != bitmap) {
            image.recycle();
        }
        if (mask != null && mask != glowMask) {
            mask.recycle();
        }
        if (living != null) {
            living.release();
            living = null;
        }
        if (backdrop != null) {
            backdrop.recycle();
            backdrop = null;
        }
        // A subject belongs to the picture it was cut from.
        setSubject(null);
        depthWarp = null;
        image = bitmap;
        mask = glowMask;
        accentHues = bitmap != null ? ImageStore.accentHues(bitmap) : DEFAULT_HUES;
        if (bitmap != null) {
            // Scaling a tiny copy back up with filtering blurs it smoothly, for almost no cost.
            int bw = 24;
            int bh = Math.max(1, Math.round(24f * bitmap.getHeight() / bitmap.getWidth()));
            backdrop = Bitmap.createScaledBitmap(bitmap, bw, bh, true);
        }
        if (bitmap != null) {
            living = new LivingImage(bitmap, mask, accentHues, WallpaperSettings.DEFAULT_COVERAGE);
        }
    }

    /**
     * The subject cut from the current image (see {@link SubjectLayer#build}),
     * or null. Takes ownership. Call after {@link #setImage}.
     */
    void setSubject(SubjectLayer layer) {
        // The depth guess puts the subject in front, so it's redone with the new one.
        depthWarp = null;
        if (subject != null && subject != layer) {
            subject.release();
        }
        subject = layer;
    }

    void release() {
        setSubjectTrack(null);
        setImage(null, null);
        setMedia(null);
        if (taps != null) {
            taps.release();
            taps = null;
        }
        if (fx != null) {
            fx.release();
            fx = null;
        }
        if (weather != null) {
            weather.release();
            weather = null;
        }
        if (seasons != null) {
            seasons.release();
            seasons = null;
        }
        if (moments != null) {
            moments.release();
            moments = null;
        }
        if (sparkleSampler != null) {
            sparkleSampler.shutdown();
            sparkleSampler = null;
        }
    }

    // Sparkles on videos and GIFs: their glowing spots are found again a few
    // times a second, off this thread, and the sparkles follow them.
    private static final long SPARKLE_SAMPLE_MS = 200;
    private java.util.concurrent.ExecutorService sparkleSampler;
    private volatile boolean sampling;
    private volatile float[][] sampledSpots;
    private long lastSparkleSample;

    private void followMediaSparkles(WallpaperSettings s) {
        if (living == null || s.particleStyle != WallpaperSettings.PARTICLE_SPARKLES || s.sparkleAmount <= 0f) {
            return;
        }
        float[][] spots = sampledSpots;
        if (spots != null) {
            sampledSpots = null;
            living.moveSparkles(spots[0], spots[1], (int) spots[2][0]);
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (sampling || now - lastSparkleSample < SPARKLE_SAMPLE_MS) {
            return;
        }
        lastSparkleSample = now;
        Bitmap frame = mediaFrame;
        // A GIF's frame is redrawn in place every frame, so take a small copy now; a
        // video frame is its own buffer and is read on the other thread.
        Bitmap toRead = frame.getConfig() == Bitmap.Config.HARDWARE ? frame
                : Bitmap.createScaledBitmap(frame, Math.min(MediaSparkles.SAMPLE_WIDTH, frame.getWidth()),
                        Math.max(1, Math.round(frame.getHeight() * Math.min(MediaSparkles.SAMPLE_WIDTH,
                                frame.getWidth()) / (float) frame.getWidth())), true);
        int rotation = media != null ? media.rotation() : 0;
        float coverage = s.glowCoverage;
        if (sparkleSampler == null) {
            sparkleSampler = java.util.concurrent.Executors.newSingleThreadExecutor();
        }
        sampling = true;
        sparkleSampler.execute(() -> {
            try {
                sampledSpots = MediaSparkles.spots(toRead, rotation, coverage);
            } catch (RuntimeException e) {
                // A frame that couldn't be read: try the next one.
            } finally {
                if (toRead != frame) {
                    toRead.recycle();
                }
                sampling = false;
            }
        });
    }

    /** Plays the unlock intro in the look's style (if it has one). */
    void playIntro(WallpaperSettings s) {
        if (s.unlockIntro != WallpaperSettings.INTRO_OFF) {
            moments().startIntro(s.unlockIntro);
        }
    }

    /** A glow around the edges for an arriving notification; {@code color} 0 uses the look's. */
    void playPulse(int color) {
        moments().startPulse(color);
    }

    /** Plays the charger-connected wave, showing {@code percent} (or -1 for none). */
    void playCharge(int percent) {
        moments().startCharge(percent);
    }

    private MomentEffects moments() {
        if (moments == null) {
            moments = new MomentEffects(density);
        }
        return moments;
    }

    /** A touch on the home screen (or preview) at x, y; {@code moving} while dragging. */
    void touch(float x, float y, boolean moving, WallpaperSettings s) {
        if (s.tapEffect == WallpaperSettings.TAP_OFF) {
            return;
        }
        if (taps == null) {
            taps = new TapEffects();
        }
        int[] colors = {colorAt(s, 0f), colorAt(s, 0.5f), colorAt(s, 1f)};
        taps.touch(s.tapEffect, x, y, moving, colors, density);
        if (s.tapEffect == WallpaperSettings.TAP_RIPPLE && !moving && android.os.Build.VERSION.SDK_INT >= 33) {
            // On Android 13+ the ripple also bends the picture like water.
            if (fx == null) {
                fx = new ShaderEffects(density);
            }
            fx.ripple(x, y);
        }
    }

    /** True while something is still moving without music (a tap effect, a settling camera). */
    boolean isBusy() {
        return (taps != null && taps.isActive()) || (fx != null && fx.isActive())
                || (moments != null && moments.isActive())
                || Math.abs(camera.zoom()) > 0.0005f || Math.abs(camera.angle()) > 0.02f;
    }

    /**
     * A moving background drawn instead of the still image (which stays as its
     * stand-in for sizing, colors and particles). Takes ownership; null for none.
     */
    void setMedia(MediaBackground next) {
        if (media != null && media != next) {
            media.release();
        }
        media = next;
        mediaFrame = null;
    }

    void setMediaPlaying(boolean playing) {
        if (media != null) {
            media.setPlaying(playing);
        }
    }

    /** Phone tilt from {@link TiltSensor}, -1..1 on each axis. */
    void setTilt(float x, float y) {
        tiltX = x;
        tiltY = y;
    }

    /**
     * Home-screen position, -1 (first page) .. 1 (last page).
     * @param pages whether the launcher really scrolls between pages (else swipe parallax is off)
     */
    void setSwipe(float position, boolean pages) {
        swipe = position;
        paged = pages;
    }

    /** False for backgrounds already shaped for the screen, such as album art. */
    void setFramed(boolean framed) {
        this.framed = framed;
    }

    /** Battery saving: draws fewer particles (and pauses screen effects, if chosen). */
    void setSaving(boolean saving) {
        this.saving = saving;
    }

    void draw(Canvas canvas, int w, int h, AudioAnalyzer audio, WallpaperSettings s, float dt) {
        if (!s.reduceFlashing && !s.reduceMotion) {
            drawLook(canvas, w, h, audio, s, dt);
            return;
        }
        // Comfort settings: tone the look down for this frame only (drawing and the
        // editor share one thread, so the look is back as it was before anyone reads it).
        float flash = s.flash;
        float beatFlare = s.beatFlare;
        float fxGlitch = s.fxGlitch;
        float fxSplit = s.fxSplit;
        float shake = s.shake;
        float camPunch = s.camPunch;
        float camTilt = s.camTilt;
        float pulse = s.pulse;
        float sway = s.sway;
        float tilt = s.tiltParallax;
        float swipe = s.swipeParallax;
        float fxRipple = s.fxRipple;
        boolean depthDrift = s.depthDrift;
        float rigAmount = s.rigAmount;
        try {
            if (s.reduceFlashing) {
                // No whole-screen flashes; glitches and beat flares gentle and rare.
                s.flash = Math.min(s.flash, 0.15f);
                s.beatFlare = Math.min(s.beatFlare, 0.35f);
                s.fxGlitch = Math.min(s.fxGlitch, 0.25f);
                s.fxSplit = Math.min(s.fxSplit, 0.4f);
            }
            if (s.reduceMotion) {
                s.shake = 0f;
                s.camPunch = 0f;
                s.camTilt = 0f;
                s.pulse = Math.min(s.pulse, 0.3f);
                s.sway = Math.min(s.sway, 0.4f);
                s.tiltParallax = Math.min(s.tiltParallax, 0.25f);
                s.swipeParallax = Math.min(s.swipeParallax, 0.25f);
                s.fxRipple = Math.min(s.fxRipple, 0.3f);
                s.depthDrift = false;
                s.rigAmount = Math.min(s.rigAmount, 0.3f);
            }
            drawLook(canvas, w, h, audio, s, dt);
        } finally {
            s.flash = flash;
            s.beatFlare = beatFlare;
            s.fxGlitch = fxGlitch;
            s.fxSplit = fxSplit;
            s.shake = shake;
            s.camPunch = camPunch;
            s.camTilt = camTilt;
            s.pulse = pulse;
            s.sway = sway;
            s.tiltParallax = tilt;
            s.swipeParallax = swipe;
            s.fxRipple = fxRipple;
            s.depthDrift = depthDrift;
            s.rigAmount = rigAmount;
        }
    }

    private void drawLook(Canvas canvas, int w, int h, AudioAnalyzer audio, WallpaperSettings s, float dt) {
        boolean tapRipple = s.tapEffect == WallpaperSettings.TAP_RIPPLE;
        boolean effectsPaused = saving && s.saverPausesEffects;
        if (!effectsPaused && ShaderEffects.wanted(s, canvas, tapRipple) && (fx == null || !fx.failed())) {
            if (fx == null) {
                fx = new ShaderEffects(density);
            }
            // Record the whole frame, then draw it through the effects shader.
            drawFrame(fx.begin(w, h), w, h, audio, s, dt);
            float centerY = WallpaperSettings.isRing(s.style) ? h * s.circleY : h * 0.55f;
            fx.end(canvas, w, h, s, audio, dt, centerY);
            return;
        }
        drawFrame(canvas, w, h, audio, s, dt);
    }

    private void drawFrame(Canvas canvas, int w, int h, AudioAnalyzer audio, WallpaperSettings s, float dt) {
        time += dt;
        glideCoverHues(dt);
        swayPhase += dt * s.swaySpeed;
        // With the color cycle off, colors are exactly as set (the phase another look's
        // cycle reached must not linger after switching looks).
        cyclePhase = s.colorCycle > 0f ? (cyclePhase + dt * s.colorCycle * 30f) % 360f : 0f;
        float bass = audio.bass();
        float beat = audio.beat();
        beatLevel = beat;
        camera.update(dt, beat, s.camPunch, s.camTilt);
        if (moments != null) {
            moments.advance(dt);
        }
        updateParallax(w, h, s, dt);
        ColorMatrixColorFilter filter = hueFilter((s.hueShift + cyclePhase) % 360f);
        imagePaint.setColorFilter(s.recolorImage ? filter : null);
        // Hardware bitmaps (video frames) can only be drawn on a hardware canvas.
        mediaFrame = media != null && canvas.isHardwareAccelerated() ? media.frame() : null;

        // Before the background: a moving character needs the background without it behind.
        updateRig(s, bass, beat, audio.bpm() > 0f ? audio.beatPhase() : -1f, audio.voice(), dt);
        drawBackground(canvas, w, h, s, bass, beat);
        if (living != null) {
            if (Math.abs(living.coverage() - s.glowCoverage) > 0.001f) {
                living.release();
                living = new LivingImage(image, mask, accentHues, s.glowCoverage);
            }
            float flare = taps != null ? taps.flare() : 0f;
            float moment = moments != null ? moments.glowBoost() : 0f;
            living.setWarp(depthActive ? depthWarp : null);
            living.setExtraScale((framed ? 1f : ALBUM_ART_GLOW) * (1f + 6f * flare + moment));
            // Particles sit "in front" of the picture, so they move further with parallax.
            living.draw(canvas, matrix, audio, s, dt, density, parallaxX * 1.6f, parallaxY * 1.6f,
                    filter, saving ? 0.5f : 1f, mediaFrame == null);
        }
        if (mediaFrame != null) {
            drawMediaGlow(canvas, w, h, audio, s, dt);
            followMediaSparkles(s);
        }
        if (taps != null) {
            taps.draw(canvas, dt, density);
        }

        boolean subject = subjectShown(s) || trackShown(s);
        if (subject && s.vizFront) {
            // The visualizer can sit in front of the subject instead of behind it.
            drawAnySubject(canvas, s, bass);
            drawVisualizer(canvas, w, h, audio, s, bass, dt);
        } else {
            drawVisualizer(canvas, w, h, audio, s, bass, dt);
            if (subject) {
                drawAnySubject(canvas, s, bass);
            }
        }

        drawWeather(canvas, w, h, s, bass, beat, dt);

        // The flash lights everything, the subject included.
        if (s.flash > 0f && beat > 0.01f) {
            fillPaint.setShader(null);
            fillPaint.setColor(blend(Color.WHITE, colorAt(s, 0.5f), 0.5f));
            fillPaint.setAlpha((int) (255 * Math.min(0.6f, beat * 0.3f * s.flash)));
            canvas.drawRect(0, 0, w, h, fillPaint);
        }
        if (moments != null && moments.isActive()) {
            moments.draw(canvas, w, h, colorAt(s, 0.25f), colorAt(s, 0.8f));
        }
    }

    private void drawVisualizer(Canvas canvas, int w, int h, AudioAnalyzer audio, WallpaperSettings s,
                                float bass, float dt) {
        switch (s.style) {
            case WallpaperSettings.STYLE_BARS:
                drawBars(canvas, w, h, audio.bands(), s);
                break;
            case WallpaperSettings.STYLE_CIRCLE:
                // The ring is lined up with artwork, so it moves with the picture (and is an
                // oval where the picture is stretched).
                canvas.save();
                followPicture(canvas, w, h, s);
                drawCircle(canvas, w, h, audio.bands(), s, bass);
                canvas.restore();
                break;
            case WallpaperSettings.STYLE_WAVE:
                drawWave(canvas, w, h, audio.bands(), s);
                break;
            case WallpaperSettings.STYLE_MIRROR:
                styles().drawMirror(canvas, w, h, audio.bands(), s, palette(s));
                break;
            case WallpaperSettings.STYLE_LED:
                styles().drawLed(canvas, w, h, audio.bands(), s, palette(s), dt);
                break;
            case WallpaperSettings.STYLE_ORB:
                canvas.save();
                followPicture(canvas, w, h, s);
                styles().drawOrb(canvas, w, h, audio.bands(), s, palette(s), bass, dt);
                canvas.restore();
                break;
            case WallpaperSettings.STYLE_LINES:
                styles().drawLines(canvas, w, h, audio.bands(), s, palette(s), dt);
                break;
            default:
                break;
        }
    }

    private DepthWarp depthWarp;
    private boolean depthActive;

    private WeatherLayer weather;
    private SeasonLayer seasons;
    private Weather.State liveWeather = new Weather.State(Weather.CLEAR, 0f, 0f);

    private float[] coverTarget;
    private float[] coverShown;

    /**
     * The playing song's cover's two main hues (see {@link ImageStore#accentHues}),
     * or null when nothing plays; looks using the cover's colors glide to them.
     */
    void setCoverHues(float[] hues) {
        coverTarget = hues;
        if (hues != null && coverShown == null) {
            coverShown = accentHues.clone();
        }
    }

    /** Moves the shown cover colors toward the song's (or back to the picture's), over a second or so. */
    private void glideCoverHues(float dt) {
        if (coverShown == null) {
            return;
        }
        float[] to = coverTarget != null ? coverTarget : accentHues;
        float k = Math.min(1f, dt * 2.5f);
        boolean settled = true;
        for (int i = 0; i < 2; i++) {
            float d = ((to[i] - coverShown[i]) % 360f + 540f) % 360f - 180f;
            coverShown[i] = (coverShown[i] + d * k + 360f) % 360f;
            settled &= Math.abs(d) < 0.5f;
        }
        if (settled && coverTarget == null) {
            coverShown = null;
        }
    }

    /** The weather outside, for looks that follow it. */
    void setLiveWeather(Weather.State state) {
        if (state != null) {
            liveWeather = state;
        }
    }

    private void drawWeather(Canvas canvas, int w, int h, WallpaperSettings s, float bass, float beat, float dt) {
        if (s.weatherMode == WallpaperSettings.WEATHER_OFF || s.weatherAmount <= 0f) {
            return;
        }
        boolean live = s.weatherMode == WallpaperSettings.WEATHER_LIVE;
        int kind = live ? liveWeather.kind : s.weatherMode;
        if (s.weatherMode == WallpaperSettings.WEATHER_SEASON) {
            kind = SeasonLayer.forDate(java.util.Calendar.getInstance(), SeasonLayer.southern);
        }
        if (SeasonLayer.isSeason(kind)) {
            if (seasons == null) {
                seasons = new SeasonLayer(density);
            }
            float amount = s.weatherAmount * 1.2f * (saving ? 0.5f : 1f);
            if (kind == SeasonLayer.WINTER || (kind == SeasonLayer.CHRISTMAS && !SeasonLayer.southern)) {
                // The winter lights' snow is the Snow weather's own soft flakes, a little lighter.
                if (weather == null) {
                    weather = new WeatherLayer(density);
                }
                weather.draw(canvas, w, h, Weather.SNOW, Math.min(1f, amount * 0.6f), 0.15f, bass, beat, dt);
            }
            seasons.setGentle(s.reduceFlashing);
            seasons.draw(canvas, w, h, kind, Math.min(1f, amount), 0.15f, bass, beat, dt);
            return;
        }
        // A chosen kind uses a medium intensity; live weather its own.
        float intensity = live ? liveWeather.intensity : 0.6f;
        float wind = live ? liveWeather.wind : 0.15f;
        if (weather == null) {
            weather = new WeatherLayer(density);
        }
        float strength = intensity * s.weatherAmount * 1.4f * (saving ? 0.5f : 1f);
        // Natural colors: the look's colors and hue shift never tint the weather.
        weather.setGentleLightning(s.reduceFlashing);
        weather.draw(canvas, w, h, kind, Math.min(1f, strength), wind, bass, beat, dt);
    }

    /** Moves, zooms and turns a ring visualizer exactly as the picture under it moved. */
    private void followPicture(Canvas canvas, int w, int h, WallpaperSettings s) {
        float cx = w * s.circleX;
        float cy = h * s.circleY;
        if (ringFollows) {
            canvas.translate(ringShiftX, ringShiftY);
            canvas.rotate(ringAngle, cx, cy);
            canvas.scale(ringZoom, ringZoom, cx, cy);
        } else {
            canvas.translate(parallaxX, parallaxY);
        }
        canvas.scale(1f, s.circleStretch, cx, cy);
    }

    private VisualizerStyles styles() {
        if (styles == null) {
            styles = new VisualizerStyles(density);
        }
        return styles;
    }

    private VisualizerStyles.Palette palette(WallpaperSettings s) {
        paletteSettings = s;
        return palette;
    }

    private SubjectTrack track;
    private Bitmap trackMask;
    private Bitmap trackGlow;
    private Bitmap trackRim;
    private int[] trackPixels;
    private final Matrix trackMatrix = new Matrix();
    private final Paint trackCutPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    /** Where the subject is through the video or GIF (see {@link SubjectTrack}), or null. */
    void setSubjectTrack(SubjectTrack track) {
        this.track = track;
        for (Bitmap b : new Bitmap[] {trackMask, trackGlow, trackRim}) {
            if (b != null) {
                b.recycle();
            }
        }
        trackMask = trackGlow = trackRim = null;
        if (track != null) {
            trackMask = Bitmap.createBitmap(track.width, track.height, Bitmap.Config.ARGB_8888);
            trackGlow = Bitmap.createBitmap(track.width, track.height, Bitmap.Config.ARGB_8888);
            trackRim = Bitmap.createBitmap(track.width, track.height, Bitmap.Config.ARGB_8888);
            trackPixels = new int[track.width * track.height];
            trackCutPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        }
    }

    /** A video or GIF with a tracked subject, playing. */
    private boolean trackShown(WallpaperSettings s) {
        return track != null && s.subjectFront && mediaFrame != null && media != null && image != null
                && media.positionMs() >= 0;
    }

    private void drawAnySubject(Canvas canvas, WallpaperSettings s, float bass) {
        if (subjectShown(s)) {
            drawSubject(canvas, s, bass);
        } else {
            drawTrackedSubject(canvas, s, bass);
        }
    }

    /**
     * The tracked subject of a video or GIF, where it is right now: the light
     * behind it, the frame's subject drawn again over the visualizer, and its outline.
     */
    private void drawTrackedSubject(Canvas canvas, WallpaperSettings s, float bass) {
        long at = media.positionMs();
        trackMatrix.set(matrix);
        trackMatrix.preScale(image.getWidth() / (float) track.width, image.getHeight() / (float) track.height);
        if (s.subjectAura > 0f) {
            track.fill(SubjectTrack.GLOW, at, trackPixels);
            trackGlow.setPixels(trackPixels, 0, track.width, 0, 0, track.width, track.height);
            auraMatrix.set(trackMatrix);
            float grow = 1.04f + 0.06f * bass;
            auraMatrix.postScale(grow, grow, canvas.getWidth() / 2f, canvas.getHeight() / 2f);
            auraPaint.setXfermode(ADD);
            int tint = colorAt(s, 0.5f);
            if (tint != auraTint || auraPaint.getColorFilter() == null) {
                auraTint = tint;
                auraPaint.setColorFilter(new android.graphics.PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN));
            }
            auraPaint.setAlpha((int) (255 * Math.min(1f, s.subjectAura * (0.3f + 0.9f * bass))));
            canvas.drawBitmap(trackGlow, auraMatrix, auraPaint);
        }
        // The frame again, cut down to the subject, over everything drawn so far.
        track.fill(SubjectTrack.MASK, at, trackPixels);
        trackMask.setPixels(trackPixels, 0, track.width, 0, 0, track.width, track.height);
        int layer = canvas.saveLayer(null, null);
        canvas.drawBitmap(mediaFrame, mediaMatrix, imagePaint);
        canvas.drawBitmap(trackMask, trackMatrix, trackCutPaint);
        canvas.restoreToCount(layer);
        if (s.subjectRim > 0f) {
            track.fill(SubjectTrack.RIM, at, trackPixels);
            trackRim.setPixels(trackPixels, 0, track.width, 0, 0, track.width, track.height);
            int tint = s.subjectRimColor < 0f ? Color.WHITE : colorAt(s, s.subjectRimColor);
            if (tint != rimTint || rimPaint.getColorFilter() == null) {
                rimTint = tint;
                rimPaint.setColorFilter(new android.graphics.PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN));
            }
            rimPaint.setXfermode(ADD);
            float flare = Math.max(beatLevel, bass);
            rimPaint.setAlpha((int) (255 * Math.min(1f, s.subjectRim * (0.35f + 0.9f * flare))));
            canvas.drawBitmap(trackRim, trackMatrix, rimPaint);
        }
    }

    /** Only still pictures have a subject to lift out; videos and GIFs move on their own. */
    private boolean subjectShown(WallpaperSettings s) {
        return subject != null && s.subjectFront && mediaFrame == null && image != null;
    }

    /**
     * Draws the subject over everything drawn so far: a soft colored light
     * behind it that swells with the bass, then the cut-out itself, which moves
     * a little more than the background with tilt and sway and steps toward
     * the viewer on bass, so it reads as standing in front.
     */
    private CharacterRig rig;
    private String rigText = "";
    private boolean rigActive;

    /** Moves the rigged character (if the look has one) for this frame. */
    private void updateRig(WallpaperSettings s, float bass, float beat, float phase, float voice, float dt) {
        if (!s.rig.equals(rigText)) {
            rigText = s.rig;
            rig = CharacterRig.decode(s.rig);
        }
        rigActive = rig != null && s.rigAmount > 0f && subjectShown(s);
        if (rigActive) {
            rig.animate(dt, bass, beat, phase, s.rigAmount, voice);
            rig.prepare(image.getWidth(), image.getHeight());
        }
    }

    private void drawSubject(Canvas canvas, WallpaperSettings s, float bass) {
        // Back to front; each subject moves by its own share of the depth.
        for (SubjectLayer.Part part : subject.parts) {
            drawSubjectPart(canvas, s, bass, part);
        }
    }

    private void drawSubjectPart(Canvas canvas, WallpaperSettings s, float bass, SubjectLayer.Part part) {
        int bw = image.getWidth();
        int bh = image.getHeight();
        float depth = s.subjectDepth * part.depth;
        point[0] = part.centerX * bw;
        point[1] = part.centerY * bh;
        matrix.mapPoints(point);
        subjectMatrix.set(matrix);
        float pop = 1f + depth * 0.045f * bass;
        subjectMatrix.postScale(pop, pop, point[0], point[1]);
        float floatX = (float) Math.sin(swayPhase * 0.31f) * 3f * density * depth * s.sway;
        float floatY = (float) Math.cos(swayPhase * 0.23f) * 2f * density * depth * s.sway;
        subjectMatrix.postTranslate(parallaxX * depth * 0.9f + floatX, parallaxY * depth * 0.9f + floatY);

        if (s.subjectAura > 0f) {
            Bitmap aura = part.aura;
            auraMatrix.set(subjectMatrix);
            auraMatrix.preScale(bw / (float) aura.getWidth(), bh / (float) aura.getHeight());
            float grow = 1.06f + 0.08f * bass;
            auraMatrix.postScale(grow, grow, point[0], point[1]);
            auraPaint.setXfermode(ADD);
            int tint = colorAt(s, 0.5f);
            if (tint != auraTint || auraPaint.getColorFilter() == null) {
                auraTint = tint;
                auraPaint.setColorFilter(new android.graphics.PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN));
            }
            auraPaint.setAlpha((int) (255 * Math.min(1f, s.subjectAura * (0.3f + 0.9f * bass))));
            canvas.drawBitmap(aura, auraMatrix, auraPaint);
        }
        if (rigActive) {
            rig.draw(canvas, part.cutout, subjectMatrix, imagePaint);
            rig.drawEyes(canvas, part.cutout, subjectMatrix, imagePaint);
            rig.drawMouth(canvas, part.cutout, subjectMatrix, imagePaint);
            rig.drawHair(canvas, part.cutout, subjectMatrix, imagePaint);
        } else {
            canvas.drawBitmap(part.cutout, subjectMatrix, imagePaint);
        }
        if (s.subjectRim > 0f) {
            Bitmap rim = part.rim;
            auraMatrix.set(subjectMatrix);
            auraMatrix.preScale(bw / (float) rim.getWidth(), bh / (float) rim.getHeight());
            int tint = s.subjectRimColor < 0f ? Color.WHITE : colorAt(s, s.subjectRimColor);
            if (tint != rimTint || rimPaint.getColorFilter() == null) {
                rimTint = tint;
                rimPaint.setColorFilter(new android.graphics.PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN));
            }
            rimPaint.setXfermode(ADD);
            // Always faintly lit; flares with the beat and bass.
            float flare = Math.max(beatLevel, bass);
            rimPaint.setAlpha((int) (255 * Math.min(1f, s.subjectRim * (0.35f + 0.9f * flare))));
            if (rigActive) {
                rig.draw(canvas, rim, auraMatrix, rimPaint);
            } else {
                canvas.drawBitmap(rim, auraMatrix, rimPaint);
            }
        }
    }

    private void drawBackground(Canvas canvas, int w, int h, WallpaperSettings s, float bass, float beat) {
        float dx = 0f;
        float dy = 0f;
        float zoom = 1f;
        // How far motion effects can move the picture, as a fraction of the screen.
        float reach = 0f;
        float side = Math.max(1, Math.min(w, h));
        if (s.pulse > 0f) {
            zoom += s.pulse * (0.08f * bass + 0.03f * beat);
        }
        if (s.sway > 0f) {
            // Slow sway so the picture never sits completely still.
            zoom += s.sway * 0.012f * (1f + (float) Math.sin(swayPhase * 0.21f));
            dx += (float) Math.sin(swayPhase * 0.13f) * 5f * density * s.sway;
            dy += (float) Math.cos(swayPhase * 0.17f) * 5f * density * s.sway;
            reach += 5f * density * s.sway / side;
        }
        if (s.tiltParallax > 0f || s.swipeParallax > 0f) {
            dx += parallaxX;
            dy += parallaxY;
            reach += 0.025f * s.tiltParallax + (paged ? 0.04f * s.swipeParallax : 0f);
        }
        zoom += camera.zoom();
        if (moments != null) {
            zoom += moments.zoom();
        }
        float angle = camera.angle();
        if (s.shake > 0f) {
            float amount = 9f * density * s.shake * beat;
            dx += (float) Math.sin(time * 61f) * amount;
            dy += (float) Math.cos(time * 47f) * amount;
            reach += 9f * density * s.shake / side;
        }

        ringFollows = false;
        depthActive = false;
        if (image == null) {
            if (gradientHeight != h) {
                backgroundPaint.setShader(new LinearGradient(0, 0, 0, h,
                        0xFF1A1033, 0xFF05060F, Shader.TileMode.CLAMP));
                gradientHeight = h;
            }
            canvas.drawRect(0, 0, w, h, backgroundPaint);
            return;
        }

        int bw = image.getWidth();
        int bh = image.getHeight();
        float[] fit = fit(bw, bh, w, h, s, framed);
        float sx = fit[0];
        float sy = fit[1];
        float panX = fit[2];
        float panY = fit[3];
        // Only a picture that covers the screen needs zooming to keep its edges hidden in motion.
        boolean covers = bw * sx >= w - 1 && bh * sy >= h - 1
                && Math.abs(panX) <= (bw * sx - w) / 2f + 1 && Math.abs(panY) <= (bh * sy - h) / 2f + 1;
        depthActive = s.depth3d > 0f && mediaFrame == null && !(framed && !covers);
        if (depthActive) {
            if (depthWarp == null) {
                depthWarp = DepthWarp.estimate(image, subject);
            }
            // Near parts shift past far ones by twice the parallax, plus a slow look-around.
            float orbitX = s.depthDrift ? (float) Math.sin(time * 0.29f) * 0.022f * w : 0f;
            float orbitY = s.depthDrift ? (float) Math.cos(time * 0.21f) * 0.012f * h : 0f;
            depthWarp.setOffset(s.depth3d * (2.2f * parallaxX + orbitX), s.depth3d * (2.2f * parallaxY + orbitY));
            reach += s.depth3d * (0.03f * s.tiltParallax + 0.014f);
        }
        if (covers && (!framed || s.hideEdges)) {
            zoom += 2f * reach;
            if (angle != 0f) {
                // Turning a tall rectangle exposes its corners; grow just enough to cover them.
                double rad = Math.toRadians(Math.abs(angle));
                float aspect = Math.max(w, h) / (float) Math.max(1, Math.min(w, h));
                zoom += (float) (Math.cos(rad) + Math.sin(rad) * aspect) - 1f;
            }
        }

        drawBackdrop(canvas, w, h, s, covers);
        matrix.setScale(sx, sy);
        matrix.postTranslate((w - bw * sx) / 2f + panX + dx, (h - bh * sy) / 2f + panY + dy);
        // Zoom around the ring when there is one, so artwork under it stays lined up.
        boolean ring = WallpaperSettings.isRing(s.style);
        float pivotX = ring ? w * s.circleX : w / 2f;
        float pivotY = ring ? h * s.circleY : h / 2f;
        matrix.postScale(zoom, zoom, pivotX, pivotY);
        if (angle != 0f) {
            matrix.postRotate(angle, pivotX, pivotY);
        }
        // Where the picture point that sits under the ring before any motion ended up.
        float[] point = {(pivotX - (w - bw * sx) / 2f - panX) / sx, (pivotY - (h - bh * sy) / 2f - panY) / sy};
        matrix.mapPoints(point);
        ringFollows = true;
        ringShiftX = point[0] - pivotX;
        ringShiftY = point[1] - pivotY;
        ringZoom = zoom;
        ringAngle = angle;
        if (mediaFrame != null) {
            updateMediaMatrix();
            canvas.drawBitmap(mediaFrame, mediaMatrix, imagePaint);
        } else {
            // When the subject moves apart from the background, show the background without it.
            boolean lifted = subjectShown(s) && (s.subjectDepth > 0.01f || rigActive);
            Bitmap background = lifted ? subject.plate : image;
            if (depthActive) {
                depthWarp.draw(canvas, background, matrix, imagePaint);
            } else {
                canvas.drawBitmap(background, matrix, imagePaint);
            }
        }
    }

    /**
     * How a {@code bw} x {@code bh} picture is placed on a {@code w} x {@code h}
     * screen before any motion: {scaleX, scaleY, panX, panY}, the picture being
     * centered and then moved by the pan.
     */
    static float[] fit(int bw, int bh, int w, int h, WallpaperSettings s, boolean framed) {
        float sx;
        float sy;
        boolean unfolded = framed && s.usesUnfoldedFraming(w, h);
        int fitMode = unfolded ? s.unfoldedFitMode : s.fitMode;
        switch (framed ? fitMode : WallpaperSettings.FIT_FILL) {
            case WallpaperSettings.FIT_FIT:
                sx = sy = Math.min(w / (float) bw, h / (float) bh);
                break;
            case WallpaperSettings.FIT_STRETCH:
                sx = w / (float) bw;
                sy = h / (float) bh;
                break;
            case WallpaperSettings.FIT_WIDTH:
                sx = sy = w / (float) bw;
                break;
            case WallpaperSettings.FIT_HEIGHT:
                sx = sy = h / (float) bh;
                break;
            default:
                sx = sy = Math.max(w / (float) bw, h / (float) bh);
                break;
        }
        float userZoom = !framed ? 1f : unfolded ? s.unfoldedZoom : s.imageZoom;
        sx *= userZoom;
        sy *= userZoom;
        float panX = !framed ? 0f : (unfolded ? s.unfoldedPanX : s.imagePanX) * w;
        float panY = !framed ? 0f : (unfolded ? s.unfoldedPanY : s.imagePanY) * h;
        return new float[] {sx, sy, panX, panY};
    }

    /** Fills what the picture may not cover: black, or a dimmed, very blurred copy of it. */
    private void drawBackdrop(Canvas canvas, int w, int h, WallpaperSettings s, boolean covers) {
        canvas.drawColor(Color.BLACK);
        if (covers || backdrop == null || s.edgeStyle != WallpaperSettings.EDGES_BLUR) {
            return;
        }
        float scale = Math.max(w / (float) backdrop.getWidth(), h / (float) backdrop.getHeight());
        backdropMatrix.setScale(scale, scale);
        backdropMatrix.postTranslate((w - backdrop.getWidth() * scale) / 2f, (h - backdrop.getHeight() * scale) / 2f);
        backdropPaint.setColorFilter(imagePaint.getColorFilter());
        backdropPaint.setAlpha(140);
        canvas.drawBitmap(backdrop, backdropMatrix, backdropPaint);
    }

    /** Maps the current media frame onto the still image's place on screen, turning it upright. */
    private void updateMediaMatrix() {
        int fw = mediaFrame.getWidth();
        int fh = mediaFrame.getHeight();
        mediaMatrix.reset();
        switch (media.rotation()) {
            case 90:
                mediaMatrix.postRotate(90);
                mediaMatrix.postTranslate(fh, 0);
                break;
            case 180:
                mediaMatrix.postRotate(180);
                mediaMatrix.postTranslate(fw, fh);
                break;
            case 270:
                mediaMatrix.postRotate(270);
                mediaMatrix.postTranslate(0, fw);
                break;
            default:
                break;
        }
        int uw = media.rotation() % 180 == 0 ? fw : fh;
        int uh = media.rotation() % 180 == 0 ? fh : fw;
        mediaMatrix.postScale(image.getWidth() / (float) uw, image.getHeight() / (float) uh);
        mediaMatrix.postConcat(matrix);
    }

    /**
     * Glow for moving backgrounds: the frame's bright parts (picked out on the
     * GPU by a threshold color filter) added back on top, brighter with the music.
     */
    private void drawMediaGlow(Canvas canvas, int w, int h, AudioAnalyzer audio, WallpaperSettings s, float dt) {
        mediaBreathePhase += dt * s.breatheSpeed;
        float idle = s.breathe * (0.3f + 0.22f * (float) Math.sin(mediaBreathePhase * 1.1f));
        float amount = idle + s.bassGlow * audio.bass() * 1.1f + s.highGlow * audio.high() * 0.9f
                + s.beatFlare * audio.beat();
        amount = Math.min(amount, 4f);
        if (amount <= 0.01f) {
            return;
        }
        mediaGlowPaint.setXfermode(ADD);
        mediaGlowPaint.setColorFilter(mediaGlowFilter(s.glowCoverage, (s.hueShift + cyclePhase) % 360f));
        for (float left = amount * 0.8f; left > 0.01f; left -= 1f) {
            mediaGlowPaint.setAlpha((int) (Math.min(1f, left) * 255));
            canvas.drawBitmap(mediaFrame, mediaMatrix, mediaGlowPaint);
        }
        // A soft halo: the same highlights drawn slightly enlarged and faint.
        for (float spread : new float[] {1.025f, 1.055f}) {
            float alpha = Math.min(1f, amount * s.bloom * 0.3f);
            if (alpha <= 0.01f) {
                break;
            }
            bloomMatrix.set(mediaMatrix);
            bloomMatrix.postScale(spread, spread, w / 2f, h / 2f);
            mediaGlowPaint.setAlpha((int) (alpha * 255));
            canvas.drawBitmap(mediaFrame, bloomMatrix, mediaGlowPaint);
        }
    }

    /** Keeps only colors brighter than the coverage threshold, stretched back to full range. */
    private ColorMatrixColorFilter mediaGlowFilter(float coverage, float hue) {
        if (coverage == glowFilterCoverage && Math.abs(hue - glowFilterHue) < 0.5f && mediaGlowFilter != null) {
            return mediaGlowFilter;
        }
        float t = 0.7f - 0.55f * coverage;
        float k = 1f / (1f - t);
        float offset = -t * k * 255f;
        ColorMatrix m = new ColorMatrix(new float[] {
                k, 0, 0, 0, offset,
                0, k, 0, 0, offset,
                0, 0, k, 0, offset,
                0, 0, 0, 1, 0,
        });
        if (hue >= 0.5f && hue <= 359.5f) {
            ColorMatrix rotate = new ColorMatrix();
            rotate.set(hueMatrix(hue));
            m.postConcat(rotate);
        }
        mediaGlowFilter = new ColorMatrixColorFilter(m);
        glowFilterCoverage = coverage;
        glowFilterHue = hue;
        return mediaGlowFilter;
    }

    private void drawBars(Canvas canvas, int w, int h, float[] bands, WallpaperSettings s) {
        int n = bands.length;
        if (n == 0) {
            return;
        }
        float margin = w * 0.05f;
        float slot = (w - 2 * margin) / n;
        float barWidth = Math.max(1f, slot * 0.62f);
        float radius = barWidth / 2f;
        float base = h * 0.9f;
        float maxHeight = h * 0.24f * s.vizHeight;
        float minHeight = 3f * density;
        fillPaint.setShader(null);
        for (int i = 0; i < n; i++) {
            float x = margin + slot * i + (slot - barWidth) / 2f;
            float barHeight = minHeight + bands[i] * maxHeight;
            int color = colorAt(s, i / (float) (n - 1));

            fillPaint.setColor(color);
            fillPaint.setAlpha((int) (255 * s.vizOpacity));
            rect.set(x, base - barHeight, x + barWidth, base);
            canvas.drawRoundRect(rect, radius, radius, fillPaint);

            // Soft reflection under the bar.
            fillPaint.setAlpha((int) (65 * s.vizOpacity));
            rect.set(x, base + 2f * density, x + barWidth, base + 2f * density + barHeight * 0.3f);
            canvas.drawRoundRect(rect, radius, radius, fillPaint);
        }
    }

    private void drawCircle(Canvas canvas, int w, int h, float[] bands, WallpaperSettings s, float bass) {
        int n = bands.length;
        if (n == 0) {
            return;
        }
        float cx = w * s.circleX;
        float cy = h * s.circleY;
        // Over a picture the ring keeps to the artwork (it already grows with the picture's
        // pulse); with no picture it swells with the bass on its own.
        float swell = ringFollows ? 0f : 0.1f * bass * s.vizHeight;
        float radius = Math.min(w, h) * s.circleSize * (1f + swell);
        int spokes = n * 2;
        double step = 2 * Math.PI / spokes;
        float spokeWidth = Math.max(2f, (float) (radius * step * 0.55));
        strokePaint.setShader(null);
        for (int i = 0; i < spokes; i++) {
            // Mirror the spectrum so the ring is symmetric left/right.
            int band = i < n ? i : spokes - 1 - i;
            float value = bands[band];
            double angle = i * step - Math.PI / 2;
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            float length = 4f * density + value * radius * 0.75f * s.vizHeight;
            float x0 = cx + cos * radius;
            float y0 = cy + sin * radius;
            float x1 = cx + cos * (radius + length);
            float y1 = cy + sin * (radius + length);
            strokePaint.setColor(colorAt(s, band / (float) (n - 1)));
            // Wide faint stroke underneath for a neon glow.
            strokePaint.setStrokeWidth(spokeWidth * 2.6f);
            strokePaint.setAlpha((int) (60 * s.vizOpacity));
            canvas.drawLine(x0, y0, x1, y1, strokePaint);
            strokePaint.setStrokeWidth(spokeWidth);
            strokePaint.setAlpha((int) (255 * s.vizOpacity));
            canvas.drawLine(x0, y0, x1, y1, strokePaint);
        }
        strokePaint.setStrokeWidth(2f * density);
        strokePaint.setColor(colorAt(s, 0f));
        strokePaint.setAlpha((int) (150 * s.vizOpacity));
        canvas.drawCircle(cx, cy, radius - 4f * density, strokePaint);
    }

    private void drawWave(Canvas canvas, int w, int h, float[] bands, WallpaperSettings s) {
        int n = bands.length;
        if (n < 2) {
            return;
        }
        float base = h * 0.86f;
        float maxHeight = h * 0.2f * s.vizHeight;
        float step = w / (float) (n - 1);

        path.reset();
        path.moveTo(0, base);
        float prevX = 0f;
        float prevY = base - bands[0] * maxHeight;
        path.lineTo(prevX, prevY);
        for (int i = 1; i < n; i++) {
            float x = i * step;
            float y = base - bands[i] * maxHeight;
            path.quadTo(prevX, prevY, (prevX + x) / 2f, (prevY + y) / 2f);
            prevX = x;
            prevY = y;
        }
        path.lineTo(prevX, prevY);
        path.lineTo(w, base);
        path.close();

        int left = colorAt(s, 0f);
        int right = colorAt(s, 1f);
        fillPaint.setShader(new LinearGradient(0, 0, w, 0, left, right, Shader.TileMode.CLAMP));
        fillPaint.setAlpha((int) (130 * s.vizOpacity));
        canvas.drawPath(path, fillPaint);
        strokePaint.setShader(fillPaint.getShader());
        strokePaint.setStrokeWidth(3f * density);
        strokePaint.setAlpha((int) (255 * s.vizOpacity));
        canvas.drawPath(path, strokePaint);

        // Mirrored reflection below the baseline.
        canvas.save();
        canvas.scale(1f, -0.45f, 0, base);
        fillPaint.setAlpha((int) (55 * s.vizOpacity));
        canvas.drawPath(path, fillPaint);
        canvas.restore();

        fillPaint.setShader(null);
        strokePaint.setShader(null);
    }

    private void updateParallax(int w, int h, WallpaperSettings s, float dt) {
        float follow = Math.min(1f, dt * 8f);
        smoothTiltX += (tiltX - smoothTiltX) * follow;
        smoothTiltY += (tiltY - smoothTiltY) * follow;
        smoothSwipe += (swipe - smoothSwipe) * Math.min(1f, dt * 12f);
        // The picture moves against the tilt, like looking through a window.
        float swipeAmount = paged ? s.swipeParallax : 0f;
        parallaxX = -(smoothTiltX * s.tiltParallax * 0.025f + smoothSwipe * swipeAmount * 0.04f) * w;
        parallaxY = -smoothTiltY * s.tiltParallax * 0.025f * h;
    }

    /** A brightness-preserving hue rotation, cached while the angle holds still. */
    private ColorMatrixColorFilter hueFilter(float degrees) {
        if (degrees < 0.5f || degrees > 359.5f) {
            appliedHue = Float.NaN;
            hueFilter = null;
            return null;
        }
        if (Math.abs(degrees - appliedHue) < 0.5f) {
            return hueFilter;
        }
        hueFilter = new ColorMatrixColorFilter(new ColorMatrix(hueMatrix(degrees)));
        appliedHue = degrees;
        return hueFilter;
    }

    private static float[] hueMatrix(float degrees) {
        double rad = Math.toRadians(degrees);
        float c = (float) Math.cos(rad);
        float n = (float) Math.sin(rad);
        return new float[] {
                0.213f + c * 0.787f - n * 0.213f, 0.715f - c * 0.715f - n * 0.715f, 0.072f - c * 0.072f + n * 0.928f, 0, 0,
                0.213f - c * 0.213f + n * 0.143f, 0.715f + c * 0.285f + n * 0.140f, 0.072f - c * 0.072f - n * 0.283f, 0, 0,
                0.213f - c * 0.213f - n * 0.787f, 0.715f - c * 0.715f + n * 0.715f, 0.072f + c * 0.928f + n * 0.072f, 0, 0,
                0, 0, 0, 1, 0,
        };
    }

    /** Color for a position 0..1 across the spectrum. */
    private int colorAt(WallpaperSettings s, float position) {
        switch (s.colorMode) {
            case WallpaperSettings.COLOR_RAINBOW:
                hsv[0] = (position * 300f + time * 40f) % 360f;
                hsv[1] = 0.8f;
                hsv[2] = 1f;
                return Color.HSVToColor(hsv);
            case WallpaperSettings.COLOR_CUSTOM:
                hsv[0] = (s.hue + position * 40f) % 360f;
                hsv[1] = 0.8f;
                hsv[2] = 1f;
                return Color.HSVToColor(hsv);
            default:
                // Blend between the image's (or the song cover's) two main hues the shorter way round.
                float[] hues = s.colorMode == WallpaperSettings.COLOR_COVER && coverShown != null
                        ? coverShown : accentHues;
                float from = hues[0];
                float delta = hues[1] - from;
                if (delta > 180f) {
                    delta -= 360f;
                }
                hsv[0] = ((from + delta * position + s.hueShift + cyclePhase) % 360f + 360f) % 360f;
                hsv[1] = 0.75f;
                hsv[2] = 1f;
                return Color.HSVToColor(hsv);
        }
    }

    private static int blend(int a, int b, float t) {
        return Color.rgb(
                (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }
}
