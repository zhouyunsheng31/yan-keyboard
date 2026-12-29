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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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
    private volatile RimeEngine rime;
    private boolean rimeLoading = false;
    private final Object rimeLock = new Object();

    private final StringBuilder buffer = new StringBuilder();
    private List<WubiEngine.Candidate> candidates = Collections.emptyList();
    private int cycleIndex = 0;
    private String aiText = null;
    private String editorContext = "";
    private boolean manualCandidates;
    private long inputSeq = 0;
    private long aiSeq = 0;
    private Runnable pendingAi;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService aiExecutor;
    private Future<?> aiTask;
    private ModelClient modelClient;
    private volatile boolean destroyed = false;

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
        RimeEngine r = rime;
        rime = null;
        if (r != null) r.close();
        if (aiExecutor != null) aiExecutor.shutdownNow();
        super.onDestroy();
    }

    private void startEngineLoad() {
        synchronized (engineLock) {
            if (engineLoading) return;
            if (engine != null) {
                startRimeLoad();
                return;
            }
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
                startRimeLoad();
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

    private void startRimeLoad() {
        synchronized (rimeLock) {
            if (rimeLoading || rime != null) return;
            rimeLoading = true;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                RimeEngine loaded = RimeEngine.open(YanImeService.this);
                synchronized (rimeLock) {
                    if (destroyed && loaded != null) {
                        loaded.close();
                        loaded = null;
                    }
                    rime = loaded;
                    rimeLoading = false;
                }
                if (loaded != null) {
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
            }
        }, "yan-rime-load");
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
    public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        resetInputState(false);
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
    public void onFinishInputView(boolean finishingInput) {
        cancelAi();
        super.onFinishInputView(finishingInput);
    }

    @Override
    public void onFinishInput() {
        resetInputState(true);
        super.onFinishInput();
    }

    @Override
    public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
                                  int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                candidatesStart, candidatesEnd);
        // Ignore callbacks that don't indicate a selection move, and editors that don't
        // report composing bounds. If the user moves out of a reported composing region,
        // finish it and don't let a late model reply replace text at the new cursor.
        if (buffer.length() > 0 && candidatesEnd >= 0
                && (newSelStart != oldSelStart || newSelEnd != oldSelEnd)
                && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            resetInputState(true);
        }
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

    private void resetInputState(boolean finishComposing) {
        boolean hadBuffer = buffer.length() > 0;
        clearBufferOnly();
        if (finishComposing && hadBuffer) {
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) {
                try {
                    ic.finishComposingText();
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
        if (aiTask != null) {
            aiTask.cancel(true);
            aiTask = null;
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
        applyComposing(computeDisplayText());
        if (keyboardView != null) {
            keyboardView.setAltAvailable(candidates.size() > 1 || aiText != null
                    || (!manualCandidates && buffer.length() >= 3));
        }
    }

    /** Local Wubi lookup + beam sentence; synchronous and fast (<= 12 blocks). */
    private PersonalMemory activeMemory() {
        return EditorPrivacy.permitsPersonalization(getCurrentInputEditorInfo())
                && ModelSettings.isMemoryEnabled(this)
                ? PersonalMemoryStore.get(this).value() : PersonalMemory.EMPTY;
    }

    private List<WubiEngine.Candidate> computeCandidates() {
        String digits = buffer.toString();
        List<WubiEngine.Candidate> out = new ArrayList<>();
        RimeEngine r = rime;
        if (r != null && digits.length() >= WubiEngine.CODE_LEN) {
            int blocks = Math.min(digits.length() / WubiEngine.CODE_LEN, WubiEngine.MAX_BLOCKS);
            String complete = digits.substring(0, blocks * WubiEngine.CODE_LEN);
            String tail = digits.substring(blocks * WubiEngine.CODE_LEN);
            List<String> texts = r.candidates(complete, blocks, 5);
            for (int i = 0; i < texts.size(); i++) {
                String sentence = texts.get(i);
                if (PersonalMemory.isHanText(sentence)) {
                    out.add(new WubiEngine.Candidate(sentence + tail, 1000.0 - i));
                }
            }
            if (!out.isEmpty() && !manualCandidates) return out;
        }
        WubiEngine e = engine;
        if (e != null && e.isLoaded()) {
            List<WubiEngine.Candidate> local = e.decode(digits, activeMemory(), manualCandidates);
            for (WubiEngine.Candidate cand : local) {
                boolean duplicate = false;
                for (WubiEngine.Candidate existing : out) {
                    if (existing.text.equals(cand.text)) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) out.add(cand);
            }
        }
        return out;
    }

    private void refreshLocal() {
        if (buffer.length() == 0) {
            candidates = Collections.emptyList();
            cycleIndex = 0;
            applyDisplay();
            return;
        }
        if ((engine == null || !engine.isLoaded()) && rime == null) {
            candidates = Collections.emptyList();
            cycleIndex = 0;
            applyDisplay();
            return;
        }
        candidates = computeCandidates();
        if (cycleIndex >= candidates.size()) cycleIndex = 0;
        applyDisplay();
    }

    private void onBufferChanged(boolean editing) {
        cancelAi();
        inputSeq++;
        cycleIndex = 0;
        manualCandidates = editing;
        aiText = null;
        refreshLocal();
        if (buffer.length() > 0) scheduleAi();
    }

    private boolean allowsAi() {
        return EditorPrivacy.permitsPersonalization(getCurrentInputEditorInfo())
                && ModelSettings.isAiEnabled(this);
    }

    private String readOptionalContext() {
        if (!allowsAi() || !ModelSettings.isContextEnabled(this) || !ModelSettings.isConfigured(this)) return "";
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        try {
            return EditorContext.redact(ic.getTextBeforeCursor(EditorContext.WINDOW, 0));
        } catch (RuntimeException unsupported) {
            return "";
        }
    }

    private void scheduleAi() {
        if (destroyed || !allowsAi()) return;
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
        if (!allowsAi()) return;
        final String key = ModelSettings.getApiKey(this);
        if (key == null || key.trim().isEmpty()) return;
        final ModelSettings.Engine selected = ModelSettings.getEngine(this);
        final String model = ModelSettings.getModel(this, selected);
        final String effort = ModelSettings.getEffort(this);
        final String context = ModelSettings.isContextEnabled(this) ? editorContext : "";
        final WubiEngine e = engine;
        if (e == null || !e.isLoaded()) return;
        final List<WubiEngine.Block> blocks = e.blocks(digits);
        if (ModelPrompt.completeBlockCount(blocks) == 0) return;
        final JevPrompt.Request jev;
        if (selected == ModelSettings.Engine.JEV) {
            jev = JevPrompt.selection(model, context, blocks, candidates);
            if (jev.options.size() < 2) return; // No decision to make; save a network request.
        } else {
            jev = null;
            boolean ambiguous = false;
            for (WubiEngine.Block b : blocks) {
                if (!b.complete) continue;
                if (b.candidates.isEmpty()) return;  // Don't ask the model to invent a code match.
                ambiguous |= b.candidates.size() > 1;
            }
            if (!ambiguous) return;
        }
        final ModelClient mc = modelClient;
        final ExecutorService ex = aiExecutor;
        if (mc == null || ex == null) return;
        try {
            aiTask = ex.submit(() -> {
                if (Thread.currentThread().isInterrupted()) return;
                ModelClient.Result res = jev != null ? mc.chooseJev(key, jev)
                        : mc.chooseSentence(key, model, effort, blocks, context);
                if (res == null || !res.success) return;
                String composed = jev != null ? res.content : ModelPrompt.validateReply(res.content, blocks);
                if (composed == null || composed.isEmpty()) return;
                mainHandler.post(() -> {
                    if (destroyed || seq != inputSeq || token != aiSeq || !allowsAi()) return;
                    if (!digits.equals(buffer.toString()) || composed.equals(computeDisplayText())) return;
                    aiText = composed;
                    applyDisplay();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // Executor shut down.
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
                if (ic.commitText(text, 1) && EditorPrivacy.permitsPersonalization(getCurrentInputEditorInfo())
                        && ModelSettings.isMemoryEnabled(this)) {
                    PersonalMemoryStore.get(this).learn(text);
                }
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
        editorContext = "";
        manualCandidates = false;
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
        if (buffer.length() == 0) editorContext = readOptionalContext();
        buffer.append(digit);
        onBufferChanged(false);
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
        String shown = computeDisplayText();
        if (!manualCandidates) {
            manualCandidates = true;
            refreshLocal();
        }
        aiText = null;
        cycleIndex = 0;
        for (int i = 0; i < candidates.size(); i++) {
            if (candidates.get(i).text.equals(shown)) {
                cycleIndex = (i + 1) % candidates.size();
                break;
            }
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
