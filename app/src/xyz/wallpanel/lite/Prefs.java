package xyz.wallpanel.lite;

import android.content.Context;
import android.content.SharedPreferences;

/** Single place for every SharedPreferences key used by the app. */
public final class Prefs {

    private static final String FILE = "wallpanel_lite";

    // Settings
    public static final String KEY_MOTION = "motion_enabled";
    public static final String KEY_SENSITIVITY = "sensitivity";
    public static final String KEY_TIMEOUT = "timeout_sec";
    public static final String KEY_EXIT_DELAY_SEC = "exit_delay_sec";
    public static final String KEY_TARGET_PACKAGE = "target_package";
    public static final String KEY_KEEP_ON = "keep_screen_on";
    public static final String KEY_PLACE_NAME = "place_name";
    public static final String KEY_PLACE_LAT = "place_lat";
    public static final String KEY_PLACE_LON = "place_lon";
    public static final String KEY_LANGUAGE = "language";
    public static final String KEY_SCREENSAVER_URL = "screensaver_url";
    public static final String KEY_SCREENSAVER_WEB_FULLSCREEN = "screensaver_web_fullscreen";

    // Weather cache
    public static final String KEY_W_PROVIDER = "w_provider";
    public static final String KEY_W_TEMP = "w_temp";
    public static final String KEY_W_FEELS = "w_feels";
    public static final String KEY_W_MAX = "w_max";
    public static final String KEY_W_MIN = "w_min";
    public static final String KEY_W_HUM = "w_hum";
    public static final String KEY_W_CODE = "w_code";
    public static final String KEY_W_TIME = "w_time";
    public static final String KEY_W_DAYS = "w_days";

    public static final String DEFAULT_PLACE_NAME = "Roma";
    public static final double DEFAULT_PLACE_LAT = 41.9028;
    public static final double DEFAULT_PLACE_LON = 12.4964;

    private Prefs() {
    }

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public static boolean isMotionEnabled(Context c) {
        return sp(c).getBoolean(KEY_MOTION, true);
    }

    public static int getSensitivity(Context c) {
        return clamp(sp(c).getInt(KEY_SENSITIVITY, 5), 1, 10);
    }

    public static int getTimeoutSec(Context c) {
        return clamp(sp(c).getInt(KEY_TIMEOUT, 60), 5, 3600);
    }

    public static int getExitDelaySec(Context c) {
        return clamp(sp(c).getInt(KEY_EXIT_DELAY_SEC, 0), 0, 3600);
    }

    public static String getTargetPackage(Context c) {
        String p = sp(c).getString(KEY_TARGET_PACKAGE, "");
        return p == null ? "" : p;
    }

    public static boolean isKeepScreenOn(Context c) {
        return sp(c).getBoolean(KEY_KEEP_ON, true);
    }

    public static String getPlaceName(Context c) {
        String n = sp(c).getString(KEY_PLACE_NAME, DEFAULT_PLACE_NAME);
        return (n == null || n.isEmpty()) ? DEFAULT_PLACE_NAME : n;
    }

    public static double getPlaceLat(Context c) {
        return sp(c).getFloat(KEY_PLACE_LAT, (float) DEFAULT_PLACE_LAT);
    }

    public static double getPlaceLon(Context c) {
        return sp(c).getFloat(KEY_PLACE_LON, (float) DEFAULT_PLACE_LON);
    }

    public static String getLanguage(Context c) {
        String language = sp(c).getString(KEY_LANGUAGE, "it");
        return "en".equals(language) ? "en" : "it";
    }

    public static void setLanguage(Context c, String language) {
        sp(c).edit().putString(KEY_LANGUAGE, "en".equals(language) ? "en" : "it").apply();
    }

    public static boolean isLanguageSet(Context c) {
        return sp(c).contains(KEY_LANGUAGE);
    }

    public static String getScreensaverUrl(Context c) {
        String url = sp(c).getString(KEY_SCREENSAVER_URL, "");
        return url == null ? "" : url.trim();
    }

    public static boolean isScreensaverWebFullscreen(Context c) {
        return sp(c).getBoolean(KEY_SCREENSAVER_WEB_FULLSCREEN, false);
    }
}
