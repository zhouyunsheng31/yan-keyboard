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
 * 妍键盘: offline 9-key Wubi 86 IME with continuous best-reading composing
 * (no candidate bar) and a "换读" key to cycle local readings. When an
 * opencode API key is configured and AI is enabled, a debounced background
 * request asks the model to pick the most natural sentence from the per-block
 * candidates; failures fall back silently to the local top1.
 */
public class YanImeService extends InputMethodService implements KeyboardView.Listener {
    private static final String TAG = "YanIme";
    private static final long AI_DEBOUNCE_MS = 500L;
    private static final long DOUBLE_SPACE_MS = 380L;

    private FrameLayout rootView;
    private KeyboardView keyboardView;
    private volatile WubiEngine engine;
    private boolean engineLoading = false;
    private final Object engineLock = new Object();

    private final StringBuilder buffer = new StringBuilder();
    private List<WubiEngine.Candidate> candidates = Collections.emptyList();
    private int cycleIndex = 0;
    private String aiText = null;
    private String displayText = "";
    private long inputSeq = 0;
    private long aiSeq = 0;
    private Runnable pendingAi;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService aiExecutor;
    private ModelClient modelClient;
    private boolean destroyed = false;

    private int language = KeyboardView.MODE_CN;
    private long lastSpaceTime = 0;

    // ------------------------------------------------------------ lifecycle

