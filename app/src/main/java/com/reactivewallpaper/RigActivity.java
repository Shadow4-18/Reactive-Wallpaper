package com.reactivewallpaper;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Places the characters' skeletons on the picture: a first guess from each
 * subject's face and shape, then drag any dot to where that joint really is.
 * Tap a dot to pick it: add a bone hanging from it (more hair, a tail, a
 * tentacle) or remove it with everything below it. Eyes can be sized and
 * turned, the mouth placed for singing along, and the hair's own layer
 * painted on. More characters can be added by tapping their faces.
 */
public class RigActivity extends Activity {
    static final String EXTRA_RIG = "rig";

    private final Handler main = new Handler(Looper.getMainLooper());
    private RigView view;
    private TextView status;
    private TextView hint;
    private Bitmap image;
    /** The picture small, for finding faces and hair. */
    private int[] pixels;
    private int pixW;
    private int pixH;
    private List<float[]> grids;
    private int maskW;
    private int maskH;
    private CharacterRig rig;
    private Switch armsSwitch;
    private Switch hairSwitch;
    private Switch blinkSwitch;
    private Switch talkSwitch;
    private Button paintButton;
    private Button eraseButton;
    private boolean updatingSwitches;

    // What's picked: a figure's joint, or an added bone.
    private int pickedFigure;
    private int pickedJoint = CharacterRig.HEAD;
    private int pickedBone = -1;

