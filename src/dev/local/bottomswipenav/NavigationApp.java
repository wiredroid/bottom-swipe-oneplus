package dev.local.bottomswipenav;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.Objects;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public final class NavigationApp extends Application implements XposedServiceHelper.OnServiceListener {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable sync = this::syncMarks;
    private final SharedPreferences.OnSharedPreferenceChangeListener localChanges = (preferences, key) -> {
        main.removeCallbacks(sync);
        main.post(sync);
    };
    private SharedPreferences marks;
    private SharedPreferences remoteMarks;
    private XposedService boundService;
    private int importRevision;

    @Override
    public void onCreate() {
        super.onCreate();
        marks = getSharedPreferences(MarkStyle.GROUP, MODE_PRIVATE);
        marks.registerOnSharedPreferenceChangeListener(localChanges);
        XposedServiceHelper.registerListener(this);
    }

    SharedPreferences marks() { return marks; }
    boolean isConnected() { return remoteMarks != null; }
    int importRevision() { return importRevision; }

    @Override
    public void onServiceBind(XposedService service) {
        main.post(() -> {
            try {
                SharedPreferences connected = service.getRemotePreferences(MarkStyle.GROUP);
                if (copyPreferences(connected, marks, true)) importRevision++;
                boundService = service;
                remoteMarks = connected;
                syncMarks();
            } catch (RuntimeException failure) {
                Log.w("OnePlusBottomSwipe", "Could not connect to LSPosed preferences", failure);
            }
        });
    }

    @Override
    public void onServiceDied(XposedService service) {
        main.post(() -> {
            if (boundService == service) {
                boundService = null;
                remoteMarks = null;
            }
        });
    }

    private void syncMarks() {
        if (remoteMarks == null) return;
        try {
            copyPreferences(marks, remoteMarks, false);
        } catch (RuntimeException failure) {
            Log.w("OnePlusBottomSwipe", "Could not apply saved preferences to LSPosed", failure);
        }
    }

    private static boolean copyPreferences(SharedPreferences source, SharedPreferences target, boolean onlyMissing) {
        var existing = target.getAll();
        var editor = target.edit();
        boolean changed = false;
        for (var entry : source.getAll().entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (onlyMissing ? existing.containsKey(key) : Objects.equals(value, existing.get(key))) continue;
            if (value instanceof String text) editor.putString(key, text);
            else if (value instanceof Integer number) editor.putInt(key, number);
            else if (value instanceof Boolean checked) editor.putBoolean(key, checked);
            else continue;
            changed = true;
        }
        if (changed) editor.apply();
        return changed;
    }
}
