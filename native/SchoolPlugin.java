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

    /** Opens the school site in a full-screen window; resolves with the pages the user saved. */
    @PluginMethod
    public void open(PluginCall call) {
        String url = call.getString("url", "https://dnevnik.edu35.ru");
        SchoolActivity.pages.clear();
        Intent i = new Intent(getContext(), SchoolActivity.class).putExtra("url", url);
        startActivityForResult(call, i, "openResult");
    }

    @ActivityCallback
    private void openResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        JSArray arr = new JSArray();
        for (String[] p : SchoolActivity.pages) {
            JSObject o = new JSObject();
            o.put("url", p[0]);
            o.put("text", p[1]);
            arr.put(o);
        }
        JSObject res = new JSObject();
        res.put("pages", arr);
        call.resolve(res);
    }

    /** Silently loads saved pages (with the saved login cookies) and returns their text. */
    @PluginMethod
    public void fetchMany(final PluginCall call) {
        JSArray urls = call.getArray("urls");
        final List<String> list = new ArrayList<>();
        if (urls != null) {
            for (int i = 0; i < urls.length(); i++) {
                try {
                    list.add(urls.getString(i));
                } catch (Exception ignored) { }
            }
        }
        final Activity a = getActivity();
        a.runOnUiThread(() -> new PageFetcher(a, list, call).next());
    }
}
