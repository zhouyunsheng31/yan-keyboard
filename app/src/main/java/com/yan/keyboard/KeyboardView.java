package com.yan.keyboard;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.util.TypedValue;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Self-drawn Chinese 9-key / English QWERTY / number / symbol keyboard.
 * No third-party libraries, no XML layouts.
 */
public class KeyboardView extends View {

    public static final int MODE_CN = 0;
    public static final int MODE_EN = 1;
    public static final int MODE_NUM = 2;
    public static final int MODE_SYM = 3;

    public interface Listener {
        /** Called for a key action. longPress is true only for the delete-hold clear action. */
        void onKey(String id, boolean longPress);
    }

    public static final class Key {
        public final String id;
        public final String main;
        public final String sub;
        public final float weight;
        public final boolean function;
        final RectF rect = new RectF();

        Key(String id, String main, String sub, float weight, boolean function) {
            this.id = id;
            this.main = main;
            this.sub = sub;
            this.weight = weight;
            this.function = function;
        }
    }

    private static final long DELETE_REPEAT_DELAY = 420L;
    private static final long DELETE_REPEAT_INTERVAL = 75L;

    private final Paint.FontMetrics fontMetrics = new Paint.FontMetrics();
    private final Rect inkBounds = new Rect();
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();
    private final RectF punctuationRail = new RectF();
    private final Path iconPath = new Path();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final List<List<Key>> rows = new ArrayList<>();
    private int mode = MODE_CN;
    private Listener listener;
    private String enterLabel = "回车";
    private boolean altAvailable = false;
    private boolean shiftActive = false;

    private Key pressedKey;
    private boolean movedOffKey;
    private boolean longPressFired;
    private Runnable deleteHoldRunnable;

