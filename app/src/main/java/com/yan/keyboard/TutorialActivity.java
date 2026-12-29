package com.yan.keyboard;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowInsets;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.Toolbar;

import java.io.ByteArrayInputStream;
import java.util.Collections;

/** Reads only the selected bundled, static guide. It never contacts a network. */
public final class TutorialActivity extends Activity {
    static final String EXTRA_NINE_KEYS = "com.yan.keyboard.extra.NINE_KEYS";
    private WebView guide;

    @SuppressWarnings("deprecation") // Explicitly disable legacy file-origin access on older Android.
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean nineKeys = getIntent().getBooleanExtra(EXTRA_NINE_KEYS, false);
        int title = nineKeys ? R.string.tutorial_wubi9 : R.string.tutorial_wubi;
        String asset = "file:///android_asset/tutorial/" + (nineKeys ? "wubi9.html" : "wubi.html");
        setTitle(title);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets safe = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
        }

        Toolbar bar = new Toolbar(this);
        bar.setTitle(title);
        bar.setTitleTextColor(getColor(R.color.text_primary));
        bar.setNavigationIcon(R.drawable.ic_tutorial_back);
        bar.setNavigationContentDescription(R.string.tutorial_back);
        bar.setNavigationOnClickListener(view -> finish());
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        guide = new WebView(this);
        guide.setBackgroundColor(getColor(R.color.bg));
        WebSettings settings = guide.getSettings();
        settings.setDefaultTextEncodingName("UTF-8");
        settings.setJavaScriptEnabled(false);
        settings.setDomStorageEnabled(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setAllowContentAccess(false);
        // Android's built-in /android_asset/ is readable even with file access disabled.
        settings.setAllowFileAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setBlockNetworkLoads(true);
        guide.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !request.isForMainFrame() || !isGuide(request.getUrl().toString());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !isGuide(url);
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (request.isForMainFrame() && isGuide(request.getUrl().toString())) return null;
                return new WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden",
                        Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
            }

            private boolean isGuide(String url) {
                return url.equals(asset) || url.startsWith(asset + "#");
            }
        });
        root.addView(guide, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        guide.loadUrl(asset);
    }

    @Override
    protected void onDestroy() {
        if (guide != null) {
            guide.stopLoading();
            ((LinearLayout) guide.getParent()).removeView(guide);
            guide.destroy();
            guide = null;
        }
        super.onDestroy();
    }
}
