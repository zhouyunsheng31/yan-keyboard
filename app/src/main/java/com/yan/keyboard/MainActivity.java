package com.yan.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

/** Setup / guide / model settings screen for 妍键盘. */
public class MainActivity extends Activity {
    private static final String EFFORT_LOW = ModelClient.EFFORT_LOW;
    private static final String EFFORT_NONE = ModelClient.EFFORT_NONE;

    private TextView statusTitle;
    private TextView statusDetail;

    private TextView modelStatus;
    private EditText apiKeyInput;
    private CheckBox showKeyCheck;
    private EditText modelInput;
    private Spinner engineSpinner;
    private LinearLayout effortRow;
    private ModelSettings.Engine shownEngine;
    private String jevDraft;
    private String openAiDraft;
    private Spinner effortSpinner;
    private CheckBox aiEnabledCheck;
    private CheckBox contextCheck;
    private CheckBox memoryCheck;
    private Button testButton;
    private TextView testResult;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private float density;

    private int color(int resId) {
        return getColor(resId);
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        setContentView(buildContent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        updateModelStatus();
    }

    private int mode() {
        int ui = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return ui == Configuration.UI_MODE_NIGHT_YES ? 1 : 0;
    }

    private View buildContent() {
        int bg = color(R.color.bg);
        int textPrimary = color(R.color.text_primary);
        int textSecondary = color(R.color.text_secondary);
        int accent = color(R.color.accent);
        int accentText = color(R.color.accent_text);
        int cardBg = color(R.color.card_bg);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(34), dp(22), dp(28));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Header
        TextView title = new TextView(this);
        title.setText("妍键盘");
        title.setTextColor(textPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("五笔九键 · 只敲键不用选词 · 可选 AI 整句选字");
        subtitle.setTextColor(textSecondary);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        subtitle.setPadding(0, dp(6), 0, dp(20));
        root.addView(subtitle);

        // Status card
        LinearLayout statusCard = card(cardBg, 18);
        statusTitle = new TextView(this);
        statusTitle.setTextColor(textPrimary);
        statusTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        statusTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        statusCard.addView(statusTitle);

        statusDetail = new TextView(this);
        statusDetail.setTextColor(textSecondary);
        statusDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        statusDetail.setPadding(0, dp(6), 0, dp(14));
        statusDetail.setLineSpacing(dp(3), 1f);
        statusCard.addView(statusDetail);

        Button enableBtn = makeButton("① 启用妍键盘", accent, accentText, true);
        enableBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openInputMethodSettings();
            }
        });
        statusCard.addView(enableBtn, btnLp());

        Button pickBtn = makeButton("② 选择输入法", accent, accentText, false);
        pickBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPicker();
            }
        });
        LinearLayout.LayoutParams pickLp = btnLp();
        pickLp.topMargin = dp(10);
        statusCard.addView(pickBtn, pickLp);

        root.addView(statusCard, cardLp());

        LinearLayout guides = cardText("入门教程", "随时翻看，无需启用键盘或联网。",
                cardBg, textPrimary, textSecondary);
        Button wubiGuide = makeButton(getString(R.string.tutorial_wubi), textPrimary, accentText, false);
        wubiGuide.setOnClickListener(view -> openTutorial(false));
        guides.addView(wubiGuide, btnLp());
        Button nineKeyGuide = makeButton(getString(R.string.tutorial_wubi9), textPrimary, accentText, false);
        nineKeyGuide.setOnClickListener(view -> openTutorial(true));
        LinearLayout.LayoutParams nineGuideLp = btnLp();
        nineGuideLp.topMargin = dp(10);
        guides.addView(nineKeyGuide, nineGuideLp);
        root.addView(guides, cardLp());

        // Model configuration card (opencode)
        root.addView(buildModelCard(cardBg, textPrimary, textSecondary, accent, accentText),
                cardLp());

        LinearLayout personal = cardText("个人记忆", "仅记住用妍键盘确认上屏的中文词句片段，用于本地排序。不读取历史聊天。",
                cardBg, textPrimary, textSecondary);
        memoryCheck = new CheckBox(this);
        memoryCheck.setText("启用个人记忆");
        memoryCheck.setTextColor(textPrimary);
        memoryCheck.setChecked(ModelSettings.isMemoryEnabled(this));
        personal.addView(memoryCheck);
        Button clear = makeButton("清除个人记忆", accent, accentText, false);
        clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("清除个人记忆？")
                .setMessage("将删除本机已学习的中文词句，其他设置不受影响。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清除", (dialog, which) -> {
                    PersonalMemoryStore.get(this).clear();
                    Toast.makeText(this, "已清除个人记忆", Toast.LENGTH_SHORT).show();
                }).show());
        personal.addView(clear, btnLp());
        root.addView(personal, cardLp());
        memoryCheck.setOnCheckedChangeListener((button, checked) -> ModelSettings.setMemoryEnabled(this, checked));

        // Try-it field
        TextView tryLabel = sectionLabel("试一试", textPrimary);
        root.addView(tryLabel, sectionLp());

        EditText test = new EditText(this);
        test.setHint("点这里，用妍键盘打五笔…");
        test.setHintTextColor(textSecondary);
        test.setTextColor(textPrimary);
        test.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        test.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        test.setGravity(Gravity.TOP | Gravity.START);
        test.setMinLines(2);
        test.setPadding(dp(14), dp(12), dp(14), dp(12));
        test.setBackground(rounded(cardBg, 16, 0, 0));
        root.addView(test, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Privacy card
        root.addView(cardText("隐私与说明",
                "• 权限：仅 INTERNET（只用于连接 opencode 模型接口）\n"
                        + "• 未申请存储、通讯录、剪贴板等其他权限；无广告、无统计、无第三方 SDK\n"
                        + "• 五笔词库打包在安装包内，离线可用；未配置 Key 或关闭 AI 时完全不联网\n"
                        + "• API Key 只保存在本机 App 私有存储（不参与系统备份），不写入日志、不上传别处\n"
                        + "• 开启 AI 会把当前键码和候选发给 opencode；允许前文时，还会发送光标前最多 120 字符的脱敏片段\n"
                        + "• 前文和个人记忆默认关闭；密码框及标明禁止个性化的输入框不联网、不学习",
                cardBg, textPrimary, textSecondary), cardLp());

        TextView footer = new TextView(this);
        footer.setText("版本 " + BuildConfig.VERSION_NAME + " · 五笔九键 · 可选 AI 与个人记忆");
        footer.setTextColor(textSecondary);
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(16), 0, 0);
        root.addView(footer);

        return scroll;
    }

    private void openTutorial(boolean nineKeys) {
        startActivity(new Intent(this, TutorialActivity.class)
                .putExtra(TutorialActivity.EXTRA_NINE_KEYS, nineKeys));
    }

    private LinearLayout buildModelCard(int cardBg, int textPrimary, int textSecondary,
                                        int accent, int accentText) {
        LinearLayout card = card(cardBg, 18);

        TextView heading = new TextView(this);
        heading.setText("模型配置（opencode）");
        heading.setTextColor(textPrimary);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        heading.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        card.addView(heading);

        modelStatus = new TextView(this);
        modelStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        modelStatus.setPadding(0, dp(6), 0, dp(10));
        card.addView(modelStatus);

        card.addView(fieldLabel("API Key（只保存在本机）", textSecondary));
        LinearLayout keyRow = new LinearLayout(this);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        keyRow.setGravity(Gravity.CENTER_VERTICAL);

        apiKeyInput = new EditText(this);
        apiKeyInput.setHint("sk-...");
        apiKeyInput.setHintTextColor(textSecondary);
        apiKeyInput.setTextColor(textPrimary);
        apiKeyInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        apiKeyInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        apiKeyInput.setSingleLine(true);
        apiKeyInput.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        apiKeyInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        apiKeyInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        apiKeyInput.setBackground(rounded(color(R.color.bg), 12, dp(1), textSecondary));
        keyRow.addView(apiKeyInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        showKeyCheck = new CheckBox(this);
        showKeyCheck.setText("显示");
        showKeyCheck.setTextColor(textSecondary);
        showKeyCheck.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        showKeyCheck.setPadding(dp(8), 0, 0, 0);
        showKeyCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (apiKeyInput == null) return;
                int sel = apiKeyInput.getSelectionEnd();
                if (isChecked) {
                    apiKeyInput.setTransformationMethod(
                            HideReturnsTransformationMethod.getInstance());
                } else {
                    apiKeyInput.setTransformationMethod(
                            PasswordTransformationMethod.getInstance());
                }
                int len = apiKeyInput.getText() == null ? 0 : apiKeyInput.getText().length();
                apiKeyInput.setSelection(Math.max(0, Math.min(sel, len)));
            }
        });
        keyRow.addView(showKeyCheck);
        card.addView(keyRow, fieldLp());

        card.addView(fieldLabel("AI 引擎", textSecondary));
        engineSpinner = new Spinner(this);
        ArrayAdapter<String> engines = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item,
                new String[]{"Jev 1.16（默认）", "OpenAI 兼容（DeepSeek）"});
        engines.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        engineSpinner.setAdapter(engines);
        card.addView(engineSpinner, fieldLp());

        card.addView(fieldLabel("模型", textSecondary));
        modelInput = new EditText(this);
        modelInput.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        modelInput.setHintTextColor(textSecondary);
        modelInput.setTextColor(textPrimary);
        modelInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        modelInput.setInputType(InputType.TYPE_CLASS_TEXT);
        modelInput.setSingleLine(true);
        modelInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        modelInput.setBackground(rounded(color(R.color.bg), 12, dp(1), textSecondary));
        card.addView(modelInput, fieldLp());

        effortRow = new LinearLayout(this);
        effortRow.setOrientation(LinearLayout.VERTICAL);
        effortRow.addView(fieldLabel("推理强度", textSecondary));
        effortSpinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item,
                new String[]{EFFORT_LOW, EFFORT_NONE});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        effortSpinner.setAdapter(adapter);
        effortSpinner.setBackground(rounded(color(R.color.bg), 12, dp(1), textSecondary));
        effortRow.addView(effortSpinner, fieldLp());
        card.addView(effortRow, fieldLp());

        aiEnabledCheck = new CheckBox(this);
        aiEnabledCheck.setText("启用 AI 整句选择（无 Key / 离线时自动用本地词频）");
        aiEnabledCheck.setTextColor(textPrimary);
        aiEnabledCheck.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        aiEnabledCheck.setPadding(0, dp(6), 0, dp(4));
        card.addView(aiEnabledCheck);

        contextCheck = new CheckBox(this);
        contextCheck.setText("允许随 AI 请求发送前文（最多 120 字符，尽量隐藏链接、邮件、字母与数字）");
        contextCheck.setTextColor(textPrimary);
        contextCheck.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        card.addView(contextCheck);

        Button saveBtn = makeButton("保存设置", accent, accentText, true);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveModelSettings(true);
            }
        });
        LinearLayout.LayoutParams saveLp = btnLp();
        saveLp.topMargin = dp(10);
        card.addView(saveBtn, saveLp);

        testButton = makeButton("测试连接", accent, accentText, false);
        testButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runConnectionTest();
            }
        });
        LinearLayout.LayoutParams testLp = btnLp();
        testLp.topMargin = dp(10);
        card.addView(testButton, testLp);

        testResult = new TextView(this);
        testResult.setText("测试会保存本卡片设置，并向 opencode 发送 1 条固定示例，不含输入框内容。");
        testResult.setTextColor(textSecondary);
        testResult.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        testResult.setLineSpacing(dp(3), 1f);
        testResult.setPadding(0, dp(10), 0, 0);
        card.addView(testResult);

        // Load saved values.
        apiKeyInput.setText(ModelSettings.getApiKey(this));
        jevDraft = ModelSettings.getModel(this, ModelSettings.Engine.JEV);
        openAiDraft = ModelSettings.getModel(this, ModelSettings.Engine.OPENAI);
        shownEngine = ModelSettings.getEngine(this);
        engineSpinner.setSelection(shownEngine == ModelSettings.Engine.JEV ? 0 : 1);
        displayEngineFields();
        engineSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                syncEngineSelection();
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        String effort = ModelSettings.getEffort(this);
        effortSpinner.setSelection(EFFORT_NONE.equals(effort) ? 1 : 0);
        aiEnabledCheck.setChecked(ModelSettings.isAiEnabled(this));
        contextCheck.setChecked(ModelSettings.isContextEnabled(this));
        updateModelStatus();
        return card;
    }

    private TextView fieldLabel(String text, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setPadding(0, dp(8), 0, dp(4));
        return tv;
    }

    private LinearLayout.LayoutParams fieldLp() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void syncEngineSelection() {
        ModelSettings.Engine selected = engineSpinner.getSelectedItemPosition() == 1
                ? ModelSettings.Engine.OPENAI : ModelSettings.Engine.JEV;
        if (shownEngine != selected) {
            rememberModelDraft();
            shownEngine = selected;
            displayEngineFields();
        }
    }

    private void rememberModelDraft() {
        String draft = modelInput.getText().toString().trim();
        if (shownEngine == ModelSettings.Engine.JEV) jevDraft = draft;
        else openAiDraft = draft;
    }

    private void displayEngineFields() {
        boolean jev = shownEngine == ModelSettings.Engine.JEV;
        modelInput.setHint(jev ? JevPrompt.DEFAULT_MODEL : ModelClient.DEFAULT_MODEL);
        modelInput.setText(jev ? jevDraft : openAiDraft);
        effortRow.setVisibility(jev ? View.GONE : View.VISIBLE);
    }

    private void saveModelSettings(boolean showToast) {
        if (apiKeyInput == null) return;
        syncEngineSelection();
        rememberModelDraft();
        String key = apiKeyInput.getText().toString().trim();
        String effort = String.valueOf(effortSpinner.getSelectedItem());
        ModelSettings.save(this, key, shownEngine, jevDraft, openAiDraft, effort,
                aiEnabledCheck.isChecked(), contextCheck.isChecked());
        updateModelStatus();
        if (showToast) Toast.makeText(this, "已保存到本机", Toast.LENGTH_SHORT).show();
    }

    private void updateModelStatus() {
        if (modelStatus == null) return;
        boolean configured = ModelSettings.isConfigured(this);
        if (configured) {
            String suffix = ModelSettings.isAiEnabled(this) ? "" : " · AI 已关闭";
            ModelSettings.Engine selected = ModelSettings.getEngine(this);
            String engineLabel = selected == ModelSettings.Engine.JEV ? "Jev" : "OpenAI 兼容";
            String effort = selected == ModelSettings.Engine.JEV ? "" : " · 推理 " + ModelSettings.getEffort(this);
            modelStatus.setText("状态：已配置 · " + engineLabel + " · "
                    + ModelSettings.getModel(this, selected) + effort + suffix);
            modelStatus.setTextColor(color(R.color.success));
        } else {
            modelStatus.setText("状态：未配置（本地词频五笔可用）");
            modelStatus.setTextColor(color(R.color.warn));
        }
    }

    private void runConnectionTest() {
        if (testButton == null || testResult == null) return;
        saveModelSettings(false);
        final String key = apiKeyInput.getText().toString().trim();
        final ModelSettings.Engine selected = ModelSettings.getEngine(this);
        final String model = ModelSettings.getModel(this, selected);
        if (key.isEmpty()) {
            testResult.setText("请先填写 API Key 再测试连接。");
            testResult.setTextColor(color(R.color.warn));
            return;
        }
        testButton.setEnabled(false);
        testButton.setText("测试中…");
        testResult.setText("正在连接 opencode，最多等待约 30 秒…");
        testResult.setTextColor(color(R.color.text_secondary));

        new Thread(new Runnable() {
            @Override
            public void run() {
                ModelClient client = new ModelClient();
                final ModelClient.Result result = selected == ModelSettings.Engine.JEV
                        ? client.chooseJev(key, JevPrompt.test(model)) : client.testConnection(key, model);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        if (testButton != null) {
                            testButton.setEnabled(true);
                            testButton.setText("测试连接");
                        }
                        if (testResult == null) return;
                        if (result.success) {
                            String reply = result.content == null ? "" : result.content.trim();
                            if (reply.length() > 40) reply = reply.substring(0, 40) + "…";
                            testResult.setText("测试成功 · 延迟 " + result.latencyMs
                                    + " ms · 回复：" + reply);
                            testResult.setTextColor(color(R.color.success));
                        } else {
                            String err = result.error == null ? "未知错误" : result.error;
                            if (err.length() > 200) err = err.substring(0, 200) + "…";
                            testResult.setText("测试失败 · 延迟 " + result.latencyMs
                                    + " ms · " + err);
                            testResult.setTextColor(color(R.color.warn));
                        }
                    }
                });
            }
        }, "yan-model-test").start();
    }

    private LinearLayout card(int color, int radius) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(rounded(color, radius, 0, 0));
        return card;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        return lp;
    }

    private LinearLayout.LayoutParams btnLp() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
    }

    private LinearLayout.LayoutParams sectionLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(20);
        lp.bottomMargin = dp(8);
        return lp;
    }

    private TextView sectionLabel(String text, int textColor) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tv.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        return tv;
    }

    private Button makeButton(String text, int fillColor, int textColor, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        b.setTextColor(primary ? textColor : fillColor);
        if (primary) {
            b.setBackground(rounded(fillColor, 14, 0, 0));
        } else {
            b.setBackground(rounded(Color.TRANSPARENT, 14, dp(1.5f), fillColor));
        }
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setStateListAnimator(null);
        return b;
    }

    private GradientDrawable rounded(int fill, int radiusDp, int strokePx, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokePx > 0) {
            d.setStroke(strokePx, strokeColor);
        }
        return d;
    }

    private TextView bodyText(String text, int textColor) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setLineSpacing(dp(4), 1f);
        return tv;
    }

    private LinearLayout cardText(String heading, String body, int cardBg,
                                 int textPrimary, int textSecondary) {
        LinearLayout card = card(cardBg, 18);
        TextView h = new TextView(this);
        h.setText(heading);
        h.setTextColor(textPrimary);
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        h.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        card.addView(h);
        TextView b = bodyText(body, textSecondary);
        b.setPadding(0, dp(8), 0, 0);
        card.addView(b);
        return card;
    }

    private void refreshStatus() {
        if (statusTitle == null) return;
        boolean enabled = isImeEnabled();
        boolean selected = isImeSelected();
        int success = color(R.color.success);
        int warn = color(R.color.warn);
        int accent = color(R.color.accent);
        if (selected) {
            statusTitle.setText("已启用 · 当前正在使用");
            statusTitle.setTextColor(success);
            statusDetail.setText("妍键盘已经是当前输入法。点下方「试一试」的输入框就能直接试打；在任意 App 的输入框里也会默认唤起妍键盘。");
        } else if (enabled) {
            statusTitle.setText("已启用 · 还没切换过来");
            statusTitle.setTextColor(accent);
            statusDetail.setText("点「② 选择输入法」切到「妍键盘」，或在键盘弹出后点左下角键盘图标切换。");
        } else {
            statusTitle.setText("尚未启用");
            statusTitle.setTextColor(warn);
            statusDetail.setText("点「① 启用妍键盘」，在系统设置里打开「妍键盘」开关；然后回到这里点「② 选择输入法」切到妍键盘。");
        }
    }

    private boolean isImeEnabled() {
        try {
            String enabled = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_INPUT_METHODS);
            if (enabled != null && enabled.contains(getPackageName())) return true;
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                for (android.view.inputmethod.InputMethodInfo info : imm.getEnabledInputMethodList()) {
                    if (getPackageName().equals(info.getPackageName())) return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private boolean isImeSelected() {
        try {
            String def = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD);
            if (def == null) return false;
            ComponentName cn = new ComponentName(this, YanImeService.class);
            return def.equals(cn.flattenToString()) || def.equals(cn.flattenToShortString())
                    || def.startsWith(getPackageName() + "/");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void openInputMethodSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable t) {
            try {
                Intent fallback = new Intent(Settings.ACTION_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(fallback);
                Toast.makeText(this, "请在「系统设置 → 语言和输入法」里启用妍键盘", Toast.LENGTH_LONG).show();
            } catch (Throwable t2) {
                Toast.makeText(this, "无法打开系统输入法设置", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showPicker() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showInputMethodPicker();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "请在系统输入法列表里选择「妍键盘」", Toast.LENGTH_LONG).show();
        }
    }
}
