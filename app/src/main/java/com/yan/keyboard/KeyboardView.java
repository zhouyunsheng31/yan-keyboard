package com.yan.keyboard;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
        public final boolean accent;
        final RectF rect = new RectF();

        Key(String id, String main, String sub, float weight, boolean function, boolean accent) {
            this.id = id;
            this.main = main;
            this.sub = sub;
            this.weight = weight;
            this.function = function;
            this.accent = accent;
        }
    }

    private static final long DELETE_REPEAT_DELAY = 420L;
    private static final long DELETE_REPEAT_INTERVAL = 75L;

    private final float density;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();
    private final Path iconPath = new Path();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final List<List<Key>> rows = new ArrayList<>();
    private int mode = MODE_CN;
    private Listener listener;
    private String enterLabel = "回车";
    private boolean altAvailable = false;
    private boolean shiftActive = false;

    private Key pressedKey;
    private float downX;
    private float downY;
    private boolean movedOffKey;
    private boolean longPressFired;
    private Runnable deleteHoldRunnable;

    public KeyboardView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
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
        pressedKey = null;
        buildMode(mode);
        requestLayout();
        invalidate();
    }

    public void setEnterLabel(String label) {
        if (label == null || label.isEmpty()) label = "回车";
        if (!label.equals(enterLabel)) {
            enterLabel = label;
            buildMode(mode);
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
        return v * density;
    }

    private boolean isDark() {
        int uiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    // ---------------------------------------------------------------- layouts

    private static Key k(String id, String main, String sub, float weight, boolean function) {
        return new Key(id, main, sub, weight, function, false);
    }

    private static Key ka(String id, String main, String sub, float weight, boolean function) {
        return new Key(id, main, sub, weight, function, true);
    }

    private void buildMode(int m) {
        rows.clear();
        if (m == MODE_CN) {
            List<Key> r1 = new ArrayList<>();
            r1.add(k("t:，", "，", null, 1f, false));
            r1.add(k("t:1", "1", "？。", 1f, false));
            r1.add(k("d2", "2", "ABC", 1f, false));
            r1.add(k("d3", "3", "DEF", 1f, false));
            r1.add(k("del", "", null, 1f, true));
            rows.add(r1);

            List<Key> r2 = new ArrayList<>();
            r2.add(k("t:。", "。", null, 1f, false));
            r2.add(k("d4", "4", "GHI", 1f, false));
            r2.add(k("d5", "5", "JKL", 1f, false));
            r2.add(k("d6", "6", "MNO", 1f, false));
            r2.add(ka("alt", "换读", null, 1f, true));
            rows.add(r2);

            List<Key> r3 = new ArrayList<>();
            r3.add(k("t:？", "？", null, 1f, false));
            r3.add(k("d7", "7", "PQRS", 1f, false));
            r3.add(k("d8", "8", "TUV", 1f, false));
            r3.add(k("d9", "9", "WXYZ", 1f, false));
            r3.add(k("enter", enterLabel, null, 1f, true));
            rows.add(r3);

            List<Key> r4 = new ArrayList<>();
            r4.add(k("mode:num", "123", null, 1.0f, true));
            r4.add(k("lang", "中/英", null, 1.0f, true));
            r4.add(k("space", "空格", null, 1.7f, true));
            r4.add(k("mode:sym", "符号", null, 0.9f, true));
            r4.add(k("enter", "回车", null, 1.0f, true));
            rows.add(r4);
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
            r4.add(ka("enter", enterLabel, null, 1.5f, true));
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
            r2.add(k("enter", enterLabel, null, 1f, true));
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
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        layoutKeys(w, h);
    }

    private void layoutKeys(int w, int h) {
        int rowCount = rows.size();
        if (rowCount == 0 || w <= 0 || h <= 0) return;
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
        final int bg = dark ? 0xFF17181A : 0xFFECEEF1;
        final int charKey = dark ? 0xFF2C2D30 : 0xFFFFFFFF;
        final int funcKey = dark ? 0xFF3B3D42 : 0xFFD9DCE1;
        final int pressedChar = dark ? 0xFF3D6657 : 0xFFC9EBE0;
        final int pressedFunc = dark ? 0xFF585B62 : 0xFFC2C7CF;
        final int textColor = dark ? 0xFFF2F3F5 : 0xFF1B1B1F;
        final int subColor = dark ? 0xFF9BA0A8 : 0xFF8A8F98;
        final int accent = dark ? 0xFF25D499 : 0xFF23C891;
        final int shadow = dark ? 0x40000000 : 0x14000000;

        canvas.drawColor(bg);

        float radius = dp(16f);
        float rowH = rows.isEmpty() ? dp(50) : rows.get(0).size() > 0 ? rows.get(0).get(0).rect.height() : dp(50);
        radius = Math.min(radius, rowH * 0.3f);

        for (List<Key> row : rows) {
            for (Key key : row) {
                boolean pressed = (key == pressedKey);
                boolean isFn = key.function;
                boolean isAccent = key.accent;
                float dy = pressed ? dp(1.5f) : 0f;
                tmpRect.set(key.rect);
                tmpRect.offset(0, dy);

                if (!dark) {
                    // Subtle bottom edge for a raised key look.
                    fillPaint.setColor(pressed ? 0x22000000 : shadow);
                    canvas.drawRoundRect(tmpRect.left, tmpRect.top + dp(1.5f), tmpRect.right,
                            tmpRect.bottom + dp(1.5f), radius, radius, fillPaint);
                }

                int fill;
                if (pressed) {
                    fill = isFn ? pressedFunc : pressedChar;
                } else if (isAccent) {
                    fill = dark ? 0xFF1F4036 : 0xFFE3F7EF;
                } else {
                    fill = isFn ? funcKey : charKey;
                }
                fillPaint.setColor(fill);
                canvas.drawRoundRect(tmpRect, radius, radius, fillPaint);

                int fg = textColor;
                if (isAccent && altAvailable) fg = accent;

                if ("del".equals(key.id)) {
                    drawBackspace(canvas, tmpRect, fg);
                    continue;
                }
                if ("shift".equals(key.id)) {
                    if (shiftActive) {
                        fillPaint.setColor(accent);
                        canvas.drawRoundRect(tmpRect, radius, radius, fillPaint);
                        fg = dark ? 0xFF10221C : 0xFFFFFFFF;
                    }
                    drawCenteredText(canvas, "大写", tmpRect, textPaint, fg, dp(13f), 0f);
                    continue;
                }

                String label = key.main;
                if (label == null) label = "";
                if (key.sub == null || key.sub.isEmpty()) {
                    float size = pickMainSize(key, label, rowH);
                    drawCenteredText(canvas, label, tmpRect, textPaint, fg, size, 0f);
                } else {
                    float mainSize = pickMainSize(key, label, rowH);
                    float subSize = clamp(rowH * 0.17f, dp(9f), dp(13f));
                    float yOff = -subSize * 0.45f;
                    drawCenteredText(canvas, label, tmpRect, textPaint, fg, mainSize, yOff);
                    drawCenteredText(canvas, key.sub, tmpRect, subTextPaint, subColor, subSize, mainSize * 0.58f + yOff * 0.2f);
                }
            }
        }

        // Thin top divider line.
        strokePaint.setColor(dark ? 0xFF2A2B2E : 0xFFDDE0E4);
        strokePaint.setStrokeWidth(dp(1f));
        canvas.drawLine(0, dp(0.5f), getWidth(), dp(0.5f), strokePaint);
    }

    private float pickMainSize(Key key, String label, float rowH) {
        float base = clamp(rowH * 0.42f, dp(17f), dp(27f));
        if ("d2".equals(key.id) || "d3".equals(key.id) || "d4".equals(key.id)
                || "d5".equals(key.id) || "d6".equals(key.id) || "d7".equals(key.id)
                || "d8".equals(key.id) || "d9".equals(key.id) || "t:1".equals(key.id)) {
            return clamp(rowH * 0.4f, dp(19f), dp(26f));
        }
        if (key.function) {
            if (label.length() <= 1) return clamp(rowH * 0.4f, dp(17f), dp(24f));
            if (label.length() == 2) return clamp(rowH * 0.27f, dp(12f), dp(17f));
            return clamp(rowH * 0.24f, dp(11f), dp(15f));
        }
        // QWERTY letters / punctuation / symbols
        if (label.length() == 1) return clamp(rowH * 0.38f, dp(17f), dp(25f));
        return clamp(rowH * 0.3f, dp(13f), dp(19f));
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private void drawCenteredText(Canvas canvas, String text, RectF rect, Paint paint,
                                  int color, float sizePx, float yOffset) {
        if (text == null || text.isEmpty()) return;
        paint.setColor(color);
        paint.setTextSize(sizePx);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f + yOffset;
        canvas.drawText(text, rect.centerX(), baseline, paint);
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
                downX = x;
                downY = y;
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
            private boolean cleared = false;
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
