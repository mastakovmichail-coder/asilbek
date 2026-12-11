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
}
