package com.telefon.app;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.telecom.TelecomManager;
import android.telephony.PhoneNumberUtils;
import android.view.Window;
import androidx.activity.result.ActivityResult;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import android.app.NotificationManager;
import android.content.pm.PackageInfo;
import android.os.PowerManager;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashSet;

@CapacitorPlugin(name = "Dialer")
public class DialerPlugin extends Plugin {
    static DialerPlugin instance;

    @Override
    public void load() {
        instance = this;
    }

    @Override
    protected void handleOnDestroy() {
        if (instance == this) instance = null;
    }

    void fire(String event, JSObject data) {
        notifyListeners(event, data);
    }

    void emitDial() {
        if (MainActivity.pendingDial == null) return;
        JSObject o = new JSObject();
        o.put("number", MainActivity.pendingDial);
        MainActivity.pendingDial = null;
        notifyListeners("dial", o);
    }

    private boolean has(String perm) {
        return ContextCompat.checkSelfPermission(getContext(), perm) == PackageManager.PERMISSION_GRANTED;
    }

    private void ui(Runnable r) {
        getActivity().runOnUiThread(r);
    }

    @PluginMethod
    public void requestAll(PluginCall call) {
        ArrayList<String> need = new ArrayList<>();
        String[] all = {
                Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS,
                Manifest.permission.WRITE_CONTACTS, Manifest.permission.READ_CALL_LOG,
                Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS
        };
        for (String p : all) if (!has(p)) need.add(p);
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS))
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty())
            ActivityCompat.requestPermissions(getActivity(), need.toArray(new String[0]), 77);
        call.resolve();
    }

    @PluginMethod
    public void requestRole(PluginCall call) {
        Intent i;
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager rm = (RoleManager) getContext().getSystemService(Context.ROLE_SERVICE);
            if (rm == null || !rm.isRoleAvailable(RoleManager.ROLE_DIALER) || rm.isRoleHeld(RoleManager.ROLE_DIALER)) {
                call.resolve();
                return;
            }
            i = rm.createRequestRoleIntent(RoleManager.ROLE_DIALER);
        } else {
            i = new Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                    .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, getContext().getPackageName());
        }
        startActivityForResult(call, i, "roleResult");
    }

    @ActivityCallback
    private void roleResult(PluginCall call, ActivityResult result) {
        if (call != null) call.resolve();
    }

    @PluginMethod
    public void getState(PluginCall call) {
        JSObject r = new JSObject();
        TelecomManager tm = (TelecomManager) getContext().getSystemService(Context.TELECOM_SERVICE);
        r.put("isDefault", tm != null && getContext().getPackageName().equals(tm.getDefaultDialerPackage()));
        if (MainActivity.pendingDial != null) {
            r.put("dial", MainActivity.pendingDial);
            MainActivity.pendingDial = null;
        }
        JSObject c = PhoneInCallService.describe();
        if (c != null) r.put("call", c);
        call.resolve(r);
    }

    @PluginMethod
    public void getContacts(PluginCall call) {
        if (!has(Manifest.permission.READ_CONTACTS)) {
            call.reject("no_permission");
            return;
        }
        JSArray arr = new JSArray();
        HashSet<String> seen = new HashSet<>();
        try (Cursor c = getContext().getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    String name = c.getString(0), num = c.getString(1);
                    if (num == null || num.isEmpty()) continue;
                    String digits = num.replaceAll("\\D", "");
                    if (!seen.add(name + "|" + (digits.length() > 10 ? digits.substring(digits.length() - 10) : digits)))
                        continue;
                    JSObject o = new JSObject();
                    o.put("name", name);
                    o.put("number", num);
                    arr.put(o);
                }
            }
        } catch (Exception e) {
            call.reject("contacts_error");
            return;
        }
        JSObject r = new JSObject();
        r.put("contacts", arr);
        call.resolve(r);
    }

    @PluginMethod
    public void getCallLog(PluginCall call) {
        if (!has(Manifest.permission.READ_CALL_LOG)) {
            call.reject("no_permission");
            return;
        }
        int limit = call.getInt("limit", 60);
        Bundle args = new Bundle();
        args.putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, new String[]{CallLog.Calls.DATE});
        args.putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING);
        args.putInt(ContentResolver.QUERY_ARG_LIMIT, limit);
        JSArray arr = new JSArray();
        try (Cursor c = getContext().getContentResolver().query(CallLog.Calls.CONTENT_URI,
                new String[]{CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION},
                args, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    JSObject o = new JSObject();
                    o.put("number", c.getString(0) == null ? "" : c.getString(0));
                    o.put("type", c.getInt(1));
                    o.put("date", c.getLong(2));
                    o.put("duration", c.getLong(3));
                    arr.put(o);
                }
            }
        } catch (Exception e) {
            call.reject("calllog_error");
            return;
        }
        JSObject r = new JSObject();
        r.put("calls", arr);
        call.resolve(r);
    }

    @PluginMethod
    public void placeCall(PluginCall call) {
        String n = call.getString("number");
        if (n == null || n.isEmpty()) {
            call.reject("empty");
            return;
        }
        if (!has(Manifest.permission.CALL_PHONE)) {
            ActivityCompat.requestPermissions(getActivity(), new String[]{Manifest.permission.CALL_PHONE}, 78);
            call.reject("no_permission");
            return;
        }
        try {
            TelecomManager tm = (TelecomManager) getContext().getSystemService(Context.TELECOM_SERVICE);
            tm.placeCall(Uri.fromParts("tel", PhoneNumberUtils.stripSeparators(n), null), new Bundle());
            call.resolve();
        } catch (Exception e) {
            call.reject("call_failed");
        }
    }

    @PluginMethod
    public void answer(PluginCall call) {
        ui(PhoneInCallService::answer);
        call.resolve();
    }

    @PluginMethod
    public void hangup(PluginCall call) {
        ui(PhoneInCallService::hangup);
        call.resolve();
    }

    @PluginMethod
    public void mute(PluginCall call) {
        final boolean on = Boolean.TRUE.equals(call.getBoolean("on", false));
        ui(() -> PhoneInCallService.mute(on));
        call.resolve();
    }

    @PluginMethod
    public void hold(PluginCall call) {
        final boolean on = Boolean.TRUE.equals(call.getBoolean("on", false));
        ui(() -> PhoneInCallService.hold(on));
        call.resolve();
    }

    @PluginMethod
    public void speaker(PluginCall call) {
        final boolean on = Boolean.TRUE.equals(call.getBoolean("on", false));
        ui(() -> PhoneInCallService.speaker(on));
        call.resolve();
    }

    @PluginMethod
    public void dtmf(PluginCall call) {
        String d = call.getString("digit");
        if (d != null && !d.isEmpty()) {
            final char ch = d.charAt(0);
            ui(() -> PhoneInCallService.dtmf(ch));
        }
        call.resolve();
    }

    @PluginMethod
    public void addContact(PluginCall call) {
        if (!has(Manifest.permission.WRITE_CONTACTS)) {
            call.reject("no_permission");
            return;
        }
        try {
            ArrayList<ContentProviderOperation> ops = new ArrayList<>();
            ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build());
            ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, call.getString("name")).build());
            ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, call.getString("number"))
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE).build());
            getContext().getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
            call.resolve();
        } catch (Exception e) {
            call.reject("add_failed");
        }
    }

    @PluginMethod
    public void insertContact(PluginCall call) {
        Intent i = new Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
                .putExtra(ContactsContract.Intents.Insert.PHONE, call.getString("number"));
        getActivity().startActivity(i);
        call.resolve();
    }

    @PluginMethod
    public void setBars(PluginCall call) {
        final boolean light = Boolean.TRUE.equals(call.getBoolean("light", false));
        final Activity a = getActivity();
        a.runOnUiThread(() -> {
            int col = light ? 0xFFF4F4F2 : 0xFF000000;
            Window w = a.getWindow();
            w.setStatusBarColor(col);
            w.setNavigationBarColor(col);
            WindowInsetsControllerCompat ic = WindowCompat.getInsetsController(w, w.getDecorView());
            ic.setAppearanceLightStatusBars(light);
            ic.setAppearanceLightNavigationBars(light);
        });
        call.resolve();
    }

    /* ---- screen-off calls: what the system still needs to allow ---- */

    @PluginMethod
    public void getReady(PluginCall call) {
        Context c = getContext();
        JSObject r = new JSObject();
        boolean fsi = true;
        if (Build.VERSION.SDK_INT >= 34) {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            fsi = nm.canUseFullScreenIntent();
        }
        PowerManager pm = c.getSystemService(PowerManager.class);
        r.put("fullScreen", fsi);
        r.put("battery", pm.isIgnoringBatteryOptimizations(c.getPackageName()));
        r.put("installs", Build.VERSION.SDK_INT < 26 || c.getPackageManager().canRequestPackageInstalls());
        call.resolve(r);
    }

    @PluginMethod
    public void fixReady(PluginCall call) {
        Context c = getContext();
        String what = call.getString("what", "");
        try {
            Intent i;
            if ("fullScreen".equals(what) && Build.VERSION.SDK_INT >= 34) {
                i = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + c.getPackageName()));
            } else if ("battery".equals(what)) {
                i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + c.getPackageName()));
            } else {
                i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.getPackageName()));
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Exception e) {
            try {
                c.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) { }
        }
        call.resolve();
    }

    /* ---- self-update from the GitHub release this APK was built in ---- */

    private String repo() throws Exception {
        try (InputStream in = getContext().getAssets().open("repo.txt")) {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[256];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return o.toString("UTF-8").trim();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        return o.toString("UTF-8");
    }

    @PluginMethod
    public void checkUpdate(final PluginCall call) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(
                        "https://api.github.com/repos/" + repo() + "/releases/latest").openConnection();
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                int code = c.getResponseCode();
                if (code != 200) {
                    call.reject("GitHub ответил " + code);
                    return;
                }
                JSONObject j = new JSONObject(readAll(c.getInputStream()));
                long latest = Long.parseLong(j.getString("tag_name").replaceAll("\\D", ""));
                String url = null;
                JSONArray as = j.getJSONArray("assets");
                for (int k = 0; k < as.length(); k++) {
                    JSONObject a = as.getJSONObject(k);
                    if (a.getString("name").endsWith(".apk")) url = a.getString("browser_download_url");
                }
                PackageInfo pi = getContext().getPackageManager().getPackageInfo(getContext().getPackageName(), 0);
                long cur = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                JSObject o = new JSObject();
                o.put("current", cur);
                o.put("latest", latest);
                o.put("available", url != null && latest > cur);
                o.put("url", url == null ? "" : url);
                call.resolve(o);
            } catch (Exception e) {
                call.reject(String.valueOf(e.getMessage()));
            }
        }).start();
    }

    @PluginMethod
    public void installUpdate(final PluginCall call) {
        final String url = call.getString("url", "");
        final Context c = getContext();
        if (Build.VERSION.SDK_INT >= 26 && !c.getPackageManager().canRequestPackageInstalls()) {
            JSObject r = new JSObject();
            r.put("needPermission", true);
            call.resolve(r);
            return;
        }
        new Thread(() -> {
            try {
                File f = new File(c.getCacheDir(), "update.apk");
                HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
                h.setConnectTimeout(15000);
                h.setReadTimeout(30000);
                try (InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
                    byte[] b = new byte[65536];
                    int n;
                    while ((n = in.read(b)) > 0) out.write(b, 0, n);
                }
                Uri u = FileProvider.getUriForFile(c, c.getPackageName() + ".fileprovider", f);
                Intent i = new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(u, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
                call.resolve();
            } catch (Exception e) {
                call.reject(String.valueOf(e.getMessage()));
            }
        }).start();
    }
}
