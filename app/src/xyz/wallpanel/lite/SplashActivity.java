package xyz.wallpanel.lite;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Splash screen shown when the app is opened: app identity, donation link and
 * automatic transition to the settings screen.
 */
public class SplashActivity extends Activity {

    private static final String PAYPAL_URL = "https://paypal.me/vincenzodicanio";
    private static final long SPLASH_DELAY_MS = 2500L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean navigated = false;
    private boolean openedLink = false;

    private final Runnable proceed = new Runnable() {
        @Override
        public void run() {
            goToMain();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        TextView paypal = findViewById(R.id.tvSplashPaypal);
        paypal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPayPal();
            }
        });
    }

    private void openPayPal() {
        try {
            openedLink = true;
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(PAYPAL_URL)));
        } catch (Exception e) {
            openedLink = false;
            Toast.makeText(this, "Nessun browser disponibile per aprire PayPal",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void goToMain() {
        if (navigated || isFinishing() || isDestroyed()) return;
        navigated = true;
        handler.removeCallbacks(proceed);
        startActivity(new Intent(this, MainActivity.class));
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(proceed);
        if (openedLink) {
            // Returning from PayPal: continue immediately.
            openedLink = false;
            handler.postDelayed(proceed, 300L);
        } else {
            handler.postDelayed(proceed, SPLASH_DELAY_MS);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(proceed);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(proceed);
    }
}
