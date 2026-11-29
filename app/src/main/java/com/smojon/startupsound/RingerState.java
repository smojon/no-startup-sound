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
    private static final String KEY_SAVED_FILTER = "saved_interruption_filter";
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
        // Switching to silent can also turn on Do Not Disturb (seen on Pixel), so save it too.
        int filter = interruptionFilter(context);
        prefs(context).edit()
                .putInt(KEY_SAVED_MODE, current)
                .putInt(KEY_SAVED_FILTER, filter)
                .putInt(KEY_SAVED_BOOT_COUNT, bootCount(context))
                .putLong(KEY_SAVED_UPTIME, SystemClock.elapsedRealtime())
                .putBoolean(KEY_RESTORE_PENDING, true)
                .commit();
        if (current == AudioManager.RINGER_MODE_SILENT) {
            return;
        }
        try {
            audio.setRingerMode(AudioManager.RINGER_MODE_SILENT);
            Log.i(TAG, "Shutdown: ringer " + current + " -> silent (DND filter was " + filter
                    + ", now " + interruptionFilter(context) + ")");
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

    /**
     * Called at boot: puts back the Do Not Disturb state and ringer mode saved at shutdown.
     *
     * @param last false at LOCKED_BOOT_COMPLETED (early, best effort), true at BOOT_COMPLETED
     *     (after unlock, when per-user Do Not Disturb settings are loaded); the saved state is
     *     kept until the last attempt.
     */
    static void restoreAfterBoot(Context context, boolean last) {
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
        int savedMode = prefs.getInt(KEY_SAVED_MODE, AudioManager.RINGER_MODE_NORMAL);
        int savedFilter = prefs.getInt(KEY_SAVED_FILTER,
                NotificationManager.INTERRUPTION_FILTER_UNKNOWN);
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        AudioManager audio = context.getSystemService(AudioManager.class);

        // Do Not Disturb first: while it is on, the ringer stays muted whatever its mode.
        if (savedFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
                && hasPolicyAccess(context)
                && nm.getCurrentInterruptionFilter() != savedFilter) {
            try {
                nm.setInterruptionFilter(savedFilter);
            } catch (RuntimeException e) {
                Log.w(TAG, "Boot: could not restore DND filter " + savedFilter, e);
            }
        }
        try {
            if (audio.getRingerMode() != savedMode) {
                audio.setRingerMode(savedMode);
            }
        } catch (SecurityException e) {
            Log.w(TAG, "Boot: could not restore ringer mode " + savedMode, e);
        }
        Log.i(TAG, "Boot: ringer restored to " + savedMode + " (now " + audio.getRingerMode()
                + "), DND filter " + savedFilter + " (now " + interruptionFilter(context) + ")"
                + (last ? "" : ", will check again after unlock"));
        if (last) {
            prefs.edit().putBoolean(KEY_RESTORE_PENDING, false).commit();
        }
    }

    /** Current Do Not Disturb filter (1 = off), or INTERRUPTION_FILTER_UNKNOWN. */
    private static int interruptionFilter(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        return nm == null ? NotificationManager.INTERRUPTION_FILTER_UNKNOWN
                : nm.getCurrentInterruptionFilter();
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
