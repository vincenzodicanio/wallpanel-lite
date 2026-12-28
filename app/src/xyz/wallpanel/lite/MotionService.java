package xyz.wallpanel.lite;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.Collections;

/**
 * Foreground service that:
 *  - watches the front camera at low resolution and detects motion (pure Camera2, no deps);
 *  - wakes the screen and launches the configured app when motion is detected while the
 *    screen is off or the screensaver is showing;
 *  - after the configured idle timeout shows the full-screen screensaver;
 *  - optionally keeps the screen on while interactive (until the user presses power).
 */
public class MotionService extends Service {

    private static final String TAG = "MotionService";

    public static final String ACTION_START = "xyz.wallpanel.lite.action.START";
    public static final String ACTION_STOP = "xyz.wallpanel.lite.action.STOP";
    public static final String ACTION_RELOAD = "xyz.wallpanel.lite.action.RELOAD";
    public static final String ACTION_DISMISS_SCREENSAVER = "xyz.wallpanel.lite.action.DISMISS_SCREENSAVER";
    public static final String ACTION_SCREENSAVER_TAP = "xyz.wallpanel.lite.action.SCREENSAVER_TAP";
    public static final String ACTION_SCREENSAVER_CLOSED = "xyz.wallpanel.lite.action.SCREENSAVER_CLOSED";
    public static final String ACTION_ACTIVITY_FOREGROUND = "xyz.wallpanel.lite.action.ACTIVITY_FOREGROUND";
    public static final String ACTION_ACTIVITY_BACKGROUND = "xyz.wallpanel.lite.action.ACTIVITY_BACKGROUND";

    public static volatile boolean running = false;

    private static final int NOTIF_ID = 42;
    private static final long MOTION_COOLDOWN_MS = 2500L;
    private static final int MOTION_HITS_REQUIRED = 2;
    private static final int FRAME_SKIP = 3;
    private static final int SETTLE_FRAMES = 10;
    private static final long CAMERA_RETRY_MS = 3000L;
    private static final long WAKE_LOCK_TIMEOUT_MS = 5000L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private PowerManager pm;
    private PowerManager.WakeLock keepOnLock;
    private PowerManager.WakeLock wakeLock;

    private boolean motionEnabled = true;
    private int sensitivity = 5;
    private boolean keepOnEnabled = true;

    // Camera2
    private CameraManager cameraManager;
    private HandlerThread cameraThread;
    private Handler cameraHandler;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private ImageReader imageReader;
    private String cameraId;
    private int cameraWidth = 320;
    private int cameraHeight = 240;
    private boolean cameraWanted;
    private boolean cameraOpening;
    private int frameCount;
    private int motionStreak;
    private long lastCameraHitAt;
    private long idleDeadline; // elapsedRealtime deadline of the screensaver timer (0 = not scheduled)
    private long lastShowAttemptAt;
    private boolean motionLogDone;
    private final MotionDetector detector = new MotionDetector();

