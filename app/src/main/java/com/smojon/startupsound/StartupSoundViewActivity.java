package com.smojon.startupsound;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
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

/**
 * Settings screen: enable/disable, guide the user to grant Do Not Disturb access, and make
 * sure the foreground service notification can be shown.
 */
public class StartupSoundViewActivity extends Activity {

    private static final String PRIVACY_POLICY_URL =
            "https://smojon.github.io/no-startup-sound/privacy-policy";
    private static final int REQUEST_NOTIFICATIONS = 1;

    private Switch enabledSwitch;
    private TextView accessStatus;
    private Button accessButton;
    private TextView notificationStatus;
    private Button notificationButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        applySystemBarInsets(findViewById(R.id.root));

        enabledSwitch = findViewById(R.id.enabled_switch);
        accessStatus = findViewById(R.id.access_status);
        accessButton = findViewById(R.id.access_button);
        notificationStatus = findViewById(R.id.notification_status);
        notificationButton = findViewById(R.id.notification_button);

        enabledSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked == RingerState.isEnabled(this)) {
                return; // programmatic setChecked() from onResume
            }
            RingerState.setEnabled(this, checked);
            if (checked) {
                requestNotificationPermission();
                ShutdownGuardService.start(this);
            } else {
                ShutdownGuardService.stop(this);
            }
            refreshNotificationStatus();
        });
        accessButton.setOnClickListener(v -> openPolicyAccessSettings());
        notificationButton.setOnClickListener(v -> openNotificationSettings());
        findViewById(R.id.privacy_button).setOnClickListener(v -> openPrivacyPolicy());

        if (savedInstanceState == null && RingerState.isEnabled(this)) {
            requestNotificationPermission();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean enabled = RingerState.isEnabled(this);
        enabledSwitch.setChecked(enabled);
        if (enabled) {
            // Re-posts the notification, e.g. right after notifications were allowed.
            ShutdownGuardService.start(this);
        }
        boolean granted = RingerState.hasPolicyAccess(this);
        accessStatus.setText(granted ? R.string.access_granted : R.string.access_missing);
        accessButton.setText(granted ? R.string.access_button_change : R.string.access_button_grant);
        refreshNotificationStatus();
    }

    /** Android 13+: the service notification is only shown if the user allows notifications. */
    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
        }
    }

    private void refreshNotificationStatus() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        boolean shown = nm != null && nm.areNotificationsEnabled();
        boolean enabled = RingerState.isEnabled(this);
        notificationStatus.setText(!enabled ? R.string.notification_off
                : shown ? R.string.notification_shown : R.string.notification_hidden);
        notificationButton.setVisibility(enabled && !shown ? View.VISIBLE : View.GONE);
    }

    private void openNotificationSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        }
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
