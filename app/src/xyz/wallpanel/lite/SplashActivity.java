package xyz.wallpanel.lite;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Splash screen shown when the app is opened: app identity, donation link and
 * a "No grazie" button to continue to the settings screen.
 */
public class SplashActivity extends Activity {

    private static final String PAYPAL_URL = "https://paypal.me/vincenzodicanio";

    private boolean navigated = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Language.applyToActivity(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        TextView paypal = findViewById(R.id.tvSplashPaypal);
        paypal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPayPal();
            }
        });

        Button noThanks = findViewById(R.id.btnNoThanks);
        noThanks.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goToMain();
            }
        });
    }

    private void openPayPal() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(PAYPAL_URL)));
        } catch (Exception e) {
            Toast.makeText(this, "Nessun browser disponibile per aprire PayPal",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void goToMain() {
        if (navigated || isFinishing() || isDestroyed()) return;
        navigated = true;
        startActivity(new Intent(this, MainActivity.class));
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }
}
