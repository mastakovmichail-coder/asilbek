package com.dnevnik.app;

import android.app.Activity;
import android.content.Intent;
import androidx.activity.result.ActivityResult;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.util.ArrayList;
import java.util.List;

@CapacitorPlugin(name = "School")
public class SchoolPlugin extends Plugin {

    /** Opens the school site for logging in. Resolves {loggedIn, url} when the window closes. */
    @PluginMethod
    public void open(PluginCall call) {
        String url = call.getString("url", "https://dnevnik.edu35.ru");
        Intent i = new Intent(getContext(), SchoolActivity.class).putExtra("url", url);
        startActivityForResult(call, i, "openResult");
    }

    @ActivityCallback
    private void openResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        JSObject res = new JSObject();
        res.put("loggedIn", SchoolActivity.loggedIn);
        res.put("url", SchoolActivity.landing);
        call.resolve(res);
    }

    /**
     * Silently loads the given pages (using the saved login cookies) and returns their text.
     * With discover=true it also follows the links that look like diary / schedule / grades pages.
     */
    @PluginMethod
    public void fetchMany(final PluginCall call) {
        JSArray urls = call.getArray("urls");
        final boolean discover = Boolean.TRUE.equals(call.getBoolean("discover", false));
        final List<String> list = new ArrayList<>();
        if (urls != null) {
            for (int i = 0; i < urls.length(); i++) {
                try {
                    list.add(urls.getString(i));
                } catch (Exception ignored) { }
            }
        }
        final Activity a = getActivity();
        a.runOnUiThread(() -> new PageFetcher(a, list, call, discover).next());
    }
}