    private static final int MODE_DRAG = 0;
    private static final int MODE_PAINT = 1;
    private static final int MODE_ERASE = 2;
    private static final int MODE_ADD_FIGURE = 3;
    private static final int MODE_TAP_FACE = 4;
    private int mode = MODE_DRAG;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.background));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(4), 0, dp(4), 0);
        Button cancel = flatButton("Cancel");
        cancel.setOnClickListener(v -> finish());
        TextView title = new TextView(this);
        title.setText("Character skeleton");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTextColor(getColor(R.color.text_primary));
        title.setGravity(Gravity.CENTER);
        Button save = flatButton("Save");
        save.setOnClickListener(v -> {
            if (rig == null) {
                finish();
                return;
            }
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_RIG, rig.encode()));
            finish();
        });
        top.addView(cancel);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(save);
        root.addView(top);

        FrameLayout area = new FrameLayout(this);
        view = new RigView();
        area.addView(view);
        status = new TextView(this);
        status.setText("Loading…");
        status.setTextColor(Color.WHITE);
        status.setShadowLayer(dp(3), 0, 0, Color.BLACK);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setPadding(dp(16), dp(8), dp(16), dp(8));
        area.addView(status, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        root.addView(area, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setPadding(dp(12), dp(6), dp(12), dp(6));
        tools.setBackgroundColor(getColor(R.color.surface));
        LinearLayout switches = new LinearLayout(this);
        armsSwitch = toggle("Arms", on -> {
            picked().arms = on;
            if (on) {
                rig.restore(pickedFigure, true, false);
            }
        });
        hairSwitch = toggle("Hair", on -> {
            picked().hair = on;
            if (on) {
                rig.restore(pickedFigure, false, true);
            }
        });
        blinkSwitch = toggle("Blink", on -> picked().blink = on);
        talkSwitch = toggle("Sing", on -> {
            CharacterRig f = picked();
            f.talk = on;
            if (on && f.mouthX < 0f) {
                f.guessMouth(image.getWidth(), image.getHeight());
            }
        });
        for (Switch s : new Switch[] {armsSwitch, hairSwitch, blinkSwitch, talkSwitch}) {
            switches.addView(s, new LinearLayout.LayoutParams(0, dp(44), 1f));
        }
        tools.addView(switches);

        LinearLayout actions = new LinearLayout(this);
        Button auto = flatButton("Place it all again");
        auto.setOnClickListener(v -> autoPlace());
        Button tapFace = flatButton("Tap the face");
        tapFace.setOnClickListener(v -> {
            setMode(MODE_TAP_FACE);
            status.setText("Tap between the character's eyes" + (rig != null && rig.figures() > 1
                    ? " (this places the picked character again)." : "."));
        });
        Button eyes = flatButton("Find the eyes");
        eyes.setOnClickListener(v -> findEyes());
        Button add = flatButton("Add a bone");
        add.setOnClickListener(v -> addBone());
        Button remove = flatButton("Remove");
        remove.setOnClickListener(v -> removePicked());
        Button addFigure = flatButton("Add a character");
        addFigure.setOnClickListener(v -> {
            setMode(MODE_ADD_FIGURE);
            status.setText("Tap the new character's face.");
        });
        paintButton = flatButton("Paint hair");
        paintButton.setOnClickListener(v -> setMode(mode == MODE_PAINT ? MODE_DRAG : MODE_PAINT));
        eraseButton = flatButton("Erase hair");
        eraseButton.setOnClickListener(v -> setMode(mode == MODE_ERASE ? MODE_DRAG : MODE_ERASE));
        Button findHair = flatButton("Find the hair");
        findHair.setOnClickListener(v -> {
            if (rig == null) {
                return;
            }
            RigPlacer.markHair(pixels, pixW, pixH, rig, grids, maskW, maskH);
            status.setText(rig.hairMask != null ? "Marked the hair (pink). Paint or erase to fix it."
                    : "Couldn't tell the hair apart. Paint it on with Paint hair.");
            view.invalidate();
        });
        for (Button b : new Button[] {auto, tapFace, eyes, add, remove, addFigure, paintButton, eraseButton, findHair}) {
            actions.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.addView(actions);
        tools.addView(scroller);
        hint = new TextView(this);
        hint.setTextColor(getColor(R.color.text_secondary));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tools.addView(hint);
        root.addView(tools);
        setContentView(root);
        showHint();

        String given = getIntent().getStringExtra(EXTRA_RIG);
        CharacterRig decoded = CharacterRig.decode(given);
        new Thread(() -> {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            Bitmap picture = ImageStore.load(ImageStore.draftFile(this), dm.widthPixels, dm.heightPixels);
            Bitmap subject = ImageStore.loadMask(ImageStore.draftSubjectFile(this));
            List<float[]> found = null;
            int mw = 96;
            int mh = 0;
            int[] px = null;
            int sw = 0;
            int sh = 0;
            if (picture != null && subject != null) {
                mh = Math.max(8, Math.round(mw * picture.getHeight() / (float) picture.getWidth()));
                found = SubjectLayer.readMasks(subject, mw, mh);
                sw = Math.min(400, picture.getWidth());
                sh = Math.max(1, Math.round(sw * picture.getHeight() / (float) picture.getWidth()));
                Bitmap small = Bitmap.createScaledBitmap(picture, sw, sh, true);
                px = new int[sw * sh];
                small.getPixels(px, 0, sw, 0, 0, sw, sh);
                if (small != picture) {
                    small.recycle();
                }
            }
            if (subject != null) {
                subject.recycle();
            }
            List<float[]> finalGrids = found;
            int finalH = mh;
            int[] finalPx = px;
            int finalW = sw;
            int finalSh = sh;
            main.post(() -> {
                if (isDestroyed()) {
                    return;
                }
                if (picture == null || finalGrids == null || finalGrids.isEmpty()) {
                    Toast.makeText(this, "Mark the subject first (Subject in front).", Toast.LENGTH_LONG).show();
                    finish();
                    return;
                }
                image = picture;
                grids = finalGrids;
                maskW = mw;
                maskH = finalH;
                pixels = finalPx;
                pixW = finalW;
                pixH = finalSh;
                if (decoded != null) {
                    rig = decoded;
                    if (given.startsWith("r1;")) {
                        // Saved before eyes existed: put them where a face's usually are.
                        rig.guessEyes(image.getWidth(), image.getHeight());
                        rig.blink = true;
                    }
                    showFigure();
                    status.setText("");
                    view.invalidate();
                } else {
                    autoPlace();
                }
            });
        }).start();
    }

    private interface OnToggle {
        void set(boolean on);
    }

    private Switch toggle(String text, OnToggle onToggle) {
        Switch s = new Switch(this);
        s.setText(text);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        s.setTextColor(getColor(R.color.text_primary));
        s.setChecked(true);
        s.setOnCheckedChangeListener((b, on) -> {
            if (rig != null && !updatingSwitches) {
                onToggle.set(on);
                view.invalidate();
            }
        });
        return s;
    }

    private CharacterRig picked() {
        return rig.figure(Math.min(pickedFigure, rig.figures() - 1));
    }

    /** The switches show the picked character's settings. */
    private void showFigure() {
        if (rig == null) {
            return;
        }
        pickedFigure = Math.min(pickedFigure, rig.figures() - 1);
        CharacterRig f = picked();
        updatingSwitches = true;
        armsSwitch.setChecked(f.arms);
        hairSwitch.setChecked(f.hair);
        blinkSwitch.setChecked(f.blink);
        talkSwitch.setChecked(f.talk);
        updatingSwitches = false;
    }

    private void setMode(int next) {
        mode = next;
        paintButton.setTextColor(getColor(mode == MODE_PAINT ? R.color.text_primary : R.color.accent));
        eraseButton.setTextColor(getColor(mode == MODE_ERASE ? R.color.text_primary : R.color.accent));
        if ((mode == MODE_PAINT || mode == MODE_ERASE) && rig != null && rig.hairMask == null) {
            rig.newHairMask(image.getWidth(), image.getHeight());
        }
        showHint();
        view.invalidate();
    }

    private void showHint() {
        if (mode == MODE_PAINT || mode == MODE_ERASE) {
            hint.setText("Drag over the hair to " + (mode == MODE_PAINT ? "paint it" : "erase it") + " (pink is the "
                    + "hair's own layer: only hair bones move it). Tap the button again to go back to the dots.");
        } else {
            hint.setText("Drag each dot onto that part of the character; tap one to pick it, then add a bone "
                    + "hanging from it or remove it. Green: eyes (squares size them, the round handle turns "
                    + "them). Orange: the mouth, for singing (its round handle turns it). Pinch to zoom, two fingers move around.");
        }
    }

    /** From each subject's face and shape. */
    private void autoPlace() {
        if (image == null) {
            return;
        }
        status.setText("Looking for the face…");
        int[] px = pixels;
        new Thread(() -> {
            RigPlacer.Result result = RigPlacer.place(px, pixW, pixH, grids, maskW, maskH);
            main.post(() -> {
                if (!isDestroyed()) {
                    showPlaced(result);
                }
            });
        }).start();
    }

    private void showPlaced(RigPlacer.Result placed) {
        if (placed == null) {
            Toast.makeText(this, "The subject mask is empty. Mark the subject first.", Toast.LENGTH_LONG).show();
            return;
        }
        rig = placed.rig;
        pickedFigure = 0;
        pickedJoint = CharacterRig.HEAD;
        pickedBone = -1;
        showFigure();
        view.invalidate();
        String who = placed.figures > 1 ? placed.figures + " characters" : "the character";
        if (placed.faces == placed.figures) {
            status.setText("Placed " + who + " from " + (placed.faces > 1 ? "their faces" : "the face")
                    + ". Drag any dot that's off; if the head missed the face, use Tap the face.");
        } else if (placed.faces > 0) {
            status.setText("Placed " + who + "; found " + placed.faces + " of the faces. Drag any dot that's off.");
        } else {
            status.setText("Couldn't find a face on its own. Tap the face button, then tap between the "
                    + "character's eyes, and it'll be placed from there.");
        }
        if (placed.faces > 0 && placed.faces < placed.figures) {
            status.append(" For the others, tap Tap the face.");
        }
    }

    private void findEyes() {
        if (rig == null) {
            return;
        }
        CharacterRig f = picked();
        boolean found = EyeFinder.find(pixels, pixW, pixH, f);
        f.blink = true;
        showFigure();
        view.invalidate();
        status.setText(found ? "Found the eyes. Adjust the green outlines if needed."
                : "Couldn't find the eyes clearly. Drag the green dots onto them.");
    }

    private void addBone() {
        if (rig == null) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Add a bone")
                .setItems(new String[] {"Hair (moves on the hair layer)", "Swinging part (tail, tentacle, ribbon)"},
                        (d, which) -> {
                            int kind = which == 0 ? CharacterRig.KIND_HAIR : CharacterRig.KIND_SWING;
                            float[] from = pickedPoint();
                            // A short way out and down from the bone it hangs from.
                            float bx = from[0] + (from[0] < 0.5f ? -0.03f : 0.03f);
                            float by = from[1] + 0.06f;
                            if (pickedBone >= 0) {
                                pickedBone = rig.addBone(-1, pickedBone, bx, by, kind);
                            } else {
                                pickedBone = rig.addBone(pickedFigure, pickedJoint, bx, by, kind);
                            }
                            status.setText("Added. Drag the new dot to the end of the "
                                    + (kind == CharacterRig.KIND_HAIR ? "strand" : "part")
                                    + ", and add more from it to make it longer.");
                            view.invalidate();
                        })
                .show();
    }

    private float[] pickedPoint() {
        if (pickedBone >= 0) {
            CharacterRig.Bone b = rig.bones.get(pickedBone);
            return new float[] {b.x, b.y};
        }
        CharacterRig f = picked();
        return new float[] {f.x[pickedJoint], f.y[pickedJoint]};
    }

    private void removePicked() {
        if (rig == null) {
            return;
        }
        if (pickedBone >= 0) {
            rig.removeBone(pickedBone);
            pickedBone = -1;
            pickedJoint = CharacterRig.HEAD;
            status.setText("Removed the bone.");
        } else if (pickedJoint == CharacterRig.HIPS) {
            if (pickedFigure > 0) {
                rig.removeFigure(pickedFigure);
                pickedFigure = 0;
                status.setText("Removed that character's skeleton.");
            } else {
                status.setText("The hips hold the whole skeleton. Pick another joint to remove.");
            }
        } else {
            rig.remove(pickedFigure, pickedJoint);
            status.setText("Removed " + CharacterRig.NAMES[pickedJoint].toLowerCase(java.util.Locale.US)
                    + " and what hangs from it. Switch Arms or Hair off and on to bring them back.");
            pickedJoint = CharacterRig.HEAD;
        }
        showFigure();
        view.invalidate();
    }

    /** A character from the face at the tapped point: a new one, or the picked one placed again. */
    private void placeFromTap(float u, float v, boolean asNew) {
        CharacterRig fig = RigPlacer.fromTap(pixels, pixW, pixH, subjectAt(u, v), u * pixW, v * pixH);
        if (fig == null) {
            status.setText("Couldn't place a skeleton there. Tap on the character's face.");
            return;
        }
        if (asNew) {
            rig.more.add(fig);
            pickedFigure = rig.figures() - 1;
        } else {
            rig.figure(pickedFigure).copyFigureFrom(fig);
        }
        pickedJoint = CharacterRig.HEAD;
        pickedBone = -1;
        // The hair over the new face too.
        RigPlacer.markHair(pixels, pixW, pixH, rig, grids, maskW, maskH);
        status.setText("Placed from the face. Drag any dot that's off, and the green ones onto the eyes if "
                + "they missed.");
        setMode(MODE_DRAG);
        showFigure();
    }

    /** The subject mask (at the small picture's size) under a point, or all subjects together. */
    private float[] subjectAt(float u, float v) {
        float[] all = new float[pixW * pixH];
        float[] under = null;
        for (float[] g : grids) {
            float[] m = new float[pixW * pixH];
            for (int y = 0; y < pixH; y++) {
                int gy = Math.min(maskH - 1, y * maskH / pixH);
                for (int x = 0; x < pixW; x++) {
                    m[y * pixW + x] = g[gy * maskW + Math.min(maskW - 1, x * maskW / pixW)];
                    all[y * pixW + x] = Math.max(all[y * pixW + x], m[y * pixW + x]);
                }
            }
            int gx = Math.min(maskW - 1, Math.round(u * maskW));
            int gy = Math.min(maskH - 1, Math.round(v * maskH));
            if (g[gy * maskW + gx] > 0.5f) {
                under = m;
            }
        }
        return under != null ? under : all;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (image != null) {
            image.recycle();
        }
    }

    private Button flatButton(String text) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(text);
        b.setTextColor(getColor(R.color.accent));
        b.setAllCaps(false);
        return b;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Something on the picture that can be dragged. */
    private static final class Handle {
        static final int JOINT = 0;
        static final int BONE = 1;
        static final int EYE = 2;
        static final int EYE_WIDTH = 3;
        static final int EYE_HEIGHT = 4;
        static final int EYE_TURN = 5;
        static final int MOUTH = 6;
        static final int MOUTH_WIDTH = 7;
        static final int MOUTH_TURN = 8;
        int type;
        int figure;
        int index;
        float x;
        float y;

        Handle(int type, int figure, int index, float x, float y) {
            this.type = type;
            this.figure = figure;
            this.index = index;
            this.x = x;
            this.y = y;
        }
    }

    /** The picture with the skeletons over it; drag the nearest dot. */
    private final class RigView extends View {
        private final Paint bone = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint eye = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hairPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Matrix fit = new Matrix();
        private final RectF bounds = new RectF();
        private Handle dragging;
        private Bitmap hairOverlay;
        private boolean hairDirty = true;
        // Pinch to zoom, two fingers to move around, double-tap to see it all again.
        private float zoom = 1f;
        private float panX;
        private float panY;
        private float lastFocusX;
        private float lastFocusY;
        private boolean multiTouch;
        private long lastTapTime;
        private float downX;
        private float downY;
        private final android.view.ScaleGestureDetector scaler = new android.view.ScaleGestureDetector(
                RigActivity.this, new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(android.view.ScaleGestureDetector d) {
                        float before = zoom;
                        zoom = Math.max(1f, Math.min(8f, zoom * d.getScaleFactor()));
                        // Keep the point under the fingers where it is.
                        float k = zoom / before;
                        float cx = getWidth() / 2f + panX;
                        float cy = getHeight() / 2f + panY;
                        panX += (d.getFocusX() - cx) * (1 - k);
                        panY += (d.getFocusY() - cy) * (1 - k);
                        clampPan();
                        invalidate();
                        return true;
                    }
                });

        private void clampPan() {
            if (image == null) {
                return;
            }
            float scale = Math.min(getWidth() / (float) image.getWidth(), getHeight() / (float) image.getHeight());
            float w = image.getWidth() * scale * zoom;
            float h = image.getHeight() * scale * zoom;
            float maxX = Math.max(0f, (w - getWidth()) / 2f);
            float maxY = Math.max(0f, (h - getHeight()) / 2f);
            panX = Math.max(-maxX, Math.min(maxX, panX));
            panY = Math.max(-maxY, Math.min(maxY, panY));
        }

        RigView() {
            super(RigActivity.this);
            bone.setStyle(Paint.Style.STROKE);
            bone.setStrokeWidth(dp(3));
            bone.setStrokeCap(Paint.Cap.ROUND);
            label.setColor(Color.WHITE);
            label.setTextSize(dp(13));
            label.setShadowLayer(dp(3), 0, 0, Color.BLACK);
        }

        private float sx(float u) {
            return bounds.left + u * bounds.width();
        }

        private float sy(float v) {
            return bounds.top + v * bounds.height();
        }

        /** Everything that can be dragged, in drawing order (later ones win a tie). */
        private java.util.List<Handle> handles() {
            java.util.List<Handle> list = new java.util.ArrayList<>();
            float bw = bounds.width();
            for (int f = 0; f < rig.figures(); f++) {
                CharacterRig fig = rig.figure(f);
                for (int j = 0; j < CharacterRig.COUNT; j++) {
                    if (fig.used(j)) {
                        list.add(new Handle(Handle.JOINT, f, j, sx(fig.x[j]), sy(fig.y[j])));
                    }
                }
                if (fig.mouthX >= 0f && fig.talk) {
                    float mx = sx(fig.mouthX);
                    float my = sy(fig.mouthY);
                    float c = (float) Math.cos(fig.mouthAngle);
                    float s = (float) Math.sin(fig.mouthAngle);
                    float half = fig.mouthW * bw / 2f;
                    float reach = dp(26);
                    list.add(new Handle(Handle.MOUTH, f, 0, mx, my));
                    list.add(new Handle(Handle.MOUTH_WIDTH, f, 0, mx + c * half, my + s * half));
                    list.add(new Handle(Handle.MOUTH_TURN, f, 0, mx + s * reach, my - c * reach));
                }
                if (fig.blink) {
                    for (int side = 0; side < 2; side++) {
                        float cx = sx(fig.eyeX[side]);
                        float cy = sy(fig.eyeY[side]);
                        float c = (float) Math.cos(fig.eyeAngle[side]);
                        float s = (float) Math.sin(fig.eyeAngle[side]);
                        float hw = fig.eyeW[side] * bw / 2f;
                        float hh = fig.eyeH[side] * bw / 2f;
                        float out = side == 0 ? -1f : 1f;
                        list.add(new Handle(Handle.EYE, f, side, cx, cy));
                        list.add(new Handle(Handle.EYE_WIDTH, f, side, cx + out * c * hw, cy + out * s * hw));
                        list.add(new Handle(Handle.EYE_HEIGHT, f, side, cx - s * hh, cy + c * hh));
                        float reach = hh + dp(22);
                        list.add(new Handle(Handle.EYE_TURN, f, side, cx + s * reach, cy - c * reach));
                    }
                }
            }
            for (int b = 0; b < rig.bones.size(); b++) {
                CharacterRig.Bone bone = rig.bones.get(b);
                list.add(new Handle(Handle.BONE, -1, b, sx(bone.x), sy(bone.y)));
            }
            return list;
        }

        private float[] parentOf(CharacterRig.Bone b) {
            if (b.parentFigure >= 0) {
                CharacterRig f = rig.figure(b.parentFigure);
                return new float[] {sx(f.x[b.parentIndex]), sy(f.y[b.parentIndex])};
            }
            CharacterRig.Bone p = rig.bones.get(b.parentIndex);
            return new float[] {sx(p.x), sy(p.y)};
        }

        private boolean isPicked(Handle h) {
            return (h.type == Handle.JOINT && pickedBone < 0 && h.figure == pickedFigure && h.index == pickedJoint)
                    || (h.type == Handle.BONE && h.index == pickedBone);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (image == null) {
                return;
            }
            float scale = Math.min(getWidth() / (float) image.getWidth(), getHeight() / (float) image.getHeight());
            float w = image.getWidth() * scale * zoom;
            float h = image.getHeight() * scale * zoom;
            float cx = getWidth() / 2f + panX;
            float cy = getHeight() / 2f + panY;
            bounds.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
            fit.setRectToRect(new RectF(0, 0, image.getWidth(), image.getHeight()), bounds, Matrix.ScaleToFit.FILL);
            canvas.drawBitmap(image, fit, null);
            if (rig == null) {
                return;
            }
            drawHairMask(canvas);
            // Bones.
            for (int f = 0; f < rig.figures(); f++) {
                CharacterRig fig = rig.figure(f);
                for (int j = 1; j < CharacterRig.COUNT; j++) {
                    if (!fig.used(j)) {
                        continue;
                    }
                    int p = CharacterRig.PARENT[j];
                    bone.setColor(colorOf(j) & 0xCCFFFFFF);
                    canvas.drawLine(sx(fig.x[p]), sy(fig.y[p]), sx(fig.x[j]), sy(fig.y[j]), bone);
                }
            }
            for (CharacterRig.Bone b : rig.bones) {
                float[] p = parentOf(b);
                bone.setColor((b.kind == CharacterRig.KIND_HAIR ? 0xFFFF4FD8 : 0xFF9D7BFF) & 0xCCFFFFFF);
                canvas.drawLine(p[0], p[1], sx(b.x), sy(b.y), bone);
            }
            float bw = bounds.width();
            for (int f = 0; f < rig.figures(); f++) {
                CharacterRig fig = rig.figure(f);
                if (fig.blink) {
                    eye.setStyle(Paint.Style.STROKE);
                    eye.setStrokeWidth(dp(2));
                    eye.setColor(0xFF3DFF8F);
                    for (int side = 0; side < 2; side++) {
                        float ex = sx(fig.eyeX[side]);
                        float ey = sy(fig.eyeY[side]);
                        float rx = fig.eyeW[side] * bw / 2f;
                        float ry = fig.eyeH[side] * bw / 2f;
                        canvas.save();
                        canvas.rotate((float) Math.toDegrees(fig.eyeAngle[side]), ex, ey);
                        canvas.drawOval(ex - rx, ey - ry, ex + rx, ey + ry, eye);
                        canvas.drawLine(ex, ey - ry, ex, ey - ry - dp(22) + dp(6), eye);
                        canvas.restore();
                    }
                }
                if (fig.talk && fig.mouthX >= 0f) {
                    eye.setStyle(Paint.Style.STROKE);
                    eye.setStrokeWidth(dp(2));
                    eye.setColor(0xFFFF9A3D);
                    float mx = sx(fig.mouthX);
                    float my = sy(fig.mouthY);
                    float half = fig.mouthW * bw / 2f;
                    canvas.save();
                    canvas.rotate((float) Math.toDegrees(fig.mouthAngle), mx, my);
                    canvas.drawLine(mx - half, my, mx + half, my, eye);
                    canvas.drawLine(mx, my, mx, my - dp(26) + dp(6), eye);
                    canvas.restore();
                }
            }
            for (Handle hd : handles()) {
                boolean active = dragging != null && dragging.type == hd.type && dragging.figure == hd.figure
                        && dragging.index == hd.index;
                switch (hd.type) {
                    case Handle.JOINT:
                    case Handle.BONE: {
                        int color = hd.type == Handle.JOINT ? colorOf(hd.index)
                                : rig.bones.get(hd.index).kind == CharacterRig.KIND_HAIR ? 0xFFFF4FD8 : 0xFF9D7BFF;
                        boolean picked = isPicked(hd);
                        dot.setColor(picked ? Color.WHITE : Color.BLACK);
                        canvas.drawCircle(hd.x, hd.y, dp(active ? 12 : picked ? 11 : 9), dot);
                        dot.setColor(active ? Color.WHITE : color);
                        canvas.drawCircle(hd.x, hd.y, dp(active ? 10 : 7), dot);
                        break;
                    }
                    case Handle.EYE:
                    case Handle.MOUTH:
                        eye.setStyle(Paint.Style.FILL);
                        eye.setColor(hd.type == Handle.EYE ? 0xFF3DFF8F : 0xFFFF9A3D);
                        canvas.drawCircle(hd.x, hd.y, dp(active ? 7 : 5), eye);
                        break;
                    case Handle.EYE_TURN:
                    case Handle.MOUTH_TURN:
                        eye.setStyle(Paint.Style.STROKE);
                        eye.setStrokeWidth(dp(2));
                        eye.setColor(hd.type == Handle.EYE_TURN ? 0xFF3DFF8F : 0xFFFF9A3D);
                        canvas.drawCircle(hd.x, hd.y, dp(active ? 8 : 6), eye);
                        break;
                    default: {
                        float s = dp(active ? 7 : 5);
                        eye.setStyle(Paint.Style.FILL);
                        eye.setColor(Color.BLACK);
                        canvas.drawRect(hd.x - s - dp(1), hd.y - s - dp(1), hd.x + s + dp(1), hd.y + s + dp(1), eye);
                        eye.setColor(hd.type == Handle.MOUTH_WIDTH ? 0xFFFF9A3D : 0xFF3DFF8F);
                        canvas.drawRect(hd.x - s, hd.y - s, hd.x + s, hd.y + s, eye);
                        break;
                    }
                }
            }
            if (dragging != null) {
                canvas.drawText(nameOf(dragging), dragging.x + dp(14), dragging.y - dp(14), label);
            }
        }

        private int colorOf(int j) {
            return CharacterRig.isHair(j) ? 0xFFFF4FD8 : CharacterRig.isArm(j) ? 0xFFFFC94F : 0xFF00E5FF;
        }

        private String nameOf(Handle h) {
            String who = rig.figures() > 1 && h.figure >= 0 ? " (" + (h.figure + 1) + ")" : "";
            String side = h.index == 0 ? "Left eye" : "Right eye";
            switch (h.type) {
                case Handle.JOINT:
                    return CharacterRig.NAMES[h.index] + who;
                case Handle.BONE:
                    return rig.bones.get(h.index).kind == CharacterRig.KIND_HAIR ? "Added hair" : "Swinging part";
                case Handle.EYE:
                    return side + who;
                case Handle.EYE_WIDTH:
                    return side + " width";
                case Handle.EYE_HEIGHT:
                    return side + " height";
                case Handle.EYE_TURN:
                    return side + " turn";
                case Handle.MOUTH:
                    return "Mouth" + who;
                case Handle.MOUTH_TURN:
                    return "Mouth turn";
                default:
                    return "Mouth width";
            }
        }

        /** The hair layer, tinted pink over the picture (stronger while painting). */
        private void drawHairMask(Canvas canvas) {
            if (rig.hairMask == null) {
                return;
            }
            if (hairOverlay == null || hairDirty || hairOverlay.getWidth() != rig.hairW
                    || hairOverlay.getHeight() != rig.hairH) {
                int[] colors = new int[rig.hairW * rig.hairH];
                for (int i = 0; i < colors.length; i++) {
                    colors[i] = rig.hairMask[i] != 0 ? 0xFFFF4FD8 : 0;
                }
                if (hairOverlay != null) {
                    hairOverlay.recycle();
                }
                hairOverlay = Bitmap.createBitmap(colors, rig.hairW, rig.hairH, Bitmap.Config.ARGB_8888);
                hairDirty = false;
            }
            hairPaint.setAlpha(mode == MODE_PAINT || mode == MODE_ERASE ? 120 : 55);
            canvas.drawBitmap(hairOverlay, null, bounds, hairPaint);
        }

        private void paint(float px, float py) {
            float u = (px - bounds.left) / bounds.width();
            float v = (py - bounds.top) / bounds.height();
            float r = dp(16) / bounds.width() * rig.hairW;
            int cx = Math.round(u * rig.hairW);
            int cy = Math.round(v * rig.hairH);
            byte value = (byte) (mode == MODE_PAINT ? 1 : 0);
            for (int y = Math.max(0, Math.round(cy - r)); y <= Math.min(rig.hairH - 1, Math.round(cy + r)); y++) {
                for (int x = Math.max(0, Math.round(cx - r)); x <= Math.min(rig.hairW - 1, Math.round(cx + r)); x++) {
                    if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) {
                        rig.hairMask[y * rig.hairW + x] = value;
                    }
                }
            }
            hairDirty = true;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (rig == null) {
                return false;
            }
            scaler.onTouchEvent(e);
            if (e.getPointerCount() > 1) {
                // Two fingers: zoom (above) and move around; no dot is dragged.
                float fx = 0f;
                float fy = 0f;
                for (int i = 0; i < e.getPointerCount(); i++) {
                    fx += e.getX(i);
                    fy += e.getY(i);
                }
                fx /= e.getPointerCount();
                fy /= e.getPointerCount();
                if (!multiTouch || e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN
                        || e.getActionMasked() == MotionEvent.ACTION_POINTER_UP) {
                    multiTouch = true;
                } else {
                    panX += fx - lastFocusX;
                    panY += fy - lastFocusY;
                    clampPan();
                }
                lastFocusX = fx;
                lastFocusY = fy;
                dragging = null;
                invalidate();
                return true;
            }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    multiTouch = false;
                    dragging = null;
                    downX = e.getX();
                    downY = e.getY();
                    if (mode == MODE_PAINT || mode == MODE_ERASE) {
                        paint(e.getX(), e.getY());
                        invalidate();
                        return true;
                    }
                    if (mode == MODE_ADD_FIGURE || mode == MODE_TAP_FACE) {
                        return true;
                    }
                    float best = dp(36);
                    for (Handle hd : handles()) {
                        float d = (float) Math.hypot(e.getX() - hd.x, e.getY() - hd.y);
                        // Small handles first, so a small eye's handles can be grabbed even next to its middle.
                        if (hd.type == Handle.JOINT || hd.type == Handle.BONE) {
                            d += dp(4);
                        }
                        if (d <= best) {
                            best = d;
                            dragging = hd;
                        }
                    }
                    if (dragging == null) {
                        // Double-tap on empty space: back to the whole picture.
                        if (e.getEventTime() - lastTapTime < 300) {
                            zoom = 1f;
                            panX = 0f;
                            panY = 0f;
                            lastTapTime = 0;
                        } else {
                            lastTapTime = e.getEventTime();
                        }
                    } else if (dragging.type == Handle.JOINT) {
                        pickedFigure = dragging.figure;
                        pickedJoint = dragging.index;
                        pickedBone = -1;
                        showFigure();
                    } else if (dragging.type == Handle.BONE) {
                        pickedBone = dragging.index;
                    } else {
                        pickedFigure = dragging.figure;
                        showFigure();
                    }
                    invalidate();
                    // Keep the gesture either way, so a second finger can zoom.
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (multiTouch) {
                        return true;
                    }
                    if (mode == MODE_PAINT || mode == MODE_ERASE) {
                        paint(e.getX(), e.getY());
                        invalidate();
                        return true;
                    }
                    if (dragging != null) {
                        move(dragging, e.getX(), e.getY());
                        dragging.x = e.getX();
                        dragging.y = e.getY();
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if ((mode == MODE_ADD_FIGURE || mode == MODE_TAP_FACE) && !multiTouch
                            && Math.hypot(e.getX() - downX, e.getY() - downY) < dp(12)) {
                        placeFromTap(Math.max(0f, Math.min(1f, (e.getX() - bounds.left) / bounds.width())),
                                Math.max(0f, Math.min(1f, (e.getY() - bounds.top) / bounds.height())),
                                mode == MODE_ADD_FIGURE);
                    }
                    dragging = null;
                    invalidate();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = null;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        private void move(Handle hd, float ex, float ey) {
            float nx = Math.max(0f, Math.min(1f, (ex - bounds.left) / bounds.width()));
            float ny = Math.max(0f, Math.min(1f, (ey - bounds.top) / bounds.height()));
            float bw = bounds.width();
            CharacterRig fig = hd.figure >= 0 ? rig.figure(hd.figure) : null;
            switch (hd.type) {
                case Handle.JOINT:
                    fig.x[hd.index] = nx;
                    fig.y[hd.index] = ny;
                    break;
                case Handle.BONE:
                    rig.bones.get(hd.index).x = nx;
                    rig.bones.get(hd.index).y = ny;
                    break;
                case Handle.EYE:
                    fig.eyeX[hd.index] = nx;
                    fig.eyeY[hd.index] = ny;
                    break;
                case Handle.EYE_WIDTH:
                case Handle.EYE_HEIGHT: {
                    int side = hd.index;
                    float dx = ex - sx(fig.eyeX[side]);
                    float dy = ey - sy(fig.eyeY[side]);
                    float c = (float) Math.cos(fig.eyeAngle[side]);
                    float s = (float) Math.sin(fig.eyeAngle[side]);
                    if (hd.type == Handle.EYE_WIDTH) {
                        fig.eyeW[side] = CharacterRig.clampEye(2f * Math.abs(dx * c + dy * s) / bw);
                    } else {
                        fig.eyeH[side] = CharacterRig.clampEye(2f * Math.abs(-dx * s + dy * c) / bw);
                    }
                    break;
                }
                case Handle.EYE_TURN: {
                    int side = hd.index;
                    float dx = ex - sx(fig.eyeX[side]);
                    float dy = ey - sy(fig.eyeY[side]);
                    fig.eyeAngle[side] = CharacterRig.clampAngle((float) Math.atan2(dx, -dy));
                    break;
                }
                case Handle.MOUTH:
                    fig.mouthX = nx;
                    fig.mouthY = ny;
                    break;
                case Handle.MOUTH_TURN: {
                    float dx = ex - sx(fig.mouthX);
                    float dy = ey - sy(fig.mouthY);
                    fig.mouthAngle = CharacterRig.clampAngle((float) Math.atan2(dx, -dy));
                    break;
                }
                default: {
                    float dx = ex - sx(fig.mouthX);
                    float dy = ey - sy(fig.mouthY);
                    float along = dx * (float) Math.cos(fig.mouthAngle) + dy * (float) Math.sin(fig.mouthAngle);
                    fig.mouthW = CharacterRig.clampEye(2f * Math.abs(along) / bw);
                    break;
                }
            }
        }
    }
}
