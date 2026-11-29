package dev.yoo.ui;

import android.app.Activity;

public final class SettingsUI {
    public static int shows;
    public static Activity lastActivity;

    public static void show(Activity activity) {
        shows++;
        lastActivity = activity;
    }

    public static void reset() {
        shows = 0;
        lastActivity = null;
    }
}
