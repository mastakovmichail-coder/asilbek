package com.telefon.app;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    static String pendingDial;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(DialerPlugin.class);
        super.onCreate(savedInstanceState);
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
        if (DialerPlugin.instance != null) DialerPlugin.instance.emitDial();
    }

    static void handle(Intent i) {
        if (i == null) return;
        String a = i.getAction();
        Uri d = i.getData();
        if ((Intent.ACTION_DIAL.equals(a) || Intent.ACTION_VIEW.equals(a)) && d != null && "tel".equals(d.getScheme())) {
            pendingDial = Uri.decode(d.getSchemeSpecificPart());
        }
    }
}
