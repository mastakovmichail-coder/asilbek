package com.dnevnik.app;

import android.app.Activity;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PluginCall;
import java.util.List;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Loads pages one by one in a hidden WebView that shares cookies with the login window. */
class PageFetcher {
    static final String READ_JS =
            "(function(){try{return JSON.stringify({u:location.href,t:(document.body?document.body.innerText:'').slice(0,400000)})}"
                    + "catch(e){return JSON.stringify({u:location.href,t:''})}})()";

    private final Activity act;
    private final List<String> urls;
    private final PluginCall call;
    private final JSArray results = new JSArray();
    private final Handler h = new Handler(Looper.getMainLooper());
    private int i = 0;
    private WebView w;
    private boolean settled;
    private Runnable timeout;

    PageFetcher(Activity act, List<String> urls, PluginCall call) {
        this.act = act;
        this.urls = urls;
        this.call = call;
    }

    private void ensureWebView() {
        if (w != null) return;
        w = new WebView(act);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUserAgentString(s.getUserAgentString().replace("; wv", ""));
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(w, true);
        ViewGroup decor = (ViewGroup) act.getWindow().getDecorView();
        decor.addView(w, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    void next() {
        if (i >= urls.size()) {
            finish();
            return;
        }
        final String url = urls.get(i);
        ensureWebView();
        settled = false;
        final boolean[] scheduled = {false};
        w.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String u) {
                if (settled || scheduled[0]) return;
                scheduled[0] = true;
                h.postDelayed(() -> read(url, 0), 2500);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame() && !settled) done(url, false, false, "", "");
            }
        });
        timeout = () -> {
            if (!settled) done(url, false, false, "", "");
        };
        h.postDelayed(timeout, 25000);
        w.loadUrl(url);
    }

    private void read(final String url, final int attempt) {
        if (settled || w == null) return;
        w.evaluateJavascript(READ_JS, val -> {
            if (settled) return;
            String finalUrl = "", text = "";
            try {
                if (val != null && !"null".equals(val)) {
                    Object o = new JSONTokener(val).nextValue();
                    if (o instanceof String) {
                        JSONObject j = new JSONObject((String) o);
                        finalUrl = j.optString("u", "");
                        text = j.optString("t", "");
                    }
                }
            } catch (Exception ignored) { }
            if (text.length() < 200 && attempt < 1) {
                h.postDelayed(() -> read(url, attempt + 1), 3000);
                return;
            }
            done(url, true, looksLikeLogin(url, finalUrl), finalUrl, text);
        });
    }

    private static boolean looksLikeLogin(String target, String finalUrl) {
        try {
            String th = Uri.parse(target).getHost(), fh = Uri.parse(finalUrl).getHost();
            if (th == null || fh == null) return false;
            if (!fh.endsWith(th)) return true;
            String path = String.valueOf(Uri.parse(finalUrl).getPath()).toLowerCase();
            return path.contains("login") || path.contains("auth") || path.contains("signin") || path.contains("esia");
        } catch (Exception e) {
            return false;
        }
    }

    private void done(String url, boolean ok, boolean login, String finalUrl, String text) {
        if (settled) return;
        settled = true;
        h.removeCallbacks(timeout);
        JSObject o = new JSObject();
        o.put("url", url);
        o.put("ok", ok && !login && text.length() > 0);
        o.put("login", login);
        o.put("text", login ? "" : text);
        results.put(o);
        i++;
        next();
    }

    private void finish() {
        try {
            CookieManager.getInstance().flush();
            if (w != null) {
                ((ViewGroup) w.getParent()).removeView(w);
                w.destroy();
                w = null;
            }
        } catch (Exception ignored) { }
        JSObject r = new JSObject();
        r.put("results", results);
        call.resolve(r);
    }
}