    @Override
    public void onCreate() {
        super.onCreate();
        modelClient = new ModelClient();
        aiExecutor = Executors.newSingleThreadExecutor();
        startEngineLoad();
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        inputSeq++;
        cancelAi();
        if (aiExecutor != null) aiExecutor.shutdownNow();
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
                WubiEngine e = new WubiEngine();
                try {
                    loadEngineFromAssets(e);
                } catch (Throwable t) {
                    Log.e(TAG, "Failed to load wubi lexicon", t);
                }
                synchronized (engineLock) {
                    engine = e;
                    engineLoading = false;
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        if (buffer.length() > 0) {
                            refreshLocal();
                            scheduleAi();
                        }
                    }
                });
            }
        }, "yan-wubi-load");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.start();
    }

    /**
     * Android's asset packaging may leave files as-is or decompress .gz assets
     * under a stripped name; detect by gzip magic bytes and accept both names.
     */
    private void loadEngineFromAssets(WubiEngine target) throws IOException {
        String[] names = {"wubi_lexicon.tsv", "wubi_lexicon.tsv.gz"};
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
        throw new IOException("wubi lexicon asset not found");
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
        clearBufferOnly();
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

    private void cancelAi() {
        aiSeq++;
        if (pendingAi != null) {
            mainHandler.removeCallbacks(pendingAi);
            pendingAi = null;
        }
        ModelClient mc = modelClient;
        if (mc != null) mc.cancel();
    }

    private String computeDisplayText() {
        if (buffer.length() == 0) return "";
        if (aiText != null) return aiText;
        if (!candidates.isEmpty()) {
            int idx = cycleIndex % candidates.size();
            return candidates.get(idx).text;
        }
        return buffer.toString();
    }

    private void applyDisplay() {
        displayText = computeDisplayText();
        applyComposing(displayText);
        if (keyboardView != null) {
            keyboardView.setAltAvailable(candidates.size() > 1 || aiText != null);
        }
    }

    /** Local Wubi lookup + beam sentence; synchronous and fast (<= 12 blocks). */
    private void refreshLocal() {
        WubiEngine e = engine;
        if (buffer.length() == 0) {
            candidates = Collections.emptyList();
            cycleIndex = 0;
            applyDisplay();
            return;
        }
        if (e == null || !e.isLoaded()) {
            candidates = Collections.emptyList();
            cycleIndex = 0;
            applyDisplay();
            return;
        }
        candidates = e.decode(buffer.toString());
        if (cycleIndex >= candidates.size()) cycleIndex = 0;
        applyDisplay();
    }

    private void onBufferChanged(boolean resetCycle) {
        cancelAi();
        inputSeq++;
        if (resetCycle) cycleIndex = 0;
        aiText = null;
        refreshLocal();
        if (buffer.length() > 0) scheduleAi();
    }

    private void scheduleAi() {
        if (destroyed) return;
        if (!ModelSettings.isAiEnabled(this)) return;
        String key = ModelSettings.getApiKey(this);
        if (key == null || key.trim().isEmpty()) return;
        WubiEngine e = engine;
        if (e == null || !e.isLoaded()) return;
        final String digits = buffer.toString();
        if (digits.length() < WubiEngine.CODE_LEN) return;
        final long seq = inputSeq;
        final long token = aiSeq;
        if (pendingAi != null) {
            mainHandler.removeCallbacks(pendingAi);
            pendingAi = null;
        }
        pendingAi = new Runnable() {
            @Override
            public void run() {
                pendingAi = null;
                startAiRequest(digits, seq, token);
            }
        };
        mainHandler.postDelayed(pendingAi, AI_DEBOUNCE_MS);
    }

    private void startAiRequest(final String digits, final long seq, final long token) {
        if (destroyed || seq != inputSeq || token != aiSeq) return;
        if (!ModelSettings.isAiEnabled(this)) return;
        final String key = ModelSettings.getApiKey(this);
        if (key == null || key.trim().isEmpty()) return;
        final String model = ModelSettings.getModel(this);
        final String effort = ModelSettings.getEffort(this);
        final WubiEngine e = engine;
        if (e == null || !e.isLoaded()) return;
        final List<WubiEngine.Block> blocks = e.blocks(digits);
        if (ModelPrompt.completeBlockCount(blocks) == 0) return;
        final String localTop1 = candidates.isEmpty() ? digits : candidates.get(0).text;
        final ModelClient mc = modelClient;
        final ExecutorService ex = aiExecutor;
        if (mc == null || ex == null) return;
        try {
            ex.execute(new Runnable() {
                @Override
                public void run() {
                    final ModelClient.Result res = mc.chooseSentence(key, model, effort, blocks);
                    if (res == null || !res.success) return;
                    final String composed = ModelPrompt.applyToLocalTop1(res.content, blocks, localTop1);
                    if (composed == null || composed.isEmpty()) return;
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (destroyed || seq != inputSeq || token != aiSeq) return;
                            if (!digits.equals(buffer.toString())) return;
                            aiText = composed;
                            applyDisplay();
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            // executor shut down
        }
    }

    /** Returns the text that should be committed for the current buffer. */
    private String resolveCurrentText() {
        if (buffer.length() == 0) return "";
        return computeDisplayText();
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
        cancelAi();
        inputSeq++;
        buffer.setLength(0);
        candidates = Collections.emptyList();
        cycleIndex = 0;
        aiText = null;
        displayText = "";
        lastSpaceTime = 0;
        if (keyboardView != null) keyboardView.setAltAvailable(false);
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
        if (digit < '1' || digit > '9') return;
        if (buffer.length() >= WubiEngine.MAX_DIGITS) return;
        buffer.append(digit);
        onBufferChanged(true);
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
            if (buffer.length() == 0) {
                clearBufferOnly();
                applyComposing("");
            } else {
                onBufferChanged(true);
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
        cancelAi();
        if (candidates.isEmpty()) {
            if (aiText != null) {
                aiText = null;
                applyDisplay();
            }
            return;
        }
        if (aiText != null) {
            // Drop the model reading and move to the next local reading.
            aiText = null;
            cycleIndex = candidates.size() > 1 ? 1 : 0;
        } else {
            if (candidates.size() <= 1) {
                if (keyboardView != null) keyboardView.setAltAvailable(false);
                return;
            }
            cycleIndex = (cycleIndex + 1) % candidates.size();
        }
        applyDisplay();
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
