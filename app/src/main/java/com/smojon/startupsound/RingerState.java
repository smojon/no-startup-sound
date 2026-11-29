package com.smojon.startupsound;

import android.annotation.SuppressLint;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

/**
 * Saves the ringer mode just before shutdown, silences the device, and restores the
 * saved mode after the next boot.
 *
 * <p>State lives in device-protected storage so it can be read at LOCKED_BOOT_COMPLETED,
 * before the user unlocks the phone. Writes use commit(), not apply(): the device is about
 * to power off, so the data must be on disk before the receiver returns.
 */
@SuppressLint("ApplySharedPref")
final class RingerState {

    private static final String TAG = "StartupSound";
    private static final String PREFS = "startup_sound";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_RESTORE_PENDING = "restore_pending";
    private static final String KEY_SAVED_MODE = "saved_mode";
    private static final String KEY_SAVED_BOOT_COUNT = "saved_boot_count";
    private static final String KEY_SAVED_UPTIME = "saved_uptime";

    private RingerState() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** True if the user granted "Do Not Disturb access", needed to switch to/from silent. */
    static boolean hasPolicyAccess(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        return nm != null && nm.isNotificationPolicyAccessGranted();
    }

    /**
     * Called from the ACTION_SHUTDOWN receiver. Runs synchronously: the process may be
     * killed right after it returns.
     */
    static void silenceForShutdown(Context context) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        int current = audio.getRingerMode();
        prefs(context).edit()
                .putInt(KEY_SAVED_MODE, current)
                .putInt(KEY_SAVED_BOOT_COUNT, bootCount(context))
                .putLong(KEY_SAVED_UPTIME, SystemClock.elapsedRealtime())
                .putBoolean(KEY_RESTORE_PENDING, true)
                .commit();
        if (current == AudioManager.RINGER_MODE_SILENT) {
            return;
        }
        try {
            audio.setRingerMode(AudioManager.RINGER_MODE_SILENT);
            Log.i(TAG, "Shutdown: ringer " + current + " -> silent");
        } catch (SecurityException noPolicyAccess) {
            // Without Do Not Disturb access, vibrate is the quietest mode we may set.
            if (current != AudioManager.RINGER_MODE_VIBRATE) {
                try {
                    audio.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
                    Log.i(TAG, "Shutdown: ringer " + current + " -> vibrate (no DND access)");
                } catch (SecurityException e) {
                    Log.w(TAG, "Shutdown: could not change ringer mode", e);
                }
            }
        }
    }

    /** Called at boot: puts back the ringer mode saved at shutdown, if any. */
    static void restoreAfterBoot(Context context) {
        SharedPreferences prefs = prefs(context);
        if (!prefs.getBoolean(KEY_RESTORE_PENDING, false)) {
            return;
        }
        if (!rebootedSinceShutdown(prefs, context)) {
            // A boot broadcast arrived while the device is still shutting down (seen on
            // Android 16). Restoring now would bring the startup sound back.
            Log.i(TAG, "Boot broadcast before the device restarted: restore postponed");
            return;
        }
        int saved = prefs.getInt(KEY_SAVED_MODE, AudioManager.RINGER_MODE_NORMAL);
        AudioManager audio = context.getSystemService(AudioManager.class);
        try {
            if (audio.getRingerMode() != saved) {
                audio.setRingerMode(saved);
            }
            Log.i(TAG, "Boot: ringer restored to " + saved);
        } catch (SecurityException e) {
            Log.w(TAG, "Boot: could not restore ringer mode " + saved, e);
        }
        prefs.edit().putBoolean(KEY_RESTORE_PENDING, false).commit();
    }

    /** Number of boots since factory reset, or -1 if the system does not expose it. */
    private static int bootCount(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    /** True if the device has really restarted since the ringer was saved at shutdown. */
    private static boolean rebootedSinceShutdown(SharedPreferences prefs, Context context) {
        int savedBootCount = prefs.getInt(KEY_SAVED_BOOT_COUNT, -1);
        int bootCount = bootCount(context);
        if (savedBootCount >= 0 && bootCount >= 0) {
            return bootCount != savedBootCount;
        }
        // Fallback: uptime restarts from zero on every boot.
        return SystemClock.elapsedRealtime() < prefs.getLong(KEY_SAVED_UPTIME, Long.MAX_VALUE);
    }
}
