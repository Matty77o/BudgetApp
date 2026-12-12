package com.mattsev.budget;

import android.app.Application;
import android.content.Context;
import android.os.Build;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Saves any crash so the next launch can show it (and the user can share it). */
public class BudgetApplication extends Application {
    static final String CRASH_PREFS = "budget_crash";

    @Override public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try { record(this, "Crash on thread " + thread.getName(), error); } catch (Throwable ignored) {}
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    static void record(Context c, String where, Throwable error) {
        StringWriter sw = new StringWriter();
        if (error != null) error.printStackTrace(new PrintWriter(sw));
        String version = "?";
        try { version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception ignored) {}
        String report = "Budget " + version + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ") · "
            + Build.MANUFACTURER + " " + Build.MODEL + "\n"
            + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.UK).format(new Date()) + "\n"
            + where + "\n\n" + sw;
        if (report.length() > 12000) report = report.substring(0, 12000);
        c.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE).edit()
            .putString("report", report).putLong("at", System.currentTimeMillis()).commit();
    }
}
