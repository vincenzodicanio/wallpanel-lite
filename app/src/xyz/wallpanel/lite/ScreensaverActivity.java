package xyz.wallpanel.lite;

import android.annotation.TargetApi;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.MotionEvent;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Full-screen screensaver: big clock, date and weather.
 * Motion (or a tap) makes MotionService dismiss it and launch the configured app.
 */
public class ScreensaverActivity extends Activity {

    private static final long WEATHER_MIN_INTERVAL_MS = 30 * 60 * 1000L;
    private static final long WEATHER_STALE_MS = 30 * 60 * 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private View root;
    private LinearLayout content;
    private View topPanel;
    private WebView pageWebView;
    private TextView weatherCredit;
    private TextClock clock;
    private TextView dateText;
    private TextView locationText;
    private TextView weatherIcon;
    private TextView weatherTemp;
    private TextView weatherDesc;
    private TextView weatherRange;
    private TextView weatherUpdated;
    private View forecastRow;
    private final TextView[] forecastDay = new TextView[3];
    private final TextView[] forecastIcon = new TextView[3];
    private final TextView[] forecastTemp = new TextView[3];
    private final TextView[] forecastDesc = new TextView[3];

    private boolean refreshing;
    private Weather.WeatherData lastWeather;

    private final BroadcastReceiver dismissReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            finish();
        }
    };

    private final Runnable dateTicker = new Runnable() {
        @Override
        public void run() {
            updateDate();
            handler.postDelayed(this, 15000L);
        }
    };

    private final Runnable weatherTicker = new Runnable() {
        @Override
        public void run() {
            refreshWeather();
            handler.postDelayed(this, WEATHER_MIN_INTERVAL_MS);
        }
    };

    private final Handler tapHandler = new Handler(Looper.getMainLooper());

    private final Runnable delayedTapExit = new Runnable() {
        @Override
        public void run() {
            if (MotionService.running) {
                sendBroadcast(new Intent(MotionService.ACTION_SCREENSAVER_TAP)
                        .setPackage(getPackageName()));
            } else {
                finish();
            }
        }
    };

    private final Runnable driftRunnable = new Runnable() {
        @Override
        public void run() {
            if (content != null) {
                float max = 10f * getResources().getDisplayMetrics().density;
                float x = ((float) Math.random() * 2f - 1f) * max;
                float y = ((float) Math.random() * 2f - 1f) * max;
                content.animate().translationX(x).translationY(y).setDuration(1200L).start();
            }
            handler.postDelayed(this, 60000L);
        }
    };

    @SuppressWarnings("deprecation")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Language.applyToActivity(this);
        super.onCreate(savedInstanceState);
        setupWindow();

        setContentView(R.layout.activity_screensaver);
        root = findViewById(R.id.root);
        content = findViewById(R.id.content);
        topPanel = findViewById(R.id.topPanel);
        pageWebView = findViewById(R.id.pageWebView);
        weatherCredit = findViewById(R.id.weatherCredit);
        clock = findViewById(R.id.clockText);
        dateText = findViewById(R.id.dateText);
        locationText = findViewById(R.id.locationText);
        weatherIcon = findViewById(R.id.weatherIcon);
        weatherTemp = findViewById(R.id.weatherTemp);
        weatherDesc = findViewById(R.id.weatherDesc);
        weatherRange = findViewById(R.id.weatherRange);
        weatherUpdated = findViewById(R.id.weatherUpdated);
        forecastRow = findViewById(R.id.forecastRow);
        int[] dayIds = {R.id.forecastDay1, R.id.forecastDay2, R.id.forecastDay3};
        int[] iconIds = {R.id.forecastIcon1, R.id.forecastIcon2, R.id.forecastIcon3};
        int[] tempIds = {R.id.forecastTemp1, R.id.forecastTemp2, R.id.forecastTemp3};
        int[] descIds = {R.id.forecastDesc1, R.id.forecastDesc2, R.id.forecastDesc3};
        for (int i = 0; i < 3; i++) {
            forecastDay[i] = findViewById(dayIds[i]);
            forecastIcon[i] = findViewById(iconIds[i]);
            forecastTemp[i] = findViewById(tempIds[i]);
            forecastDesc[i] = findViewById(descIds[i]);
        }

        App.screensaverVisible = true;

        root.setOnClickListener(v -> requestTapExit());
        setupWebPage();

        root.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                updateClockSize());

        IntentFilter filter = new IntentFilter(MotionService.ACTION_DISMISS_SCREENSAVER);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(dismissReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(dismissReceiver, filter);
        }

        locationText.setText(Prefs.getPlaceName(this));
        updateDate();

        Weather.WeatherData cached = Weather.loadCached(this);
        if (cached != null) {
            lastWeather = cached;
            showWeather(cached, false);
        } else {
            showWeather(null, false);
        }
    }

    @SuppressWarnings("deprecation")
    private void setupWindow() {
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
    }

    @TargetApi(Build.VERSION_CODES.P)
    private void useCutoutShortEdges() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(lp);
    }

    @TargetApi(Build.VERSION_CODES.R)
    private void hideBarsR() {
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        WindowInsetsController c = w.getInsetsController();
        if (c != null) {
            c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @SuppressWarnings("deprecation")
    private void hideBarsLegacy() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void enterImmersive() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            hideBarsR();
        } else {
            hideBarsLegacy();
        }
    }

    private void requestTapExit() {
        tapHandler.removeCallbacks(delayedTapExit);
        if (!Prefs.getScreensaverUrl(this).isEmpty()) {
            tapHandler.postDelayed(delayedTapExit, 2000L);
        } else {
            delayedTapExit.run();
        }
    }

    private void setupWebPage() {
        final String url = Prefs.getScreensaverUrl(this);
        if (url.isEmpty()) return;

        android.view.ViewParent oldParent = pageWebView.getParent();
        if (oldParent instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) oldParent).removeView(pageWebView);
        }

        if (Prefs.isScreensaverWebFullscreen(this)) {
            content.setVisibility(View.GONE);

            FrameLayout.LayoutParams fullParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT);
            ((android.view.ViewGroup) root).addView(pageWebView, fullParams);
            pageWebView.setVisibility(View.VISIBLE);
        } else {
            content.setVisibility(View.VISIBLE);
            LinearLayout.LayoutParams topParams = (LinearLayout.LayoutParams) topPanel.getLayoutParams();
            topParams.height = LinearLayout.LayoutParams.WRAP_CONTENT;
            topParams.weight = 0f;
            topPanel.setLayoutParams(topParams);

            LinearLayout.LayoutParams webParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            webParams.topMargin = Math.round(12f * getResources().getDisplayMetrics().density);
            content.addView(pageWebView, 1, webParams);
            pageWebView.setVisibility(View.VISIBLE);
            forecastRow.setVisibility(View.GONE);
            weatherUpdated.setVisibility(View.GONE);
        }

        WebSettings settings = pageWebView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        pageWebView.setBackgroundColor(android.graphics.Color.WHITE);
        pageWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !isHttpsPage(request.getUrl().toString());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String nextUrl) {
                return !isHttpsPage(nextUrl);
            }
        });

        final float tapSlop = 32f * getResources().getDisplayMetrics().density;
        final float[] down = new float[2];
        final long[] downAt = new long[1];
        pageWebView.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                down[0] = event.getX();
                down[1] = event.getY();
                downAt[0] = System.currentTimeMillis();
            } else if (event.getAction() == MotionEvent.ACTION_UP) {
                float dx = event.getX() - down[0];
                float dy = event.getY() - down[1];
                if (System.currentTimeMillis() - downAt[0] < 600L
                        && dx * dx + dy * dy < tapSlop * tapSlop) {
                    requestTapExit();
                    return true;
                }
            }
            return false;
        });
        pageWebView.loadUrl(url);
    }

    private boolean isHttpsPage(String value) {
        try {
            android.net.Uri uri = android.net.Uri.parse(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        } catch (Exception e) {
            return false;
        }
    }

    private void updateClockSize() {
        if (root == null || clock == null) return;
        int w = root.getWidth();
        int h = root.getHeight();
        if (w <= 0 || h <= 0) return;
        float px = Math.min(w / 5.8f, h / 5.6f);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
    }

    private void updateDate() {
        Locale locale = Language.isEnglish(this) ? Locale.ENGLISH : Locale.ITALIAN;
        SimpleDateFormat f = new SimpleDateFormat("EEEE d MMMM yyyy", locale);
        String s = f.format(new Date());
        if (s.length() > 0) {
            s = Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }
        dateText.setText(s);
    }

    private void showWeather(Weather.WeatherData d, boolean fromNetwork) {
        if (d == null) {
            weatherIcon.setText("⛅");
            weatherTemp.setText("--°");
            weatherDesc.setText(getString(R.string.scr_weather_unavailable));
            weatherRange.setText("");
            weatherUpdated.setText("");
            showForecast(null);
            return;
        }
        lastWeather = d;
        weatherIcon.setText(Weather.conditionEmoji(d.code));
        weatherTemp.setText(Math.round(d.temp) + "°");
        weatherDesc.setText(Weather.conditionText(this, d.code));
        weatherRange.setText(getString(R.string.scr_range_format,
                Math.round(d.min), Math.round(d.max), Math.round(d.feels)));
        Locale locale = Language.isEnglish(this) ? Locale.ENGLISH : Locale.ITALIAN;
        String time = new SimpleDateFormat("HH:mm", locale).format(new Date(d.fetchedAt));
        weatherUpdated.setText(getString(fromNetwork ? R.string.scr_updated_at : R.string.scr_last_update, time));
        showForecast(d.days);
    }

    /** Shows the next three days below the clock/weather row (tomorrow + 2 days). */
    private void showForecast(List<Weather.DayForecast> days) {
        if (forecastRow == null) return;
        if (!Prefs.getScreensaverUrl(this).isEmpty()) {
            forecastRow.setVisibility(View.GONE);
            return;
        }
        if (days == null || days.isEmpty()) {
            forecastRow.setVisibility(View.GONE);
            return;
        }
        forecastRow.setVisibility(View.VISIBLE);
        SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        Locale locale = Language.isEnglish(this) ? Locale.ENGLISH : Locale.ITALIAN;
        SimpleDateFormat weekday = new SimpleDateFormat("EEE d", locale);
        for (int i = 0; i < 3; i++) {
            View col = (View) forecastDay[i].getParent();
            if (i >= days.size()) {
                col.setVisibility(View.GONE);
                continue;
            }
            col.setVisibility(View.VISIBLE);
            Weather.DayForecast f = days.get(i);
            String label;
            if (i == 0) {
                label = getString(R.string.scr_tomorrow);
            } else {
                label = "";
                try {
                    if (f.date != null && !f.date.isEmpty()) {
                        label = weekday.format(parser.parse(f.date));
                    }
                } catch (Exception ignored) {
                }
                if (label.isEmpty()) label = f.date == null ? "" : f.date;
                if (!label.isEmpty()) {
                    label = Character.toUpperCase(label.charAt(0)) + label.substring(1);
                }
            }
            forecastDay[i].setText(label);
            forecastIcon[i].setText(Weather.conditionEmoji(f.code));
            forecastTemp[i].setText(Math.round(f.max) + "° / " + Math.round(f.min) + "°");
            String desc = Weather.conditionText(this, f.code);
            if (f.precipMm >= 0.1f) {
                desc += " · " + String.format(Locale.ITALIAN, "%.1f mm", f.precipMm);
            }
            forecastDesc[i].setText(desc);
        }
    }

    private void refreshWeather() {
        if (refreshing) return;
        refreshing = true;
        Weather.fetch(this, Prefs.getPlaceLat(this), Prefs.getPlaceLon(this), data -> {
            refreshing = false;
            if (isFinishing() || isDestroyed()) return;
            if (data != null) {
                showWeather(data, true);
            } else if (lastWeather == null) {
                showWeather(null, false);
            } else {
                Locale locale = Language.isEnglish(this) ? Locale.ENGLISH : Locale.ITALIAN;
                String time = new SimpleDateFormat("HH:mm", locale).format(new Date(lastWeather.fetchedAt));
                weatherUpdated.setText(getString(R.string.scr_unreachable, time));
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        App.screensaverVisible = true;
        Diag.log(this, "Screensaver mostrato");
        enterImmersive();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) useCutoutShortEdges();
        locationText.setText(Prefs.getPlaceName(this));
        updateDate();
        updateClockSize();

        handler.removeCallbacks(dateTicker);
        handler.removeCallbacks(weatherTicker);
        handler.removeCallbacks(driftRunnable);
        handler.post(dateTicker);
        handler.postDelayed(weatherTicker, WEATHER_MIN_INTERVAL_MS);
        handler.postDelayed(driftRunnable, 60000L);

        Weather.WeatherData cached = Weather.loadCached(this);
        if (cached != null) {
            lastWeather = cached;
            showWeather(cached, false);
        }
        long age = cached == null ? Long.MAX_VALUE : System.currentTimeMillis() - cached.fetchedAt;
        if (age > WEATHER_STALE_MS) {
            refreshWeather();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        App.screensaverVisible = false;
        handler.removeCallbacks(dateTicker);
        handler.removeCallbacks(weatherTicker);
        handler.removeCallbacks(driftRunnable);
        tapHandler.removeCallbacks(delayedTapExit);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterImmersive();
    }

    @Override
    protected void onDestroy() {
        App.screensaverVisible = false;
        Diag.log(this, "Screensaver chiuso");
        handler.removeCallbacksAndMessages(null);
        tapHandler.removeCallbacks(delayedTapExit);
        try {
            unregisterReceiver(dismissReceiver);
        } catch (Exception ignored) {
        }
        sendBroadcast(new Intent(MotionService.ACTION_SCREENSAVER_CLOSED)
                .setPackage(getPackageName()));
        super.onDestroy();
    }
}
