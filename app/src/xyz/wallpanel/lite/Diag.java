package xyz.wallpanel.lite;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Tiny ring buffer of diagnostic events, shown in MainActivity and written to logcat. */
public final class Diag {

    private static final String KEY = "diag_lines";
    private static final int MAX_LINES = 16;
    private static final String TAG = "WallPanelLite";

    private Diag() {
    }

    public static synchronized void log(Context ctx, String msg) {
        if (ctx == null || msg == null) return;
        try {
            Log.i(TAG, msg);
            Context app = ctx.getApplicationContext();
            SharedPreferences sp = Prefs.sp(app);
            String old = sp.getString(KEY, "");
            String line = new SimpleDateFormat("HH:mm:ss", Locale.ITALIAN).format(new Date())
                    + "  " + msg;
            String all = (old == null || old.isEmpty()) ? line : old + "\n" + line;
            String[] parts = all.split("\n");
            if (parts.length > MAX_LINES) {
                StringBuilder sb = new StringBuilder();
                for (int i = parts.length - MAX_LINES; i < parts.length; i++) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(parts[i]);
                }
                all = sb.toString();
            }
            sp.edit().putString(KEY, all).apply();
        } catch (Exception ignored) {
        }
    }

    public static String read(Context ctx) {
        String s = Prefs.sp(ctx).getString(KEY, "");
        return s == null ? "" : s;
    }

    public static void clear(Context ctx) {
        Prefs.sp(ctx).edit().remove(KEY).apply();
    }
}
