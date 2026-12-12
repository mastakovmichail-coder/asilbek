package com.dnevnik.app;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(SchoolPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
