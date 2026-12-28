package xyz.wallpanel.lite;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.content.res.Resources;

import java.util.Locale;

/** Centralized Italian/English locale handling. */
public final class Language {

    private Language() {}

    public static Context wrap(Context context) {
        String language = Prefs.getLanguage(context);
        Locale locale = new Locale(language);
        Locale.setDefault(locale);
        Resources resources = context.getResources();
        Configuration config = new Configuration(resources.getConfiguration());
        config.setLocale(locale);
        return context.createConfigurationContext(config);
    }

    public static void applyToActivity(Activity activity) {
        String language = Prefs.getLanguage(activity);
        Locale locale = new Locale(language);
        Locale.setDefault(locale);
        Resources resources = activity.getResources();
        Configuration config = new Configuration(resources.getConfiguration());
        config.setLocale(locale);
        resources.updateConfiguration(config, resources.getDisplayMetrics());
    }

    public static boolean isEnglish(Context context) {
        return "en".equals(Prefs.getLanguage(context));
    }
}
