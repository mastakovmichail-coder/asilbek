package com.dnevnik.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Full-screen browser: the user logs in on the real school site and saves the pages to read. */
public class SchoolActivity extends Activity {
    static final List<String[]> pages = new ArrayList<>();
    private WebView web;
    private TextView status;

    private Button pill(String text, boolean filled) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(filled ? Color.BLACK : Color.WHITE);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(100f);
        d.setColor(filled ? Color.WHITE : Color.TRANSPARENT);
        d.setStroke(3, Color.WHITE);
        b.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(8, 4, 8, 4);
        b.setLayoutParams(lp);
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String url = getIntent().getStringExtra("url");
        if (url == null) url = "https://dnevnik.edu35.ru";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setFitsSystemWindows(true);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUserAgentString(s.getUserAgentString().replace("; wv", ""));
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest req) {
                Uri u = req.getUrl();
                String sc = u.getScheme();
                if ("http".equals(sc) || "https".equals(sc)) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception ignored) { }
                return true;
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        status = new TextView(this);
        status.setTextColor(Color.LTGRAY);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        status.setGravity(Gravity.CENTER);
        status.setPadding(16, 12, 16, 4);
        updateStatus();
        root.addView(status);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(8, 4, 8, 12);
        Button back = pill("←", false);
        ((LinearLayout.LayoutParams) back.getLayoutParams()).weight = 0.4f;
        Button save = pill("Запомнить страницу", true);
        Button done = pill("Готово", false);
        back.setOnClickListener(v -> {
            if (web.canGoBack()) web.goBack();
        });
        save.setOnClickListener(v -> capture(null));
        done.setOnClickListener(v -> {
            if (pages.isEmpty()) capture(this::finish);
            else finish();
        });
        bar.addView(back);
        bar.addView(save);
        bar.addView(done);
        root.addView(bar);

        setContentView(root);
        web.loadUrl(url);
    }

    private void updateStatus() {
        status.setText("Войдите, откройте нужную страницу и нажмите «Запомнить страницу». Запомнено: " + pages.size());
    }

    private void capture(final Runnable after) {
        web.evaluateJavascript(PageFetcher.READ_JS, val -> {
            try {
                if (val != null && !"null".equals(val)) {
                    Object o = new JSONTokener(val).nextValue();
                    if (o instanceof String) {
                        JSONObject j = new JSONObject((String) o);
                        String u = j.optString("u", ""), t = j.optString("t", "");
                        if (t.length() > 0) {
                            boolean dup = false;
                            for (String[] p : pages) {
                                if (p[0].equals(u)) {
                                    p[1] = t;
                                    dup = true;
                                }
                            }
                            if (!dup) pages.add(new String[]{u, t});
                        }
                    }
                }
            } catch (Exception ignored) { }
            updateStatus();
            if (after != null) after.run();
        });
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else finish();
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            ((ViewGroup) web.getParent()).removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }
}
