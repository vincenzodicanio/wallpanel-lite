package xyz.wallpanel.lite;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {

    private static final int REQ_CAMERA = 101;
    private static final int REQ_NOTIF = 102;

    private static final String PAYPAL_URL = "https://paypal.me/vincenzodicanio";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;

    private TextView statusText;
    private Button btnStart;
    private Button btnStop;
    private Button btnPreview;
    private Switch motionSwitch;
    private Switch keepOnSwitch;
    private TextView sensLabel;
    private SeekBar sensSeek;
    private EditText timeoutEdit;
    private EditText exitDelayEdit;
    private EditText screensaverUrlEdit;
    private Switch screensaverWebFullscreenSwitch;
    private Spinner appSpinner;
    private EditText cityInput;
    private Button btnFindCity;
    private TextView locationText;
    private TextView permCameraStatus;
    private Button btnCamera;
    private TextView permOverlayStatus;
    private Button btnOverlay;
    private TextView permNotifStatus;
    private Button btnNotif;
    private TextView permBatteryStatus;
    private Button btnBattery;
    private Button btnSave;
    private TextView tvPaypal;
    private TextView diagText;
    private Button btnLanguageItalian;
    private Button btnLanguageEnglish;

    private final List<String> appLabels = new ArrayList<>();
    private final List<String> appPackages = new ArrayList<>();

    private boolean pendingStart = false;
    private boolean pendingAfterOverlay = false;
    private boolean resolvingCity = false;

    private final Runnable diagRefresh = new Runnable() {
        @Override
        public void run() {
            if (diagText != null) {
                String s = Diag.read(MainActivity.this);
                diagText.setText(s.isEmpty() ? "(nessun evento)" : s);
            }
            mainHandler.postDelayed(this, 1000L);
        }
    };

    private static class AppEntry {
        final String label;
        final String pkg;

        AppEntry(String label, String pkg) {
            this.label = label;
            this.pkg = pkg;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Language.applyToActivity(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = Prefs.sp(this);

        statusText = findViewById(R.id.statusText);
        btnStart = findViewById(R.id.btnStart);
        btnStop = findViewById(R.id.btnStop);
        btnPreview = findViewById(R.id.btnPreview);
        motionSwitch = findViewById(R.id.motionSwitch);
        keepOnSwitch = findViewById(R.id.keepOnSwitch);
        sensLabel = findViewById(R.id.sensLabel);
        sensSeek = findViewById(R.id.sensSeek);
        timeoutEdit = findViewById(R.id.timeoutEdit);
        exitDelayEdit = findViewById(R.id.exitDelayEdit);
        screensaverUrlEdit = findViewById(R.id.screensaverUrlEdit);
        screensaverWebFullscreenSwitch = findViewById(R.id.screensaverWebFullscreenSwitch);
        appSpinner = findViewById(R.id.appSpinner);
        cityInput = findViewById(R.id.cityInput);
        btnFindCity = findViewById(R.id.btnFindCity);
        locationText = findViewById(R.id.locationText);
        permCameraStatus = findViewById(R.id.permCameraStatus);
        btnCamera = findViewById(R.id.btnCamera);
        permOverlayStatus = findViewById(R.id.permOverlayStatus);
        btnOverlay = findViewById(R.id.btnOverlay);
        permNotifStatus = findViewById(R.id.permNotifStatus);
        btnNotif = findViewById(R.id.btnNotif);
        permBatteryStatus = findViewById(R.id.permBatteryStatus);
        btnBattery = findViewById(R.id.btnBattery);
        btnSave = findViewById(R.id.btnSave);
        tvPaypal = findViewById(R.id.tvPaypal);
        diagText = findViewById(R.id.diagText);
        btnLanguageItalian = findViewById(R.id.btnLanguageItalian);
        btnLanguageEnglish = findViewById(R.id.btnLanguageEnglish);

        // Initial values from saved settings.
        motionSwitch.setChecked(Prefs.isMotionEnabled(this));
        keepOnSwitch.setChecked(Prefs.isKeepScreenOn(this));
        int sens = Prefs.getSensitivity(this);
        sensSeek.setProgress(sens - 1);
        updateSensitivityLabel(sens);
        timeoutEdit.setText(String.valueOf(Prefs.getTimeoutSec(this)));
        exitDelayEdit.setText(String.valueOf(Prefs.getExitDelaySec(this)));
        screensaverUrlEdit.setText(Prefs.getScreensaverUrl(this));
        screensaverWebFullscreenSwitch.setChecked(Prefs.isScreensaverWebFullscreen(this));
        screensaverWebFullscreenSwitch.setEnabled(!Prefs.getScreensaverUrl(this).isEmpty());
        cityInput.setText(Prefs.getPlaceName(this));
        locationText.setText(getString(R.string.location_prefix, Prefs.getPlaceName(this)));

        // Temporary adapter so the spinner is never null before the app list loads.
        appLabels.add(getString(R.string.app_none));
        appPackages.add("");
        ArrayAdapter<String> initialAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, appLabels);
        initialAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        appSpinner.setAdapter(initialAdapter);

        screensaverUrlEdit.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                screensaverWebFullscreenSwitch.setEnabled(s.toString().trim().length() > 0);
                if (s.toString().trim().isEmpty()) {
                    screensaverWebFullscreenSwitch.setChecked(false);
                }
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {}
        });

        sensSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                updateSensitivityLabel(progress + 1);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        btnSave.setOnClickListener(v -> doSaveThen(() ->
                Toast.makeText(this, getString(R.string.toast_settings_saved), Toast.LENGTH_SHORT).show()));

        btnStart.setOnClickListener(v -> doSaveThen(this::proceedStart));

        btnStop.setOnClickListener(v -> {
            stopService(new Intent(this, MotionService.class));
            mainHandler.postDelayed(this::refreshStatus, 300);
        });

        btnPreview.setOnClickListener(v ->
                startActivity(new Intent(this, ScreensaverActivity.class)));

        btnFindCity.setOnClickListener(v -> searchCityOnly());

        btnCamera.setOnClickListener(v -> {
            if (!hasCameraPermission()) {
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            } else {
                Toast.makeText(this, "Permesso fotocamera già concesso", Toast.LENGTH_SHORT).show();
            }
        });

        btnOverlay.setOnClickListener(v -> openOverlaySettings());

        btnNotif.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 33 && !hasNotificationPermission()) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            } else {
                openNotificationSettings();
            }
        });

        btnBattery.setOnClickListener(v -> openBatterySettings());

        tvPaypal.setOnClickListener(v -> openPayPal());

        btnLanguageItalian.setOnClickListener(v -> setLanguage("it"));
        btnLanguageEnglish.setOnClickListener(v -> setLanguage("en"));
        updateLanguageButtons();

        setupEdgeToEdge();
        loadApps();
    }

    /** Android 15+ forces edge-to-edge for apps targeting SDK 35+: pad content by system bars/IME. */
    private void setupEdgeToEdge() {
        if (Build.VERSION.SDK_INT < 30) return;
        setupEdgeToEdgeR();
    }

    @android.annotation.TargetApi(30)
    private void setupEdgeToEdgeR() {
        getWindow().setDecorFitsSystemWindows(false);
        final View scroll = findViewById(R.id.mainScroll);
        final int baseL = scroll.getPaddingLeft();
        final int baseT = scroll.getPaddingTop();
        final int baseR = scroll.getPaddingRight();
        final int baseB = scroll.getPaddingBottom();
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars()
                            | android.view.WindowInsets.Type.displayCutout()
                            | android.view.WindowInsets.Type.ime());
            v.setPadding(baseL + bars.left, baseT + bars.top, baseR + bars.right, baseB + bars.bottom);
            return insets;
        });
    }

    private void updateSensitivityLabel(int sens) {
        int s = Prefs.clamp(sens, 1, 10);
        String level = s <= 3 ? "bassa" : (s <= 7 ? "media" : "alta");
        sensLabel.setText("Sensibilità: " + s + "/10 (" + level + ")");
    }

    @Override
    protected void onStart() {
        super.onStart();
        App.mainActivityVisible = true;
        if (MotionService.running) {
            sendBroadcast(new Intent(MotionService.ACTION_ACTIVITY_FOREGROUND)
                    .setPackage(getPackageName()));
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        App.mainActivityVisible = false;
        if (MotionService.running) {
            sendBroadcast(new Intent(MotionService.ACTION_ACTIVITY_BACKGROUND)
                    .setPackage(getPackageName()));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        refreshPermissionRows();
        mainHandler.removeCallbacks(diagRefresh);
        mainHandler.post(diagRefresh);
        if (pendingAfterOverlay) {
            pendingAfterOverlay = false;
            if (Settings.canDrawOverlays(this)) {
                proceedStart();
            } else {
                Toast.makeText(this,
                        "Senza «Visualizza sopra altre app» lo screensaver non può apparire sopra l'app aperta",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        mainHandler.removeCallbacks(diagRefresh);
    }

    private void refreshStatus() {
        boolean on = MotionService.running;
        if (on && !Settings.canDrawOverlays(this)) {
            statusText.setText("Servizio attivo · manca il permesso «Visualizza sopra altre app»");
            statusText.setTextColor(getResources().getColor(R.color.danger, getTheme()));
        } else if (on) {
            String mode = Prefs.isMotionEnabled(this)
                    ? "rilevamento movimento in corso"
                    : "rilevamento movimento disattivato";
            statusText.setText("Servizio attivo · " + mode);
            statusText.setTextColor(getResources().getColor(R.color.ok, getTheme()));
        } else {
            statusText.setText(getString(R.string.main_status_inactive));
            statusText.setTextColor(getResources().getColor(R.color.text_dim, getTheme()));
        }
        btnStart.setEnabled(!on);
        btnStart.setAlpha(on ? 0.5f : 1f);
        btnStop.setEnabled(on);
        btnStop.setAlpha(on ? 1f : 0.5f);
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return true;
        return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    private void refreshPermissionRows() {
        boolean cam = hasCameraPermission();
        setPermRow(permCameraStatus, btnCamera, "Fotocamera", cam, "concessa", "da concedere");
        btnCamera.setEnabled(!cam);
        btnCamera.setText(cam ? "Concesso" : "Concedi");

        boolean overlay = Settings.canDrawOverlays(this);
        setPermRow(permOverlayStatus, btnOverlay, "Visualizza sopra altre app", overlay, "concesso", "da concedere");
        btnOverlay.setText("Apri");

        boolean notif = hasNotificationPermission();
        setPermRow(permNotifStatus, btnNotif, "Notifiche", notif, "concesse", "da concedere");
        if (Build.VERSION.SDK_INT < 33 || notif) {
            btnNotif.setEnabled(false);
            btnNotif.setText("Concesso");
        } else {
            btnNotif.setEnabled(true);
            btnNotif.setText("Concedi");
        }

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean batteryOk = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        setPermRow(permBatteryStatus, btnBattery, "Ottimizzazione batteria", batteryOk,
                "disattivata", "attiva");
        btnBattery.setText("Apri");
    }

    private void setPermRow(TextView tv, Button btn, String label, boolean ok,
                            String okText, String badText) {
        tv.setText(label + ": " + (ok ? okText : badText));
        tv.setTextColor(getResources().getColor(ok ? R.color.ok : R.color.danger, getTheme()));
    }

    // ------------------------------------------------------------------------------------
    // Save / start / permissions
    // ------------------------------------------------------------------------------------

    private void doSaveThen(Runnable after) {
        if (resolvingCity) return;

        int timeout;
        try {
            timeout = Integer.parseInt(timeoutEdit.getText().toString().trim());
        } catch (Exception e) {
            timeout = -1;
        }
        if (timeout < 5 || timeout > 3600) {
            int saved = Prefs.getTimeoutSec(this);
            timeoutEdit.setText(String.valueOf(saved));
            Toast.makeText(this,
                    "Timeout non valido: inserisci un valore tra 5 e 3600 secondi. Uso " + saved + "s.",
                    Toast.LENGTH_LONG).show();
            timeout = saved;
        }

        final int timeoutSec = timeout;

        int exitDelay;
        try {
            exitDelay = Integer.parseInt(exitDelayEdit.getText().toString().trim());
        } catch (Exception e) {
            exitDelay = -1;
        }
        if (exitDelay < 0 || exitDelay > 3600) {
            exitDelay = Prefs.getExitDelaySec(this);
            exitDelayEdit.setText(String.valueOf(exitDelay));
            Toast.makeText(this,
                    "Ritardo non valido: inserisci un valore tra 0 e 3600 secondi. Uso " + exitDelay + "s.",
                    Toast.LENGTH_LONG).show();
        }
        final int exitDelaySec = exitDelay;
        final String screensaverUrl = screensaverUrlEdit.getText().toString().trim();
        final boolean screensaverWebFullscreen = screensaverUrl.isEmpty()
                ? false : screensaverWebFullscreenSwitch.isChecked();
        if (!screensaverUrl.isEmpty()) {
            Uri pageUri = Uri.parse(screensaverUrl);
            if (!"https".equalsIgnoreCase(pageUri.getScheme())
                    || pageUri.getHost() == null || pageUri.getHost().isEmpty()) {
                screensaverUrlEdit.setError(getString(R.string.screensaver_url_invalid));
                screensaverUrlEdit.requestFocus();
                return;
            }
        }
        screensaverUrlEdit.setError(null);

        final boolean motion = motionSwitch.isChecked();
        final int sens = sensSeek.getProgress() + 1;
        final boolean keepOn = keepOnSwitch.isChecked();
        int pos = appSpinner.getSelectedItemPosition();
        final String targetPkg = (pos >= 0 && pos < appPackages.size())
                ? appPackages.get(pos) : Prefs.getTargetPackage(this);

        final String city = cityInput.getText().toString().trim();
        final String savedPlace = Prefs.getPlaceName(this);

        if (!city.isEmpty() && !city.equalsIgnoreCase(savedPlace)) {
            resolvingCity = true;
            btnSave.setEnabled(false);
            btnStart.setEnabled(false);
            Toast.makeText(this, "Ricerca località…", Toast.LENGTH_SHORT).show();
            Weather.searchPlace(this, city, place -> {
                resolvingCity = false;
                btnSave.setEnabled(true);
                btnStart.setEnabled(!MotionService.running);
                if (place != null) {
                    applyPlace(place);
                } else {
                    Toast.makeText(getApplicationContext(),
                            "Località \"" + city + "\" non trovata: mantengo " + savedPlace,
                            Toast.LENGTH_LONG).show();
                }
                saveSettings(motion, sens, timeoutSec, exitDelaySec, screensaverUrl,
                        screensaverWebFullscreen, keepOn, targetPkg);
                if (after != null) after.run();
            });
        } else {
            saveSettings(motion, sens, timeoutSec, exitDelaySec, screensaverUrl,
                    screensaverWebFullscreen, keepOn, targetPkg);
            if (after != null) after.run();
        }
    }

    private void saveSettings(boolean motion, int sens, int timeoutSec, int exitDelaySec,
                              String screensaverUrl, boolean screensaverWebFullscreen,
                              boolean keepOn, String targetPkg) {
        prefs.edit()
                .putBoolean(Prefs.KEY_MOTION, motion)
                .putInt(Prefs.KEY_SENSITIVITY, Prefs.clamp(sens, 1, 10))
                .putInt(Prefs.KEY_TIMEOUT, Prefs.clamp(timeoutSec, 5, 3600))
                .putInt(Prefs.KEY_EXIT_DELAY_SEC, Prefs.clamp(exitDelaySec, 0, 3600))
                .putString(Prefs.KEY_SCREENSAVER_URL, screensaverUrl == null ? "" : screensaverUrl)
                .putBoolean(Prefs.KEY_SCREENSAVER_WEB_FULLSCREEN, screensaverWebFullscreen)
                .putBoolean(Prefs.KEY_KEEP_ON, keepOn)
                .putString(Prefs.KEY_TARGET_PACKAGE, targetPkg == null ? "" : targetPkg)
                .apply();
        if (MotionService.running) {
            sendBroadcast(new Intent(MotionService.ACTION_RELOAD)
                    .setPackage(getPackageName()));
        }
        refreshStatus();
    }

    private void applyPlace(Weather.Place place) {
        prefs.edit()
                .putString(Prefs.KEY_PLACE_NAME, place.name)
                .putFloat(Prefs.KEY_PLACE_LAT, (float) place.lat)
                .putFloat(Prefs.KEY_PLACE_LON, (float) place.lon)
                .apply();
        Weather.clearCache(this);
        cityInput.setText(place.name);
        locationText.setText("Località: " + place.name);
        Toast.makeText(this, "Località impostata: " + place.name, Toast.LENGTH_SHORT).show();
    }

    private void searchCityOnly() {
        if (resolvingCity) return;
        final String city = cityInput.getText().toString().trim();
        if (city.isEmpty()) {
            Toast.makeText(this, "Inserisci il nome di una città", Toast.LENGTH_SHORT).show();
            return;
        }
        resolvingCity = true;
        btnFindCity.setEnabled(false);
        Toast.makeText(this, "Ricerca località…", Toast.LENGTH_SHORT).show();
        Weather.searchPlace(this, city, place -> {
            resolvingCity = false;
            btnFindCity.setEnabled(true);
            if (isFinishing() || isDestroyed()) return;
            if (place != null) {
                applyPlace(place);
            } else {
                Toast.makeText(this, "Località non trovata: " + city, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void proceedStart() {
        if (!hasCameraPermission()) {
            pendingStart = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        if (!hasNotificationPermission()) {
            pendingStart = true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            pendingStart = false;
            pendingAfterOverlay = true;
            Toast.makeText(this,
                    "Concedi «Visualizza sopra altre app»: serve per mostrare lo screensaver mentre è aperta un'altra app",
                    Toast.LENGTH_LONG).show();
            openOverlaySettings();
            return;
        }
        startMotionService();
    }

    private void startMotionService() {
        pendingStart = false;
        Diag.log(this, "Avvio servizio richiesto");
        Intent i = new Intent(this, MotionService.class)
                .setAction(MotionService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            mainHandler.postDelayed(this::refreshStatus, 400);
            mainHandler.postDelayed(this::refreshStatus, 1200);
        } catch (Exception e) {
            Toast.makeText(this, "Impossibile avviare il servizio: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        refreshPermissionRows();
        if (requestCode == REQ_CAMERA) {
            if (granted) {
                if (pendingStart) proceedStart();
            } else {
                pendingStart = false;
                Toast.makeText(this, "Permesso fotocamera necessario per il rilevamento movimento",
                        Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_NOTIF) {
            if (pendingStart) {
                pendingStart = false;
                if (!Settings.canDrawOverlays(this)) {
                    pendingAfterOverlay = true;
                    Toast.makeText(this,
                            "Concedi «Visualizza sopra altre app»: serve per mostrare lo screensaver mentre è aperta un'altra app",
                            Toast.LENGTH_LONG).show();
                    openOverlaySettings();
                } else {
                    startMotionService();
                }
            }
        }
    }

    private void setLanguage(String language) {
        if (language.equals(Prefs.getLanguage(this))) {
            updateLanguageButtons();
            return;
        }
        Prefs.setLanguage(this, language);
        recreate();
    }

    private void updateLanguageButtons() {
        boolean english = Language.isEnglish(this);
        btnLanguageItalian.setAlpha(english ? 0.65f : 1f);
        btnLanguageEnglish.setAlpha(english ? 1f : 0.65f);
    }

    private void openPayPal() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(PAYPAL_URL)));
        } catch (Exception e) {
            Toast.makeText(this, "Nessun browser disponibile per aprire PayPal",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            } catch (Exception ignored) {
            }
        }
    }

    private void openBatterySettings() {
        // Open the system list instead of requesting the restricted
        // REQUEST_IGNORE_BATTERY_OPTIMIZATIONS permission.
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            Toast.makeText(this, "Seleziona WallPanel Lite → «Non ottimizzare»", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
            }
        }
    }

    private void openNotificationSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                startActivity(i);
            } else {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            }
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------------------------
    // Installed launchable apps
    // ------------------------------------------------------------------------------------

    private void loadApps() {
        new Thread(() -> {
            List<AppEntry> entries = new ArrayList<>();
            try {
                Intent main = new Intent(Intent.ACTION_MAIN);
                main.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> ris = getPackageManager().queryIntentActivities(main, 0);
                String self = getPackageName();
                Set<String> seen = new HashSet<>();
                for (ResolveInfo ri : ris) {
                    if (ri == null || ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (pkg == null || pkg.equals(self) || !seen.add(pkg)) continue;
                    CharSequence cs = ri.loadLabel(getPackageManager());
                    String label = cs == null ? pkg : cs.toString().trim();
                    if (label.isEmpty()) label = pkg;
                    entries.add(new AppEntry(label, pkg));
                }
            } catch (Exception ignored) {
            }
            Collections.sort(entries, (a, b) -> a.label.compareToIgnoreCase(b.label));
            final List<AppEntry> result = entries;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                populateApps(result);
            });
        }, "app-list").start();
    }

    private void populateApps(List<AppEntry> entries) {
        appLabels.clear();
        appPackages.clear();
        appLabels.add(getString(R.string.app_none));
        appPackages.add("");
        for (AppEntry e : entries) {
            appLabels.add(e.label);
            appPackages.add(e.pkg);
        }
        String saved = Prefs.getTargetPackage(this);
        int selection = 0;
        if (!saved.isEmpty()) {
            for (int i = 1; i < appPackages.size(); i++) {
                if (saved.equals(appPackages.get(i))) {
                    selection = i;
                    break;
                }
            }
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, appLabels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        appSpinner.setAdapter(adapter);
        appSpinner.setSelection(selection, false);
    }
}
