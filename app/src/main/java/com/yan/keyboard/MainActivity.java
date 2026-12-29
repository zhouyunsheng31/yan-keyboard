package com.yan.keyboard;

import android.app.Activity;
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
import android.widget.ArrayAdapter;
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
    private Spinner effortSpinner;
    private CheckBox aiEnabledCheck;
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

        // Model configuration card (opencode)
        root.addView(buildModelCard(cardBg, textPrimary, textSecondary, accent, accentText),
                cardLp());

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

        // Usage card
        root.addView(cardText("怎么用",
                "• 五笔 9 键：字母→2-9（2=abc … 9=wxyz），每字 4 位数字码，3 码补 1\n"
                        + "  例：你（wqiy）→ 9749，好（vbg）→ 8241；数字 1 只作补位\n"
                        + "• 屏幕上的字会实时变成本地字频最佳的整句，不满 4 位时显示已输入数字\n"
                        + "• 点「换读」循环本地候选句；空格上屏当前读法\n"
                        + "• 配置 opencode API Key 并开启 AI 后，停顿约 0.5 秒会请模型按整句语义选字；"
                        + "失败或超时（30 秒）自动回落本地读法\n"
                        + "• 回车：有读数时先上屏，再发送/换行；无内容时换行\n"
                        + "• ⌫ 删一位，长按清空当前读数\n"
                        + "• 「中/英」切英文 QWERTY；「123」「符号」切数字符号层",
                cardBg, textPrimary, textSecondary), cardLp());

        // Privacy card
        root.addView(cardText("隐私与说明",
                "• 权限：仅 INTERNET（只用于连接 opencode 模型接口）\n"
                        + "• 未申请存储、通讯录、剪贴板等其他权限；无广告、无统计、无第三方 SDK\n"
                        + "• 五笔词库打包在安装包内，离线可用；未配置 Key 或关闭 AI 时完全不联网\n"
                        + "• API Key 只保存在本机 App 私有存储（不参与系统备份），不写入日志、不上传别处\n"
                        + "• 开启 AI 时仅向 opencode 发送当前输入的键码与候选字列表\n"
                        + "  （https://opencode.ai/inference/go/openai/v1）",
                cardBg, textPrimary, textSecondary), cardLp());

        TextView footer = new TextView(this);
        footer.setText("版本 0.2.0 · 五笔九键 + 可选 AI 整句选字");
        footer.setTextColor(textSecondary);
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(16), 0, 0);
        root.addView(footer);

        return scroll;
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

        card.addView(fieldLabel("模型", textSecondary));
        modelInput = new EditText(this);
        modelInput.setHint(ModelClient.DEFAULT_MODEL);
        modelInput.setHintTextColor(textSecondary);
        modelInput.setTextColor(textPrimary);
        modelInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        modelInput.setInputType(InputType.TYPE_CLASS_TEXT);
        modelInput.setSingleLine(true);
        modelInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        modelInput.setBackground(rounded(color(R.color.bg), 12, dp(1), textSecondary));
        card.addView(modelInput, fieldLp());

        card.addView(fieldLabel("推理强度", textSecondary));
        effortSpinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item,
                new String[]{EFFORT_LOW, EFFORT_NONE});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        effortSpinner.setAdapter(adapter);
        effortSpinner.setBackground(rounded(color(R.color.bg), 12, dp(1), textSecondary));
        card.addView(effortSpinner, fieldLp());

        aiEnabledCheck = new CheckBox(this);
        aiEnabledCheck.setText("启用 AI 整句选择（无 Key / 离线时自动用本地词频）");
        aiEnabledCheck.setTextColor(textPrimary);
        aiEnabledCheck.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        aiEnabledCheck.setPadding(0, dp(6), 0, dp(4));
        card.addView(aiEnabledCheck);

        card.addView(fieldLabel("Base URL（固定）", textSecondary));
        TextView baseUrl = new TextView(this);
        baseUrl.setText(ModelClient.BASE_URL);
        baseUrl.setTextColor(textSecondary);
        baseUrl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        baseUrl.setTypeface(Typeface.MONOSPACE);
        baseUrl.setTextIsSelectable(true);
        baseUrl.setPadding(0, 0, 0, dp(4));
        card.addView(baseUrl);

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
        testResult.setText("保存到本机；测试会发送 1 次短请求「只回复OK」。");
        testResult.setTextColor(textSecondary);
        testResult.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        testResult.setLineSpacing(dp(3), 1f);
        testResult.setPadding(0, dp(10), 0, 0);
        card.addView(testResult);

        // Load saved values.
        apiKeyInput.setText(ModelSettings.getApiKey(this));
        modelInput.setText(ModelSettings.getModel(this));
        String effort = ModelSettings.getEffort(this);
        effortSpinner.setSelection(EFFORT_NONE.equals(effort) ? 1 : 0);
        aiEnabledCheck.setChecked(ModelSettings.isAiEnabled(this));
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

    private void saveModelSettings(boolean showToast) {
        if (apiKeyInput == null) return;
        String key = apiKeyInput.getText().toString().trim();
        String model = modelInput.getText().toString().trim();
        if (model.isEmpty()) {
            model = ModelClient.DEFAULT_MODEL;
            modelInput.setText(model);
        }
        String effort = String.valueOf(effortSpinner.getSelectedItem());
        boolean enabled = aiEnabledCheck.isChecked();
        ModelSettings.save(this, key, model, effort, enabled);
        updateModelStatus();
        if (showToast) {
            Toast.makeText(this, "已保存到本机", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateModelStatus() {
        if (modelStatus == null) return;
        boolean configured = ModelSettings.isConfigured(this);
        if (configured) {
            String suffix = ModelSettings.isAiEnabled(this) ? "" : " · AI 已关闭";
            modelStatus.setText("状态：已配置 · " + ModelSettings.getModel(this)
                    + " · 推理 " + ModelSettings.getEffort(this) + suffix);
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
        final String model = modelInput.getText().toString().trim();
        if (key.isEmpty()) {
            testResult.setText("请先填写 API Key 再测试连接。");
            testResult.setTextColor(color(R.color.warn));
            return;
        }
        testButton.setEnabled(false);
        testButton.setText("测试中…");
        testResult.setText("正在连接 opencode，最多等待约 30 秒…");
        testResult.setTextColor(color(R.color.text_secondary));

        final String modelToUse = model.isEmpty() ? ModelClient.DEFAULT_MODEL : model;
        new Thread(new Runnable() {
            @Override
            public void run() {
                ModelClient client = new ModelClient();
                final ModelClient.Result result = client.testConnection(key, modelToUse);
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
            statusDetail.setText("妍键盘已经是当前输入法。点上面的输入框就能直接试打；在任意 App 的输入框里也会默认唤起妍键盘。");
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
