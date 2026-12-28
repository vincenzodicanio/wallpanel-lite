package xyz.wallpanel.lite;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;

/** First-launch language choice, shown before the PayPal splash. */
public class LanguageActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Language.applyToActivity(this);
        super.onCreate(savedInstanceState);

        if (Prefs.isLanguageSet(this)) {
            startActivity(new Intent(this, SplashActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_language);

        Button italian = findViewById(R.id.btnItalian);
        Button english = findViewById(R.id.btnEnglish);

        italian.setOnClickListener(v -> choose("it"));
        english.setOnClickListener(v -> choose("en"));
    }

    private void choose(String language) {
        Prefs.setLanguage(this, language);
        Language.applyToActivity(this);
        startActivity(new Intent(this, SplashActivity.class));
        finish();
    }
}