    /** Re-arms the screensaver timer if it ever got lost (e.g. a missed broadcast). */
    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            if (running && pm != null && pm.isInteractive()
                    && !App.mainActivityVisible && !App.screensaverVisible
                    && idleDeadline == 0L
                    && SystemClock.elapsedRealtime() - lastShowAttemptAt > 3000L) {
                Diag.log(MotionService.this, "Watchdog: riarmo timer screensaver");
                resetIdleTimer();
            }
            mainHandler.postDelayed(this, 3000L);
        }
    };

    private final Runnable idleRunnable = new Runnable() {
        @Override
        public void run() {
            idleDeadline = 0;
            if (!running || App.mainActivityVisible || App.screensaverVisible || !pm.isInteractive()) return;
            showScreensaver();
        }
    };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;
            switch (action) {
                case Intent.ACTION_SCREEN_OFF:
                    releaseKeepOn();
                    mainHandler.removeCallbacks(idleRunnable);
                    idleDeadline = 0;
                    Diag.log(MotionService.this, "Schermo spento");
                    break;
                case Intent.ACTION_SCREEN_ON:
                    acquireKeepOn();
                    Diag.log(MotionService.this, "Schermo acceso");
                    resetIdleTimer();
                    break;
                case ACTION_RELOAD:
                    reloadConfig();
                    break;
                case ACTION_SCREENSAVER_TAP:
                    Diag.log(MotionService.this, "Tocco sullo screensaver: uscita immediata");
                    exitScreensaverImmediately();
                    break;
                case ACTION_SCREENSAVER_CLOSED:
                    if (idleDeadline == 0L) resetIdleTimer();
                    break;
                case ACTION_ACTIVITY_FOREGROUND:
                    mainHandler.removeCallbacks(idleRunnable);
                    idleDeadline = 0;
                    break;
                case ACTION_ACTIVITY_BACKGROUND:
                    Diag.log(MotionService.this, "Impostazioni chiuse → avvio timer");
                    resetIdleTimer();
                    break;
                default:
                    break;
            }
        }
    };

    // ------------------------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        pm = (PowerManager) getSystemService(POWER_SERVICE);
        cameraManager = (CameraManager) getSystemService(CAMERA_SERVICE);

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(ACTION_RELOAD);
        filter.addAction(ACTION_SCREENSAVER_TAP);
        filter.addAction(ACTION_SCREENSAVER_CLOSED);
        filter.addAction(ACTION_ACTIVITY_FOREGROUND);
        filter.addAction(ACTION_ACTIVITY_BACKGROUND);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            startForegroundCompat();
        } catch (Exception e) {
            Log.w(TAG, "startForeground not allowed", e);
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        Diag.log(this, "Servizio avviato");
        mainHandler.removeCallbacks(watchdog);
        mainHandler.postDelayed(watchdog, 3000L);
        reloadConfig();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        idleDeadline = 0;
        Diag.log(this, "Servizio fermato");
        mainHandler.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }

        if (App.screensaverVisible) {
            sendBroadcast(new Intent(ACTION_DISMISS_SCREENSAVER).setPackage(getPackageName()));
        }

        cameraWanted = false;
        final Handler h = cameraHandler;
        final HandlerThread t = cameraThread;
        if (h != null) {
            h.post(() -> {
                closeCameraInternal();
                if (t != null) t.quitSafely();
            });
        } else {
            closeCameraInternal();
            if (t != null) t.quitSafely();
        }
        cameraHandler = null;
        cameraThread = null;

        releaseKeepOn();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();

        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ------------------------------------------------------------------------------------
    // Configuration & timers
    // ------------------------------------------------------------------------------------

    private void reloadConfig() {
        motionEnabled = Prefs.isMotionEnabled(this);
        sensitivity = Prefs.getSensitivity(this);
        keepOnEnabled = Prefs.isKeepScreenOn(this);
        Diag.log(this, "Config: motion=" + motionEnabled + ", timeout=" + Prefs.getTimeoutSec(this)
                + "s, sens=" + sensitivity + ", keepOn=" + keepOnEnabled);

        if (keepOnEnabled) {
            acquireKeepOn();
        } else {
            releaseKeepOn();
        }

        if (motionEnabled) {
            if (!hasCameraPermission()) {
                Log.w(TAG, "Camera permission missing");
                stopSelf();
                return;
            }
            cameraWanted = true;
            startCameraIfNeeded();
        } else {
            cameraWanted = false;
            stopCamera();
        }

        updateNotification();
        resetIdleTimer();
    }

    private void updateNotification() {
        if (!running) return;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        } catch (Exception ignored) {
        }
    }

    private void resetIdleTimer() {
        scheduleIdleTimer(false);
    }

    /**
     * @param ignoreScreensaver true while the screensaver is being dismissed, because its
     *        activity may not have cleared App.screensaverVisible yet.
     */
    private void scheduleIdleTimer(boolean ignoreScreensaver) {
        mainHandler.removeCallbacks(idleRunnable);
        idleDeadline = 0;
        motionLogDone = false;
        if (!running || App.mainActivityVisible || !pm.isInteractive()) return;
        if (App.screensaverVisible && !ignoreScreensaver) return;
        int timeoutSec = Prefs.getTimeoutSec(this);
        long timeoutMs = timeoutSec * 1000L;
        idleDeadline = SystemClock.elapsedRealtime() + timeoutMs;
        mainHandler.postDelayed(idleRunnable, timeoutMs);
        Diag.log(this, "Timer screensaver: " + timeoutSec + "s");
    }

    private void showScreensaver() {
        mainHandler.removeCallbacks(idleRunnable);
        idleDeadline = 0;
        lastShowAttemptAt = SystemClock.elapsedRealtime();
        // Ignore camera AE transients right after the bright screen turns on.
        lastCameraHitAt = SystemClock.elapsedRealtime();
        motionStreak = 0;
        Intent i = new Intent(this, ScreensaverActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(i);
            Diag.log(this, "Timer scaduto → apro lo screensaver");
        } catch (Exception e) {
            Log.w(TAG, "Cannot show screensaver", e);
            Diag.log(this, "Errore avvio screensaver: " + e.getClass().getSimpleName());
            resetIdleTimer();
            return;
        }
        mainHandler.postDelayed(() -> {
            if (running && !App.mainActivityVisible && !App.screensaverVisible && pm.isInteractive()) {
                Diag.log(this, "Screensaver NON partito: manca «Visualizza sopra altre app»?");
            }
        }, 1500L);
    }

    // ------------------------------------------------------------------------------------
    // Motion handling
    // ------------------------------------------------------------------------------------

    private final Runnable delayedMotionExit = new Runnable() {
        @Override
        public void run() {
            if (!running || App.mainActivityVisible) return;
            if (App.screensaverVisible) {
                exitScreensaverImmediately();
            }
        }
    };

    /** Called on the main thread when the camera detects motion. */
    private void onMotionDetected() {
        if (!running || App.mainActivityVisible) return;
        boolean interactive = pm.isInteractive();
        if (App.screensaverVisible || !interactive) {
            mainHandler.removeCallbacks(delayedMotionExit);
            int delaySec = Prefs.getExitDelaySec(MotionService.this);
            if (delaySec <= 0) {
                exitScreensaverImmediately();
            } else {
                Diag.log(MotionService.this,
                        "Movimento sullo screensaver: uscita tra " + delaySec + "s");
                mainHandler.postDelayed(delayedMotionExit, delaySec * 1000L);
            }
        } else {
            // Motion while the configured app is open must not postpone the screensaver:
            // the cycle is app -> timeout -> screensaver -> motion -> app.
            if (idleDeadline == 0L) resetIdleTimer();
            if (!motionLogDone) {
                motionLogDone = true;
                long left = idleDeadline > 0L
                        ? Math.max(0L, (idleDeadline - SystemClock.elapsedRealtime()) / 1000L) : 0L;
                Diag.log(this, "Movimento (app aperta): timer invariato, restano " + left + "s");
            }
        }
    }

    /** Wake the screen if needed, dismiss the screensaver, launch the configured app. */
    private void exitScreensaverImmediately() {
        if (!running) return;
        mainHandler.removeCallbacks(delayedMotionExit);
        Diag.log(this, "Esco dallo screensaver → apro l'app");
        if (!pm.isInteractive()) wakeScreen();
        App.screensaverVisible = false;
        sendBroadcast(new Intent(ACTION_DISMISS_SCREENSAVER).setPackage(getPackageName()));
        launchTarget();
        // Restart the cycle immediately: the timer must run even if the screensaver
        // activity hasn't finished clearing its flags yet.
        scheduleIdleTimer(true);
    }

    private void launchTarget() {
        String pkg = Prefs.getTargetPackage(this);
        Intent intent = null;
        if (!pkg.isEmpty()) {
            try {
                intent = getPackageManager().getLaunchIntentForPackage(pkg);
            } catch (Exception ignored) {
            }
            if (intent == null) {
                Diag.log(this, "App impostata non trovata (" + pkg + "): torno alla Home");
            } else {
                Diag.log(this, "Apro app: " + pkg);
            }
        } else {
            Diag.log(this, "Nessuna app impostata: torno alla Home");
        }
        if (intent == null) {
            intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_HOME);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "Cannot launch target", e);
            Diag.log(this, "Avvio app fallito: " + e.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------------------------
    // Power
    // ------------------------------------------------------------------------------------

    @SuppressWarnings("deprecation")
    private void acquireKeepOn() {
        if (!keepOnEnabled || !running || !pm.isInteractive()) return;
        if (keepOnLock == null) {
            keepOnLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "WallPanelLite:keepOn");
            keepOnLock.setReferenceCounted(false);
        }
        if (!keepOnLock.isHeld()) {
            try {
                keepOnLock.acquire();
            } catch (Exception e) {
                Log.w(TAG, "keepOn acquire failed", e);
            }
        }
    }

    private void releaseKeepOn() {
        if (keepOnLock != null && keepOnLock.isHeld()) {
            try {
                keepOnLock.release();
            } catch (Exception ignored) {
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void wakeScreen() {
        Diag.log(this, "Sveglio lo schermo");
        if (wakeLock == null) {
            wakeLock = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                            | PowerManager.ACQUIRE_CAUSES_WAKEUP
                            | PowerManager.ON_AFTER_RELEASE,
                    "WallPanelLite:wake");
            wakeLock.setReferenceCounted(false);
        }
        try {
            wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS);
        } catch (Exception e) {
            Log.w(TAG, "wake lock failed", e);
        }
    }

    // ------------------------------------------------------------------------------------
    // Notification
    // ------------------------------------------------------------------------------------

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(this, MotionService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, App.CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(motionEnabled
                        ? getString(R.string.notif_text)
                        : "Rilevamento movimento disattivato")
                .setContentIntent(contentPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(R.drawable.ic_stat, getString(R.string.notif_stop), stopPi);
        return b.build();
    }

    private void startForegroundCompat() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    // ------------------------------------------------------------------------------------
    // Camera
    // ------------------------------------------------------------------------------------

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void startCameraIfNeeded() {
        if (!cameraWanted || !motionEnabled) return;
        if (cameraDevice != null || cameraOpening) return;
        if (!hasCameraPermission()) return;
        if (cameraThread == null || cameraHandler == null) {
            cameraThread = new HandlerThread("motion-camera");
            cameraThread.start();
            cameraHandler = new Handler(cameraThread.getLooper());
        }
        cameraOpening = true;
        cameraHandler.post(this::openCameraInternal);
    }

    private void stopCamera() {
        final Handler h = cameraHandler;
        if (h != null) {
            h.post(this::closeCameraInternal);
        }
    }

    private void openCameraInternal() {
        if (!cameraWanted || !motionEnabled || !hasCameraPermission()) {
            cameraOpening = false;
            return;
        }
        try {
            if (cameraId == null) {
                cameraId = chooseCameraId();
                if (cameraId == null) {
                    cameraOpening = false;
                    Log.w(TAG, "No camera available");
                    return;
                }
                readCameraConfig(cameraId);
            }
            cameraManager.openCamera(cameraId, stateCallback, cameraHandler);
        } catch (Exception e) {
            Log.w(TAG, "openCamera failed", e);
            cameraOpening = false;
            scheduleCameraRetry();
        }
    }

    private String chooseCameraId() throws CameraAccessException {
        String front = null;
        String fallback = null;
        for (String id : cameraManager.getCameraIdList()) {
            if (fallback == null) fallback = id;
            CameraCharacteristics ch = cameraManager.getCameraCharacteristics(id);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                front = id;
                break;
            }
        }
        return front != null ? front : fallback;
    }

    private void readCameraConfig(String id) throws CameraAccessException {
        CameraCharacteristics ch = cameraManager.getCameraCharacteristics(id);
        StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        int w = 320;
        int h = 240;
        if (map != null) {
            Size[] sizes = map.getOutputSizes(ImageFormat.YUV_420_888);
            if (sizes != null && sizes.length > 0) {
                Size best = null;
                for (Size s : sizes) {
                    if (s.getWidth() >= 160 && s.getHeight() >= 120) {
                        if (best == null || (long) s.getWidth() * s.getHeight()
                                < (long) best.getWidth() * best.getHeight()) {
                            best = s;
                        }
                    }
                }
                if (best == null) {
                    for (Size s : sizes) {
                        if (best == null || (long) s.getWidth() * s.getHeight()
                                < (long) best.getWidth() * best.getHeight()) {
                            best = s;
                        }
                    }
                }
                if (best != null) {
                    w = best.getWidth();
                    h = best.getHeight();
                }
            }
        }
        cameraWidth = w;
        cameraHeight = h;
        Log.i(TAG, "Camera " + id + " at " + w + "x" + h);
    }

    private final CameraDevice.StateCallback stateCallback = new CameraDevice.StateCallback() {
        @Override
        public void onOpened(CameraDevice camera) {
            cameraOpening = false;
            if (!cameraWanted || !motionEnabled) {
                camera.close();
                return;
            }
            cameraDevice = camera;
            detector.reset();
            frameCount = 0;
            createCaptureSession();
        }

        @Override
        public void onDisconnected(CameraDevice camera) {
            Log.w(TAG, "Camera disconnected");
            closeCameraInternal();
            if (cameraWanted && motionEnabled) scheduleCameraRetry();
        }

        @Override
        public void onError(CameraDevice camera, int error) {
            Log.w(TAG, "Camera error " + error);
            closeCameraInternal();
            if (cameraWanted && motionEnabled) scheduleCameraRetry();
        }
    };

    private void createCaptureSession() {
        if (cameraDevice == null) return;
        try {
            if (imageReader != null) {
                try {
                    imageReader.close();
                } catch (Exception ignored) {
                }
                imageReader = null;
            }
            imageReader = ImageReader.newInstance(cameraWidth, cameraHeight, ImageFormat.YUV_420_888, 2);
            imageReader.setOnImageAvailableListener(this::onImageAvailable, cameraHandler);
            final Surface surface = imageReader.getSurface();
            cameraDevice.createCaptureSession(Collections.singletonList(surface),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession session) {
                            if (cameraDevice == null) {
                                session.close();
                                return;
                            }
                            captureSession = session;
                            startRepeating(session, surface);
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession session) {
                            Log.w(TAG, "Capture session configuration failed");
                            closeCameraInternal();
                            if (cameraWanted && motionEnabled) scheduleCameraRetry();
                        }
                    }, cameraHandler);
        } catch (Exception e) {
            Log.w(TAG, "createCaptureSession failed", e);
            closeCameraInternal();
            scheduleCameraRetry();
        }
    }

    private void startRepeating(CameraCaptureSession session, Surface surface) {
        try {
            CaptureRequest.Builder b = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(surface);
            b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
            session.setRepeatingRequest(b.build(), null, cameraHandler);
            frameCount = 0;
            motionStreak = 0;
            detector.reset();
        } catch (Exception e) {
            Log.w(TAG, "setRepeatingRequest failed", e);
            closeCameraInternal();
            scheduleCameraRetry();
        }
    }

    private void scheduleCameraRetry() {
        final Handler h = cameraHandler;
        if (h == null) return;
        h.postDelayed(() -> {
            if (cameraWanted && motionEnabled && cameraDevice == null && !cameraOpening
                    && hasCameraPermission()) {
                cameraOpening = true;
                openCameraInternal();
            }
        }, CAMERA_RETRY_MS);
    }

    private void closeCameraInternal() {
        cameraOpening = false;
        if (captureSession != null) {
            try {
                captureSession.close();
            } catch (Exception ignored) {
            }
            captureSession = null;
        }
        if (cameraDevice != null) {
            try {
                cameraDevice.close();
            } catch (Exception ignored) {
            }
            cameraDevice = null;
        }
        if (imageReader != null) {
            try {
                imageReader.close();
            } catch (Exception ignored) {
            }
            imageReader = null;
        }
        detector.reset();
        frameCount = 0;
        motionStreak = 0;
    }

    private void onImageAvailable(ImageReader reader) {
        Image img = null;
        try {
            img = reader.acquireLatestImage();
            if (img == null) return;
            frameCount++;
            if (frameCount <= SETTLE_FRAMES || frameCount % FRAME_SKIP != 0) return;
            Image.Plane[] planes = img.getPlanes();
            if (planes == null || planes.length == 0) return;
            Image.Plane plane = planes[0];
            ByteBuffer buf = plane.getBuffer();
            float score = detector.analyze(buf, img.getWidth(), img.getHeight(),
                    plane.getRowStride(), sensitivity);
            float threshold = MotionDetector.thresholdFor(sensitivity);
            if (score >= threshold) {
                motionStreak++;
                if (motionStreak >= MOTION_HITS_REQUIRED) {
                    motionStreak = 0;
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastCameraHitAt >= MOTION_COOLDOWN_MS) {
                        lastCameraHitAt = now;
                        mainHandler.post(this::onMotionDetected);
                    }
                }
            } else {
                motionStreak = 0;
            }
        } catch (Exception e) {
            Log.w(TAG, "Frame processing error", e);
        } finally {
            if (img != null) {
                try {
                    img.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
