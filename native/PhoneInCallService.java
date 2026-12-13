package com.telefon.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.ContactsContract;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;
import android.telecom.VideoProfile;
import com.getcapacitor.JSObject;
import java.util.List;

public class PhoneInCallService extends InCallService {
    static PhoneInCallService instance;
    static Call current;
    static final Handler H = new Handler(Looper.getMainLooper());
    static final int NID = 1;

    private final Call.Callback cb = new Call.Callback() {
        @Override
        public void onStateChanged(Call call, int state) {
            if (call == current) {
                notifyUser(call);
                emit();
            }
        }

        @Override
        public void onDetailsChanged(Call call, Call.Details details) {
            if (call == current) emit();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel calls = new NotificationChannel("calls", "Входящие звонки", NotificationManager.IMPORTANCE_HIGH);
        calls.setSound(null, null);
        calls.enableVibration(false);
        nm.createNotificationChannel(calls);
        nm.createNotificationChannel(new NotificationChannel("ongoing", "Текущий звонок", NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        current = null;
        super.onDestroy();
    }

    @Override
    public void onCallAdded(Call call) {
        super.onCallAdded(call);
        call.registerCallback(cb);
        current = call;
        notifyUser(call);
        if (call.getState() != Call.STATE_RINGING) {
            try {
                startActivity(openIntent());
            } catch (Exception ignored) { }
        }
        emit();
    }

    @Override
    public void onCallRemoved(Call call) {
        super.onCallRemoved(call);
        call.unregisterCallback(cb);
        if (call == current) {
            current = null;
            List<Call> l = getCalls();
            for (int i = l.size() - 1; i >= 0; i--) {
                Call c = l.get(i);
                if (c != call && c.getState() != Call.STATE_DISCONNECTED) {
                    current = c;
                    break;
                }
            }
            getSystemService(NotificationManager.class).cancel(NID);
            DialerPlugin p = DialerPlugin.instance;
            if (p != null) {
                JSObject o = new JSObject();
                o.put("state", "ended");
                p.fire("callState", o);
            }
            if (current != null) {
                notifyUser(current);
                emit();
            }
        }
    }

    @Override
    public void onCallAudioStateChanged(CallAudioState state) {
        emit();
    }

    private Intent openIntent() {
        return new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private Notification.Action action(String title, String act, int code, int icon) {
        PendingIntent pi = PendingIntent.getBroadcast(this, code,
                new Intent(this, CallActionReceiver.class).setAction(act),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), title, pi).build();
    }

    private PowerManager.WakeLock wl;

    @SuppressWarnings("deprecation")
    private void wake() {
        try {
            PowerManager pm = getSystemService(PowerManager.class);
            if (wl != null && wl.isHeld()) wl.release();
            wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP
                    | PowerManager.ON_AFTER_RELEASE, "telefon:ring");
            wl.acquire(20000);
        } catch (Exception ignored) { }
    }

    private String lookup(String num) {
        if (num == null || num.isEmpty()) return "Скрытый номер";
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return num;
        try (Cursor c = getContentResolver().query(
                Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(num)),
                new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) { }
        return num;
    }

    private void notifyUser(Call call) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        int s = call.getState();
        if (s == Call.STATE_DISCONNECTED || s == Call.STATE_DISCONNECTING) {
            nm.cancel(NID);
            return;
        }
        boolean ring = s == Call.STATE_RINGING;
        Uri h = call.getDetails().getHandle();
        String num = h != null ? h.getSchemeSpecificPart() : "";
        PendingIntent open = PendingIntent.getActivity(this, 0, openIntent(),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, ring ? "calls" : "ongoing")
                .setSmallIcon(android.R.drawable.sym_action_call)
                .setContentTitle(ring ? "Входящий вызов" : "Звонок")
                .setContentText(lookup(num))
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setContentIntent(open);
        if (ring) {
            wake();
            b.setFullScreenIntent(open, true);
            b.addAction(action("Ответить", "ANSWER", 1, android.R.drawable.ic_menu_call));
            b.addAction(action("Отклонить", "DECLINE", 2, android.R.drawable.ic_menu_close_clear_cancel));
        } else {
            b.addAction(action("Завершить", "DECLINE", 2, android.R.drawable.ic_menu_close_clear_cancel));
        }
        nm.notify(NID, b.build());
    }

    /* ---- API used by the plugin ---- */

    static JSObject describe() {
        Call c = current;
        if (c == null) return null;
        int s = c.getState();
        String st;
        switch (s) {
            case Call.STATE_RINGING: st = "ringing"; break;
            case Call.STATE_ACTIVE: st = "active"; break;
            case Call.STATE_HOLDING: st = "holding"; break;
            case Call.STATE_DISCONNECTED: st = "ended"; break;
            default: st = "dialing";
        }
        Call.Details d = c.getDetails();
        Uri h = d.getHandle();
        JSObject o = new JSObject();
        o.put("state", st);
        o.put("number", h != null ? h.getSchemeSpecificPart() : "");
        o.put("incoming", s == Call.STATE_RINGING);
        o.put("connectTime", d.getConnectTimeMillis());
        CallAudioState a = instance != null ? instance.getCallAudioState() : null;
        o.put("muted", a != null && a.isMuted());
        o.put("speaker", a != null && a.getRoute() == CallAudioState.ROUTE_SPEAKER);
        return o;
    }

    static void emit() {
        DialerPlugin p = DialerPlugin.instance;
        if (p == null) return;
        JSObject o = describe();
        if (o == null) {
            o = new JSObject();
            o.put("state", "ended");
        }
        p.fire("callState", o);
    }

    static void answer() {
        Call c = current;
        if (c != null) c.answer(VideoProfile.STATE_AUDIO_ONLY);
    }

    static void hangup() {
        Call c = current;
        if (c == null) return;
        if (c.getState() == Call.STATE_RINGING) c.reject(false, null);
        else c.disconnect();
    }

    static void hold(boolean on) {
        Call c = current;
        if (c == null) return;
        if (on) c.hold();
        else c.unhold();
    }

    static void mute(boolean on) {
        if (instance != null) instance.setMuted(on);
    }

    static void speaker(boolean on) {
        if (instance != null)
            instance.setAudioRoute(on ? CallAudioState.ROUTE_SPEAKER : CallAudioState.ROUTE_WIRED_OR_EARPIECE);
    }

    static void dtmf(char digit) {
        final Call c = current;
        if (c == null) return;
        c.playDtmfTone(digit);
        H.postDelayed(c::stopDtmfTone, 150);
    }
}
