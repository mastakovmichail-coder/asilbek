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
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Loads pages one by one in a hidden WebView that shares cookies with the login window. */
class PageFetcher {
    static final String READ_JS =
            "(function(){try{return JSON.stringify({u:location.href,t:(document.body?document.body.innerText:'').slice(0,400000)})}"
                    + "catch(e){return JSON.stringify({u:location.href,t:''})}})()";

    static final String LINKS_JS =
            "(function(){try{return JSON.stringify(Array.prototype.slice.call(document.querySelectorAll('a[href]')).slice(0,500)"
                    + ".map(function(a){return {t:(a.innerText||a.title||'').trim().slice(0,80),h:a.href}}))}catch(e){return '[]'}})()";
    private static final Pattern WANT = Pattern.compile("(?i)(дневник|расписан|оценк|успеваем|домашн|задани|итог|журнал|табель|уроки)");
    private static final Pattern SKIP = Pattern.compile("(?i)(logout|выход|выйти|signout|exit)");
    private static final Pattern LOGIN_TEXT = Pattern.compile("(?i)(войти через|вход в систему|авторизац|введите пароль|введите логин)");
    private static final int MAX_EXTRA = 8;

    private final Activity act;
    private final List<String> urls;
    private final boolean discover;
    private final int startCount;
    private final PluginCall call;
    private final JSArray results = new JSArray();
    private final Handler h = new Handler(Looper.getMainLooper());
    private int i = 0;
    private WebView w;
    private boolean settled;
    private Runnable timeout;

    PageFetcher(Activity act, List<String> urls, PluginCall call, boolean discover) {
        this.act = act;
        this.urls = new ArrayList<>(urls);
        this.startCount = urls.size();
        this.call = call;
        this.discover = discover;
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
        final String url = https(urls.get(i));
        ensureWebView();
        settled = false;
        final boolean[] scheduled = {false};
        w.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest rq) {
                String t = rq.getUrl().toString();
                if (t.startsWith("http://")) { v.loadUrl(https(t)); return true; }
                return false;
            }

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

    static String https(String u) {
        return (u != null && u.startsWith("http://")) ? "https://" + u.substring(7) : u;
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
            final String fu = finalUrl, tx = text;
            final boolean login = looksLikeLogin(url, fu)
                    || (tx.length() < 3000 && LOGIN_TEXT.matcher(tx.substring(0, Math.min(2500, tx.length()))).find());
            if (discover && !login && i < startCount) {
                w.evaluateJavascript(LINKS_JS, lv -> {
                    addLinks(url, fu, lv);
                    done(url, true, false, fu, tx);
                });
            } else {
                done(url, true, login, fu, tx);
            }
        });
    }

    /** Queues links from the start page that look like diary / schedule / grades pages. */
    private void addLinks(String start, String finalUrl, String val) {
        try {
            if (val == null || "null".equals(val)) return;
            Object o = new JSONTokener(val).nextValue();
            if (!(o instanceof String)) return;
            JSONArray arr = new JSONArray((String) o);
            String host = Uri.parse(start).getHost();
            int added = 0;
            for (int k = 0; k < arr.length() && added < MAX_EXTRA; k++) {
                JSONObject a = arr.getJSONObject(k);
                String t = a.optString("t", ""), hr = a.optString("h", "");
                if (!(hr.startsWith("http://") || hr.startsWith("https://"))) continue;
                String lh = Uri.parse(hr).getHost();
                if (host == null || lh == null || !lh.endsWith(host)) continue;
                int hash = hr.indexOf('#');
                String clean = https(hash >= 0 ? hr.substring(0, hash) : hr);
                if (clean.isEmpty() || clean.equals(start) || clean.equals(finalUrl) || urls.contains(clean)) continue;
                if (SKIP.matcher(t).find() || SKIP.matcher(clean).find()) continue;
                if (!WANT.matcher(t).find()) continue;
                urls.add(clean);
                added++;
            }
        } catch (Exception ignored) { }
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
