package com.yan.keyboard;

import android.content.res.Configuration;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 妍键盘: offline 9-key Chinese IME with continuous best-reading composing
 * (no candidate bar) and a "换读" key to cycle alternative readings.
 */
public class YanImeService extends InputMethodService implements KeyboardView.Listener {
    private static final String TAG = "YanIme";
    private static final long DEBOUNCE_MS = 45L;
    private static final long DOUBLE_SPACE_MS = 380L;

    private FrameLayout rootView;
    private KeyboardView keyboardView;
    private volatile NineKeyEngine engine;
    private boolean engineLoading = false;
    private final Object engineLock = new Object();

    private final StringBuilder buffer = new StringBuilder();
    private List<NineKeyEngine.Candidate> candidates = Collections.emptyList();
    private int cycleIndex = 0;
    private String displayText = "";
    private long decodeSeq = 0;
    private Runnable pendingDecode;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService decodeExecutor;
    private boolean destroyed = false;

    private int language = KeyboardView.MODE_CN;
    private long lastSpaceTime = 0;

    // ------------------------------------------------------------ lifecycle

    @Override
    public void onCreate() {
        super.onCreate();
        decodeExecutor = Executors.newSingleThreadExecutor();
        startEngineLoad();
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        decodeSeq++;
        if (pendingDecode != null) {
            mainHandler.removeCallbacks(pendingDecode);
            pendingDecode = null;
        }
        if (decodeExecutor != null) decodeExecutor.shutdownNow();
        super.onDestroy();
    }

