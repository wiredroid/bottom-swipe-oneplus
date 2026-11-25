package dev.local.bottomswipenav;

import android.app.Application;
import android.content.SharedPreferences;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public final class NavigationApp extends Application implements XposedServiceHelper.OnServiceListener {
    volatile SharedPreferences marks;

    @Override
    public void onCreate() {
        super.onCreate();
        XposedServiceHelper.registerListener(this);
    }

    @Override
    public void onServiceBind(XposedService service) {
        marks = service.getRemotePreferences(MarkStyle.GROUP);
    }

    @Override
    public void onServiceDied(XposedService service) {
        marks = null;
    }
}
