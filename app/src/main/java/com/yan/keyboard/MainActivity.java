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
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Setup / guide screen for 妍键盘. No permissions, no network. */
public class MainActivity extends Activity {
    private TextView statusTitle;
    private TextView statusDetail;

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
        int success = color(R.color.success);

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
        subtitle.setText("九键拼音 · 只敲键不用选词 · 完全离线");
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

        // Try-it field
        TextView tryLabel = sectionLabel("试一试", textPrimary);
        root.addView(tryLabel, sectionLp());

        EditText test = new EditText(this);
        test.setHint("点这里，用妍键盘打字…");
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
                "• 数字键输入拼音，2=abc … 9=wxyz；例如 64426 → 你好\n"
                        + "• 屏幕上的字会实时变成当前最佳读法\n"
                        + "• 点「换读」循环其他读法；空格上屏当前读法\n"
                        + "• 回车：有读数时先上屏，再发送/换行；无内容时换行\n"
                        + "• ⌫ 删一位，长按清空当前读数\n"
                        + "• 「中/英」切英文 QWERTY；「123」「符号」切数字符号层",
                cardBg, textPrimary, textSecondary), cardLp());

        // Privacy card
        root.addView(cardText("隐私与说明",
                "• 完全离线：应用未申请 INTERNET 或任何其他权限\n"
                        + "• 不收集、不上传输入内容与剪贴板\n"
                        + "• 无广告、无统计、无第三方 SDK\n"
                        + "• 九键词典打包在安装包内，本机解码",
                cardBg, textPrimary, textSecondary), cardLp());

        TextView footer = new TextView(this);
        footer.setText("版本 0.1.0 · 离线九键拼音解码");
        footer.setTextColor(textSecondary);
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(16), 0, 0);
        root.addView(footer);

        return scroll;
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
