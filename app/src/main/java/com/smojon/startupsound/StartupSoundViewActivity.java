package com.smojon.startupsound;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Settings screen: enable/disable, and guide the user to grant Do Not Disturb access. */
public class StartupSoundViewActivity extends Activity {

    private static final String PRIVACY_POLICY_URL =
            "https://smojon.github.io/no-startup-sound/privacy-policy";

    private Switch enabledSwitch;
    private TextView accessStatus;
    private Button accessButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        applySystemBarInsets(findViewById(R.id.root));

        enabledSwitch = findViewById(R.id.enabled_switch);
        accessStatus = findViewById(R.id.access_status);
        accessButton = findViewById(R.id.access_button);

        enabledSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked == RingerState.isEnabled(this)) {
                return; // programmatic setChecked() from onResume
            }
            RingerState.setEnabled(this, checked);
            if (checked) {
                ShutdownGuardService.start(this);
            } else {
                ShutdownGuardService.stop(this);
            }
        });
        accessButton.setOnClickListener(v -> openPolicyAccessSettings());
        findViewById(R.id.privacy_button).setOnClickListener(v -> openPrivacyPolicy());
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean enabled = RingerState.isEnabled(this);
        enabledSwitch.setChecked(enabled);
        if (enabled) {
            ShutdownGuardService.start(this);
        }
        boolean granted = RingerState.hasPolicyAccess(this);
        accessStatus.setText(granted ? R.string.access_granted : R.string.access_missing);
        accessButton.setText(granted ? R.string.access_button_change : R.string.access_button_grant);
    }

    private void openPolicyAccessSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private void openPrivacyPolicy() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, PRIVACY_POLICY_URL, Toast.LENGTH_LONG).show();
        }
    }

    /** Android 15+ draws apps edge to edge; keep content clear of the status and nav bars. */
    private static void applySystemBarInsets(View root) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return;
        }
        int left = root.getPaddingLeft();
        int top = root.getPaddingTop();
        int right = root.getPaddingRight();
        int bottom = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom);
            return insets;
        });
    }
}