    public KeyboardView(Context context) {
        super(context);
        setFocusable(false);
        setClickable(true);
        textPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        subTextPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        buildMode(mode);
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public int getMode() {
        return mode;
    }

    public void setMode(int newMode) {
        if (mode == newMode && !rows.isEmpty()) {
            invalidate();
            return;
        }
        mode = newMode;
        cancelDeleteHold();
        pressedKey = null;
        buildMode(mode);
        layoutKeys(getWidth(), getHeight());
        invalidate();
    }

    public void setEnterLabel(String label) {
        if (label == null || label.isEmpty()) label = "回车";
        if (!label.equals(enterLabel)) {
            enterLabel = label;
            invalidate();
        }
    }

    public String getEnterLabel() {
        return enterLabel;
    }

    public void setAltAvailable(boolean available) {
        if (altAvailable != available) {
            altAvailable = available;
            invalidate();
        }
    }

    public void setShiftActive(boolean active) {
        if (shiftActive != active) {
            shiftActive = active;
            invalidate();
        }
    }

    public boolean isShiftActive() {
        return shiftActive;
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private boolean isDark() {
        int uiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    // ---------------------------------------------------------------- layouts

    private static Key k(String id, String main, String sub, float weight, boolean function) {
        return new Key(id, main, sub, weight, function);
    }

    private void buildMode(int m) {
        rows.clear();
        if (m == MODE_CN) {
            String[] punctuation = {"，", "。", "？"};
            String[] letters = {"补位", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ"};
            for (int i = 0; i < 3; i++) {
                List<Key> row = new ArrayList<>();
                row.add(k("t:" + punctuation[i], punctuation[i], null, KeyboardGeometry.SIDE, true));
                for (int j = 0; j < 3; j++) {
                    int digit = i * 3 + j;
                    String label = Integer.toString(digit + 1);
                    row.add(k("d" + label, label, letters[digit], KeyboardGeometry.DIGIT, false));
                }
                if (i == 0) row.add(k("del", "", null, KeyboardGeometry.SIDE, true));
                if (i == 1) row.add(k("alt", "↻", "换读", KeyboardGeometry.SIDE, true));
                if (i == 2) row.add(k("enter", "", null, KeyboardGeometry.SIDE, true));
                rows.add(row);
            }
            List<Key> bottom = new ArrayList<>();
            bottom.add(k("mode:sym", "符号", null, KeyboardGeometry.SIDE, true));
            bottom.add(k("mode:num", "123", null, KeyboardGeometry.SMALL, true));
            bottom.add(k("space", "空格", null, KeyboardGeometry.SPACE, false));
            bottom.add(k("lang", "中/英", null, KeyboardGeometry.SMALL, true));
            bottom.add(k("enter", "", null, KeyboardGeometry.SIDE, true));
            rows.add(bottom);
        } else if (m == MODE_EN) {
            String[] q1 = {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"};
            String[] q2 = {"a", "s", "d", "f", "g", "h", "j", "k", "l"};
            String[] q3 = {"z", "x", "c", "v", "b", "n", "m"};
            List<Key> r1 = new ArrayList<>();
            for (String s : q1) r1.add(k("t:" + s, s, null, 1f, false));
            rows.add(r1);
            List<Key> r2 = new ArrayList<>();
            for (String s : q2) r2.add(k("t:" + s, s, null, 1f, false));
            rows.add(r2);
            List<Key> r3 = new ArrayList<>();
            r3.add(k("shift", "大写", null, 1.4f, true));
            for (String s : q3) r3.add(k("t:" + s, s, null, 1f, false));
            r3.add(k("del", "", null, 1.4f, true));
            rows.add(r3);
            List<Key> r4 = new ArrayList<>();
            r4.add(k("mode:num", "123", null, 1.1f, true));
            r4.add(k("lang", "中/英", null, 1.1f, true));
            r4.add(k("space", "空格", null, 3.6f, true));
            r4.add(k("enter", "", null, 1.5f, true));
            rows.add(r4);
        } else if (m == MODE_NUM) {
            List<Key> r1 = new ArrayList<>();
            r1.add(k("t:1", "1", null, 1f, false));
            r1.add(k("t:2", "2", null, 1f, false));
            r1.add(k("t:3", "3", null, 1f, false));
            r1.add(k("t:+", "+", null, 1f, true));
            r1.add(k("del", "", null, 1f, true));
            rows.add(r1);
            List<Key> r2 = new ArrayList<>();
            r2.add(k("t:4", "4", null, 1f, false));
            r2.add(k("t:5", "5", null, 1f, false));
            r2.add(k("t:6", "6", null, 1f, false));
            r2.add(k("t:-", "-", null, 1f, true));
            r2.add(k("enter", "", null, 1f, true));
            rows.add(r2);
            List<Key> r3 = new ArrayList<>();
            r3.add(k("t:7", "7", null, 1f, false));
            r3.add(k("t:8", "8", null, 1f, false));
            r3.add(k("t:9", "9", null, 1f, false));
            r3.add(k("t:/", "/", null, 1f, true));
            r3.add(k("mode:back", "返回", null, 1f, true));
            rows.add(r3);
            List<Key> r4 = new ArrayList<>();
            r4.add(k("t:.", ".", null, 1f, false));
            r4.add(k("t:0", "0", null, 1f, false));
            r4.add(k("t:,", ",", null, 1f, false));
            r4.add(k("space", "空格", null, 1.4f, true));
            r4.add(k("t::", ":", null, 1f, false));
            rows.add(r4);
        } else { // MODE_SYM
            String[][] grid = {
                    {"，", "。", "？", "！", "、"},
                    {"：", "；", "“", "”", "‘"},
                    {"’", "（", "）", "《", "》"},
            };
            for (String[] line : grid) {
                List<Key> row = new ArrayList<>();
                for (String s : line) row.add(k("t:" + s, s, null, 1f, false));
                rows.add(row);
            }
            List<Key> r4 = new ArrayList<>();
            r4.add(k("mode:back", "返回", null, 1.1f, true));
            r4.add(k("space", "空格", null, 1.5f, true));
            r4.add(k("t:…", "…", null, 1f, false));
            r4.add(k("t:～", "～", null, 1f, false));
            r4.add(k("t:·", "·", null, 1f, false));
            rows.add(r4);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = resolveSize(getResources().getDisplayMetrics().widthPixels, widthMeasureSpec);
        int wanted = KeyboardGeometry.preferredHeight(width, getResources().getDisplayMetrics().heightPixels);
        setMeasuredDimension(width, resolveSize(wanted, heightMeasureSpec));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        layoutKeys(w, h);
    }

    private void layoutKeys(int w, int h) {
        int rowCount = rows.size();
        if (rowCount == 0 || w <= 0 || h <= 0) return;
        if (mode == MODE_CN) {
            float sx = w / (float) KeyboardGeometry.WIDTH;
            float sy = h / (float) KeyboardGeometry.HEIGHT;
            for (int i = 0; i < rowCount; i++) {
                float x = KeyboardGeometry.X_INSET;
                float y = KeyboardGeometry.rowTop(i);
                float height = i == 3 ? KeyboardGeometry.BOTTOM_HEIGHT : KeyboardGeometry.ROW_HEIGHT;
                for (Key key : rows.get(i)) {
                    key.rect.set(x * sx, y * sy, (x + key.weight) * sx, (y + height) * sy);
                    x += key.weight + KeyboardGeometry.X_GAP;
                }
            }
            RectF first = rows.get(0).get(0).rect;
            RectF third = rows.get(2).get(0).rect;
            punctuationRail.set(first.left, first.top, first.right, third.bottom);
            return;
        }
        float pad = dp(3f);
        float gapX = dp(3f);
        float gapY = dp(4f);
        float availH = h - pad * 2f - gapY * (rowCount - 1);
        float rowH = availH / rowCount;
        float y = pad;
        for (List<Key> row : rows) {
            float totalWeight = 0f;
            for (Key key : row) totalWeight += key.weight;
            float availW = w - pad * 2f - gapX * (row.size() - 1);
            float x = pad;
            for (Key key : row) {
                float kw = availW * (key.weight / totalWeight);
                key.rect.set(x, y, x + kw, y + rowH);
                x += kw + gapX;
            }
            y += rowH + gapY;
        }
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        boolean dark = isDark();
        int bg = dark ? 0xFF202022 : 0xFFF4F4F4;
        int charKey = dark ? 0xFF363638 : 0xFFFFFFFF;
        int funcKey = dark ? 0xFF4A4A4D : 0xFFE0E0E3;
        int pressedChar = dark ? 0xFF404F49 : 0xFFE1F2EB;
        int pressedFunc = dark ? 0xFF585A5D : 0xFFCACACF;
        int textColor = dark ? 0xFFF4F4F5 : 0xFF222224;
        int subColor = dark ? 0xFFB8B8BC : 0xFF626268;
        int actionText = dark ? 0xFF64E2B7 : 0xFF076748;
        int actionKey = dark ? 0xFF264B3F : 0xFFD8F5EA;
        int shadow = dark ? 0x80000000 : 0x26000000;
        canvas.drawColor(bg);

        // In portrait this is width / 1080; respect available height in landscape.
        float ux = Math.min(getWidth() / (float) KeyboardGeometry.WIDTH,
                getHeight() / (float) KeyboardGeometry.HEIGHT);
        float radius = ux * KeyboardGeometry.CORNER;
        float depth = ux * KeyboardGeometry.SHADOW;
        boolean isNine = mode == MODE_CN;

        if (isNine) {
            drawCap(canvas, punctuationRail, radius, depth, funcKey, shadow);
            strokePaint.setColor(dark ? 0xFF616164 : 0xFFC5C5C9);
            strokePaint.setStrokeWidth(ux * 2f);
            for (int i = 0; i < 2; i++) {
                float y = (rows.get(i).get(0).rect.bottom + rows.get(i + 1).get(0).rect.top) / 2f;
                canvas.drawLine(punctuationRail.left + 25f * ux, y,
                        punctuationRail.right - 25f * ux, y, strokePaint);
            }
        }
        for (int r = 0; r < rows.size(); r++) {
            List<Key> row = rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                Key key = row.get(c);
                boolean pressed = key == pressedKey && !movedOffKey;
                boolean punctuation = isNine && r < 3 && c == 0;
                boolean active = ("alt".equals(key.id) && altAvailable)
                        || ("shift".equals(key.id) && shiftActive);
                tmpRect.set(key.rect);
                if (pressed) {
                    tmpRect.inset(tmpRect.width() * 0.012f, tmpRect.height() * 0.012f);
                    tmpRect.offset(0, depth * 0.65f);
                }
                int fill = active ? actionKey : key.function ? funcKey : charKey;
                if (pressed) fill = key.function ? pressedFunc : pressedChar;
                if (!punctuation || pressed) {
                    drawCap(canvas, tmpRect, radius, pressed || punctuation ? 0 : depth, fill, shadow);
                }

                int fg = active ? actionText : textColor;
                if ("del".equals(key.id)) {
                    drawBackspace(canvas, tmpRect, fg);
                    continue;
                }
                String label = "enter".equals(key.id) ? enterLabel : key.main;
                float refSize = key.function ? 44f : 50f;
                if ("d1".equals(key.id)) refSize = 56f;
                float mainSize = textSize(refSize, ux);
                if (key.sub == null) {
                    drawCenteredText(canvas, label, tmpRect, textPaint, fg, mainSize, 0f, punctuation);
                } else {
                    float subSize = textSize("alt".equals(key.id) ? 31f : 27f, ux);
                    drawCenteredText(canvas, label, tmpRect, textPaint, fg, mainSize,
                            -0.14f * tmpRect.height(), false);
                    drawCenteredText(canvas, key.sub, tmpRect, subTextPaint,
                            active ? actionText : subColor, subSize, 0.23f * tmpRect.height(), false);
                }
            }
        }
    }

    private float textSize(float refSize, float unitPx) {
        // Width-relative design size in sp; cap large-font scaling so a key's labels stay inside it.
        return Math.min(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                refSize * unitPx / dp(1f), getResources().getDisplayMetrics()), refSize * unitPx * 1.2f);
    }

    private void drawCap(Canvas canvas, RectF rect, float corner, float depth, int color, int shadow) {
        if (depth > 0) {
            fillPaint.setColor(shadow);
            canvas.drawRoundRect(rect.left, rect.top + depth, rect.right,
                    rect.bottom + depth, corner, corner, fillPaint);
        }
        fillPaint.setColor(color);
        canvas.drawRoundRect(rect, corner, corner, fillPaint);
    }

    private void drawCenteredText(Canvas canvas, String text, RectF rect, Paint paint,
                                  int color, float sizePx, float yOffset, boolean centerInk) {
        if (text == null || text.isEmpty()) return;
        paint.setColor(color);
        paint.setTextSize(sizePx);
        float maxWidth = rect.width() * 0.83f;
        float measured = paint.measureText(text);
        if (measured > maxWidth) paint.setTextSize(sizePx * maxWidth / measured);
        if (centerInk) {
            paint.setTextAlign(Paint.Align.LEFT);
            paint.getTextBounds(text, 0, text.length(), inkBounds);
            canvas.drawText(text, rect.centerX() - inkBounds.exactCenterX(),
                    rect.centerY() - inkBounds.exactCenterY(), paint);
        } else {
            paint.setTextAlign(Paint.Align.CENTER);
            paint.getFontMetrics(fontMetrics);
            float baseline = rect.centerY() - (fontMetrics.ascent + fontMetrics.descent) / 2f + yOffset;
            canvas.drawText(text, rect.centerX(), baseline, paint);
        }
    }

    private void drawBackspace(Canvas canvas, RectF r, int color) {
        float cx = r.centerX();
        float cy = r.centerY();
        float s = Math.min(r.width(), r.height()) * 0.34f;
        float strokeW = Math.max(dp(1.8f), s * 0.11f);
        strokePaint.setColor(color);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(strokeW);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        iconPath.reset();
        iconPath.moveTo(cx - s * 0.95f, cy);
        iconPath.lineTo(cx - s * 0.42f, cy - s * 0.64f);
        iconPath.lineTo(cx + s * 0.92f, cy - s * 0.64f);
        iconPath.lineTo(cx + s * 0.92f, cy + s * 0.64f);
        iconPath.lineTo(cx - s * 0.42f, cy + s * 0.64f);
        iconPath.close();
        canvas.drawPath(iconPath, strokePaint);
        canvas.drawLine(cx - s * 0.18f, cy - s * 0.28f, cx + s * 0.5f, cy + s * 0.28f, strokePaint);
        canvas.drawLine(cx + s * 0.5f, cy - s * 0.28f, cx - s * 0.18f, cy + s * 0.28f, strokePaint);
        strokePaint.setStyle(Paint.Style.FILL);
    }

    // ---------------------------------------------------------------- touch

    private Key findKey(float x, float y) {
        if (mode == MODE_CN && punctuationRail.contains(x, y)) {
            for (int row = 0; row < 2; row++) {
                Key key = rows.get(row).get(0);
                if (y < (key.rect.bottom + rows.get(row + 1).get(0).rect.top) / 2f) return key;
            }
            return rows.get(2).get(0);
        }
        for (List<Key> row : rows) {
            for (Key key : row) {
                if (key.rect.contains(x, y)) return key;
            }
        }
        return null;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                cancelDeleteHold();
                Key key = findKey(x, y);
                if (key == null) return false;
                pressedKey = key;
                movedOffKey = false;
                longPressFired = false;
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                invalidate();
                if ("del".equals(key.id)) {
                    startDeleteHold();
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (pressedKey == null) return false;
                if (!movedOffKey) {
                    float slop = dp(10f);
                    if (x < pressedKey.rect.left - slop || x > pressedKey.rect.right + slop
                            || y < pressedKey.rect.top - slop || y > pressedKey.rect.bottom + slop) {
                        movedOffKey = true;
                        if ("del".equals(pressedKey.id)) {
                            cancelDeleteHold();
                        }
                        invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                Key key = pressedKey;
                pressedKey = null;
                if (key != null && "del".equals(key.id)) {
                    cancelDeleteHold();
                    if (!movedOffKey && !longPressFired) {
                        fireKey("del", false);
                    }
                } else if (key != null && !movedOffKey) {
                    fireKey(key.id, false);
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                pressedKey = null;
                cancelDeleteHold();
                invalidate();
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    private void fireKey(String id, boolean longPress) {
        Listener l = listener;
        if (l != null) l.onKey(id, longPress);
    }

    private void startDeleteHold() {
        final Key keyRef = pressedKey;
        deleteHoldRunnable = new Runnable() {
            private boolean repeating = false;

            @Override
            public void run() {
                if (pressedKey == null || pressedKey != keyRef || movedOffKey) return;
                if (!repeating) {
                    // First hold event: let the service clear the digit buffer.
                    repeating = true;
                    longPressFired = true;
                    fireKey("del", true);
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    handler.postDelayed(this, DELETE_REPEAT_INTERVAL);
                } else {
                    fireKey("del", false);
                    handler.postDelayed(this, DELETE_REPEAT_INTERVAL);
                }
            }
        };
        handler.postDelayed(deleteHoldRunnable, DELETE_REPEAT_DELAY);
    }

    private void cancelDeleteHold() {
        if (deleteHoldRunnable != null) {
            handler.removeCallbacks(deleteHoldRunnable);
            deleteHoldRunnable = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cancelDeleteHold();
        pressedKey = null;
    }
}
