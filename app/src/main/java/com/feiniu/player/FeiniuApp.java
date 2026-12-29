package com.feiniu.player;

import android.app.Application;

public class FeiniuApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        TlsSupport.install(this);
    }
}
