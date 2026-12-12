package com.dnevnik.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * Full-screen browser for logging in on the real school site.
 * The window closes by itself as soon as the user is logged in; nothing has to be pressed.
 */
public class SchoolActivity extends Activity {
    static boolean loggedIn;
    static String landing = "";

    private static final String CHECK_JS =
            "(function(){try{var t=document.body?document.body.innerText:'';"
                    + "return JSON.stringify({u:location.href,p:!!document.querySelector('input[type=password]'),n:t.length,"
                    + "l:/войти через|вход в систему|авторизац|введите пароль|введите логин/i.test(t.slice(0,2500))})}"
                    + "catch(e){return '{}'}})()";

    private final Handler h = new Handler(Looper.getMainLooper());
    private WebView web;
    private String host = "";
    private boolean finished;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (finished || web == null) return;
            web.evaluateJavascript(CHECK_JS, val -> {
                if (finished) return;
                try {
                    if (val != null && !"null".equals(val)) {
                        Object o = new JSONTokener(val).nextValue();
                        if (o instanceof String) {
                            JSONObject j = new JSONObject((String) o);
                            String u = j.optString("u", "");
                            String uh = Uri.parse(u).getHost();
                            String path = String.valueOf(Uri.parse(u).getPath()).toLowerCase();
                            boolean onSite = uh != null && !host.isEmpty() && uh.endsWith(host);
                            boolean loginPath = path.contains("login") || path.contains("auth") || path.contains("signin") || path.contains("esia");
                            if (onSite && !loginPath && !j.optBoolean("p") && !j.optBoolean("l") && j.optInt("n") > 400) {
                                finished = true;
                                loggedIn = true;
                                landing = u;
                                finish();
                                return;
                            }
                        }
                    }
                } catch (Exception ignored) { }
                h.postDelayed(poll, 1500);
            });
        }
    };

    private Button pill(String text, float weight) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(Color.WHITE);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(100f);
        d.setColor(Color.TRANSPARENT);
        d.setStroke(3, Color.WHITE);
        b.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMargins(8, 4, 8, 4);
        b.setLayoutParams(lp);
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        loggedIn = false;
        landing = "";
        String url = getIntent().getStringExtra("url");
        if (url == null) url = "https://dnevnik.edu35.ru";
        String hh = Uri.parse(url).getHost();
        host = hh == null ? "" : hh;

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
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                String sc = u.getScheme();
                if ("http".equals(sc)) { v.loadUrl("https" + u.toString().substring(4)); return true; }
                if ("https".equals(sc)) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception ignored) { }
                return true;
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView status = new TextView(this);
        status.setText("Войдите на сайте школы. Окно закроется само, когда вход будет выполнен.");
        status.setTextColor(Color.LTGRAY);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        status.setGravity(Gravity.CENTER);
        status.setPadding(16, 12, 16, 4);
        root.addView(status);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(8, 4, 8, 12);
        Button back = pill("←", 0.4f);
        Button close = pill("Закрыть", 1f);
        back.setOnClickListener(v -> {
            if (web.canGoBack()) web.goBack();
        });
        close.setOnClickListener(v -> {
            finished = true;
            finish();
        });
        bar.addView(back);
        bar.addView(close);
        root.addView(bar);

        setContentView(root);
        web.loadUrl(url.startsWith("http://") ? "https://" + url.substring(7) : url);
        h.postDelayed(poll, 3000);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else {
            finished = true;
            finish();
        }
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        finished = true;
        h.removeCallbacksAndMessages(null);
        if (web != null) {
            ((ViewGroup) web.getParent()).removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }
}
