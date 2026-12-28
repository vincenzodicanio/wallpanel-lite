package xyz.wallpanel.lite;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.annotation.TargetApi;

public class App extends Application {

    public static final String CHANNEL_ID = "wallpanel_lite_service";

    /** True while ScreensaverActivity is on screen (also when the display is off on top of it). */
    public static volatile boolean screensaverVisible = false;

    /** True while MainActivity is resumed (used to suppress the idle screensaver in settings). */
    public static volatile boolean mainActivityVisible = false;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel(this);
    }

    public static void createNotificationChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            createChannelO(context);
        }
    }

    @TargetApi(Build.VERSION_CODES.O)
    private static void createChannelO(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel),
                NotificationManager.IMPORTANCE_LOW);
        ch.setDescription(context.getString(R.string.notif_text));
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }
}