    private void startEngineLoad() {
        synchronized (engineLock) {
            if (engineLoading || engine != null) return;
            engineLoading = true;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                NineKeyEngine e = new NineKeyEngine();
                try {
                    loadEngineFromAssets(e);
                } catch (Throwable t) {
                    Log.e(TAG, "Failed to load lexicon", t);
                }
                synchronized (engineLock) {
                    engine = e;
                    engineLoading = false;
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        if (buffer.length() > 0) scheduleDecode(false);
                    }
                });
            }
        }, "yan-lexicon-load");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.start();
    }

    /**
     * Android's asset packaging may store assets/lexicon.tsv.gz as either
     * gzip data under its original name or as decompressed assets/lexicon.tsv
     * (AAPT strips the .gz suffix). Detect by gzip magic bytes and accept all
     * known names so the keyboard still works however the asset is packaged.
     */
    private void loadEngineFromAssets(NineKeyEngine target) throws IOException {
        String[] names = {"lexicon.tsv.gz", "lexicon.tsv", "lexicon.bin"};
        for (String name : names) {
            InputStream raw = null;
            try {
                raw = getAssets().open(name);
            } catch (IOException missing) {
                continue;
            }
            try (BufferedInputStream in = new BufferedInputStream(raw, 1 << 16)) {
                in.mark(2);
                int b0 = in.read();
                int b1 = in.read();
                in.reset();
                if (b0 == 0x1f && b1 == 0x8b) {
                    target.loadGzip(in);
                } else {
                    target.loadTsv(in);
                }
                return;
            }
        }
        throw new IOException("lexicon asset not found");
    }

    @Override
    public android.view.View onCreateInputView() {
        rootView = new FrameLayout(this);
        keyboardView = new KeyboardView(this);
        keyboardView.setListener(this);
        keyboardView.setMode(language);
        keyboardView.setEnterLabel(computeEnterLabel(getCurrentInputEditorInfo()));
        rootView.addView(keyboardView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, computeKeyboardHeight()));
        if (engine == null) startEngineLoad();
        return rootView;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        resetInputState(false);
        if (keyboardView != null) {
            keyboardView.setShiftActive(false);
            keyboardView.setMode(language);
            keyboardView.setEnterLabel(computeEnterLabel(info));
        }
        if (engine == null) startEngineLoad();
    }

    @Override
    public void onFinishInput() {
        resetInputState(true);
        super.onFinishInput();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (rootView != null) {
            ViewGroup.LayoutParams lp = rootView.getLayoutParams();
            if (lp != null) {
                lp.height = computeKeyboardHeight();
                rootView.setLayoutParams(lp);
            }
            FrameLayout.LayoutParams klp = (FrameLayout.LayoutParams) keyboardView.getLayoutParams();
            if (klp != null) {
                klp.height = computeKeyboardHeight();
                keyboardView.setLayoutParams(klp);
            }
        }
        if (keyboardView != null) keyboardView.invalidate();
    }

    private int computeKeyboardHeight() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenH = dm.heightPixels;
        int screenW = dm.widthPixels;
        boolean landscape = screenW > screenH;
        float frac = landscape ? 0.42f : 0.36f;
        int h = (int) (screenH * frac);
        int min = (int) (190 * dm.density);
        int max = (int) (330 * dm.density);
        h = Math.max(min, Math.min(max, h));
        h = Math.min(h, (int) (screenH * 0.5f));
        h = Math.max(h, (int) (140 * dm.density));
        h = Math.min(h, screenH);
        return h;
    }

    private String computeEnterLabel(EditorInfo info) {
        String label = "回车";
        if (info != null) {
            int opts = info.imeOptions;
            boolean noEnter = (opts & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
            int action = opts & EditorInfo.IME_MASK_ACTION;
            if (!noEnter) {
                switch (action) {
                    case EditorInfo.IME_ACTION_SEND:
                        label = "发送";
                        break;
                    case EditorInfo.IME_ACTION_SEARCH:
                        label = "搜索";
                        break;
                    case EditorInfo.IME_ACTION_GO:
                        label = "前往";
                        break;
                    case EditorInfo.IME_ACTION_DONE:
                        label = "完成";
                        break;
                    case EditorInfo.IME_ACTION_NEXT:
                        label = "下一项";
                        break;
                    case EditorInfo.IME_ACTION_PREVIOUS:
                        label = "上一项";
                        break;
                    default:
                        label = "回车";
                        break;
                }
            }
        }
        return label;
    }

    // ------------------------------------------------------------ state / decode

    private void resetInputState(boolean clearComposing) {
        decodeSeq++;
        if (pendingDecode != null) {
            mainHandler.removeCallbacks(pendingDecode);
            pendingDecode = null;
        }
        buffer.setLength(0);
        candidates = Collections.emptyList();
        cycleIndex = 0;
        displayText = "";
        lastSpaceTime = 0;
        if (keyboardView != null) keyboardView.setAltAvailable(false);
        if (clearComposing) {
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) {
                try {
                    ic.setComposingText("", 1);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void applyComposing(String text) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        try {
            ic.setComposingText(text == null ? "" : text, 1);
        } catch (Throwable t) {
            Log.w(TAG, "setComposingText failed", t);
        }
    }

    private void scheduleDecode(boolean resetCycle) {
        if (resetCycle) cycleIndex = 0;
        if (pendingDecode != null) {
            mainHandler.removeCallbacks(pendingDecode);
            pendingDecode = null;
        }
        final String digits = buffer.toString();
        final long seq = ++decodeSeq;
        if (digits.isEmpty()) {
            return;
        }
        pendingDecode = new Runnable() {
            @Override
            public void run() {
                pendingDecode = null;
                final ExecutorService ex = decodeExecutor;
                if (ex == null || destroyed) return;
                try {
                    ex.execute(new Runnable() {
                        @Override
                        public void run() {
                            NineKeyEngine e = engine;
                            final List<NineKeyEngine.Candidate> res =
                                    e != null ? e.decode(digits) : Collections.<NineKeyEngine.Candidate>emptyList();
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (destroyed || seq != decodeSeq) return;
                                    if (!digits.equals(buffer.toString())) return;
                                    onDecoded(digits, res);
                                }
                            });
                        }
                    });
                } catch (Throwable ignored) {
                    // executor shut down
                }
            }
        };
        mainHandler.postDelayed(pendingDecode, DEBOUNCE_MS);
    }

    private void onDecoded(String digits, List<NineKeyEngine.Candidate> res) {
        candidates = res;
        if (candidates.isEmpty()) {
            cycleIndex = 0;
            displayText = digits; // no complete reading yet: show the digits as a hint
            applyComposing(displayText);
            if (keyboardView != null) keyboardView.setAltAvailable(false);
            return;
        }
        if (cycleIndex >= candidates.size()) cycleIndex = 0;
        displayText = candidates.get(cycleIndex).text;
        applyComposing(displayText);
        if (keyboardView != null) keyboardView.setAltAvailable(candidates.size() > 1);
    }

    /** Returns the text that should be committed for the current buffer. */
    private String resolveCurrentText() {
        if (buffer.length() == 0) return "";
        if (!candidates.isEmpty()) {
            int idx = cycleIndex % candidates.size();
            return candidates.get(idx).text;
        }
        NineKeyEngine e = engine;
        if (e != null) {
            List<NineKeyEngine.Candidate> res = e.decode(buffer.toString());
            if (!res.isEmpty()) {
                int idx = cycleIndex % res.size();
                return res.get(idx).text;
            }
        }
        return buffer.toString();
    }

    /** Commits the current best reading (if any) and clears the digit buffer. */
    private String commitCurrentReading() {
        if (buffer.length() == 0) return null;
        String text = resolveCurrentText();
        InputConnection ic = getCurrentInputConnection();
        clearBufferOnly();
        if (ic != null && text != null && !text.isEmpty()) {
            try {
                ic.commitText(text, 1);
            } catch (Throwable t) {
                Log.w(TAG, "commitText failed", t);
            }
        }
        return text;
    }

    private void clearBufferOnly() {
        decodeSeq++;
        if (pendingDecode != null) {
            mainHandler.removeCallbacks(pendingDecode);
            pendingDecode = null;
        }
        buffer.setLength(0);
        candidates = Collections.emptyList();
        cycleIndex = 0;
        displayText = "";
        lastSpaceTime = 0;
        if (keyboardView != null) keyboardView.setAltAvailable(false);
    }

    private void cancelPendingDecode() {
        decodeSeq++;
        if (pendingDecode != null) {
            mainHandler.removeCallbacks(pendingDecode);
            pendingDecode = null;
        }
    }

    // ------------------------------------------------------------ key handling

    @Override
    public void onKey(String id, boolean longPress) {
        if (id == null) return;
        if (id.length() == 2 && id.charAt(0) == 'd' && id.charAt(1) >= '0' && id.charAt(1) <= '9') {
            onDigit(id.charAt(1));
            return;
        }
        if (id.startsWith("t:")) {
            onTextKey(id.substring(2));
            return;
        }
        switch (id) {
            case "del":
                onDelete(longPress);
                break;
            case "space":
                onSpace();
                break;
            case "enter":
                onEnter();
                break;
            case "alt":
                onAlt();
                break;
            case "lang":
                onToggleLanguage();
                break;
            case "shift":
                if (keyboardView != null) keyboardView.setShiftActive(!keyboardView.isShiftActive());
                break;
            case "mode:num":
                openPanel(KeyboardView.MODE_NUM);
                break;
            case "mode:sym":
                openPanel(KeyboardView.MODE_SYM);
                break;
            case "mode:back":
                backToLanguage();
                break;
            default:
                break;
        }
    }

    private void onDigit(char digit) {
        if (keyboardView == null) return;
        if (keyboardView.getMode() != KeyboardView.MODE_CN) return;
        if (buffer.length() >= NineKeyEngine.MAX_DIGITS) return;
        buffer.append(digit);
        cycleIndex = 0;
        candidates = Collections.emptyList();
        keyboardView.setAltAvailable(false);
        // Show the raw digit immediately on the very first keystroke so the
        // keyboard feels responsive; later digits keep the previous reading
        // until the debounced decode replaces it (about 45 ms).
        if (displayText.isEmpty()) {
            displayText = buffer.toString();
            applyComposing(displayText);
        }
        scheduleDecode(false);
    }

    private void onTextKey(String text) {
        if (text == null || text.isEmpty()) return;
        if (language == KeyboardView.MODE_EN && keyboardView != null
                && keyboardView.isShiftActive() && text.length() == 1) {
            char c = text.charAt(0);
            if (c >= 'a' && c <= 'z') {
                text = text.toUpperCase(Locale.ROOT);
            }
            keyboardView.setShiftActive(false);
        }
        if (buffer.length() > 0) {
            commitCurrentReading();
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            try {
                ic.commitText(text, 1);
            } catch (Throwable t) {
                Log.w(TAG, "commitText failed", t);
            }
        }
        lastSpaceTime = 0;
    }

    private void onDelete(boolean longPress) {
        if (longPress) {
            if (buffer.length() > 0) {
                clearBufferOnly();
                applyComposing("");
            } else {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) {
                    try {
                        ic.deleteSurroundingText(1, 0);
                    } catch (Throwable ignored) {
                    }
                }
            }
            return;
        }
        if (buffer.length() > 0) {
            buffer.deleteCharAt(buffer.length() - 1);
            cycleIndex = 0;
            candidates = Collections.emptyList();
            if (keyboardView != null) keyboardView.setAltAvailable(false);
            if (buffer.length() == 0) {
                clearBufferOnly();
                applyComposing("");
            } else {
                // Show remaining digits until the worker returns the new reading.
                displayText = buffer.toString();
                applyComposing(displayText);
                scheduleDecode(false);
            }
        } else {
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) {
                try {
                    ic.deleteSurroundingText(1, 0);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void onSpace() {
        if (buffer.length() > 0) {
            commitCurrentReading();
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        long now = SystemClock.uptimeMillis();
        boolean doubleSpace = language == KeyboardView.MODE_CN
                && lastSpaceTime > 0 && now - lastSpaceTime <= DOUBLE_SPACE_MS;
        try {
            if (doubleSpace) {
                ic.deleteSurroundingText(1, 0);
                ic.commitText("。", 1);
                lastSpaceTime = 0;
            } else {
                ic.commitText(" ", 1);
                lastSpaceTime = now;
            }
        } catch (Throwable t) {
            Log.w(TAG, "space failed", t);
        }
    }

    private void onEnter() {
        if (buffer.length() > 0) {
            commitCurrentReading();
        }
        performEnterAction();
    }

    private void performEnterAction() {
        EditorInfo ei = getCurrentInputEditorInfo();
        int action = ei != null
                ? (ei.imeOptions & EditorInfo.IME_MASK_ACTION) : EditorInfo.IME_ACTION_UNSPECIFIED;
        boolean noEnter = ei != null && (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        if (!noEnter && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            boolean handled = false;
            try {
                handled = sendDefaultEditorAction(true);
            } catch (Throwable ignored) {
            }
            if (!handled) {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) {
                    try {
                        ic.performEditorAction(action);
                    } catch (Throwable ignored) {
                    }
                }
            }
        } else {
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) {
                try {
                    ic.commitText("\n", 1);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void onAlt() {
        if (buffer.length() == 0) return;
        if (candidates.isEmpty()) {
            // Decode synchronously for the exact current buffer before cycling.
            NineKeyEngine e = engine;
            if (e == null) return;
            List<NineKeyEngine.Candidate> res = e.decode(buffer.toString());
            cancelPendingDecode();
            if (res.isEmpty()) return;
            candidates = res;
            cycleIndex = 0;
        }
        if (candidates.size() <= 1) {
            if (keyboardView != null) keyboardView.setAltAvailable(false);
            return;
        }
        cycleIndex = (cycleIndex + 1) % candidates.size();
        displayText = candidates.get(cycleIndex).text;
        applyComposing(displayText);
        if (keyboardView != null) keyboardView.setAltAvailable(true);
    }

    private void onToggleLanguage() {
        if (buffer.length() > 0) commitCurrentReading();
        int next = language == KeyboardView.MODE_CN ? KeyboardView.MODE_EN : KeyboardView.MODE_CN;
        language = next;
        if (keyboardView != null) {
            keyboardView.setShiftActive(false);
            keyboardView.setMode(next);
        }
    }

    private void openPanel(int panelMode) {
        if (buffer.length() > 0) commitCurrentReading();
        if (keyboardView != null) keyboardView.setMode(panelMode);
    }

    private void backToLanguage() {
        if (buffer.length() > 0) commitCurrentReading();
        if (keyboardView != null) {
            keyboardView.setShiftActive(false);
            keyboardView.setMode(language);
        }
    }
}
