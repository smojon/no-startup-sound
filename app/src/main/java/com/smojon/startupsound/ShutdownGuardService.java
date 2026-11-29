package com.smojon.startupsound;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Keeps the app alive so it receives ACTION_SHUTDOWN. Android sends that broadcast with
 * FLAG_RECEIVER_REGISTERED_ONLY, so a manifest receiver never gets it; only a receiver
 * registered by a running process does, and only a foreground service is reliably still
 * running (not cached or frozen) at shutdown time.
 */
public class ShutdownGuardService extends Service {

    // Version 2 used "shutdown_guard" at IMPORTANCE_MIN; a channel's importance can't be raised
    // once created, so the visible channel gets a new id and the old one is deleted.
    private static final String CHANNEL_ID = "shutdown_guard_visible";
    private static final String OLD_CHANNEL_ID = "shutdown_guard";
    private static final int NOTIFICATION_ID = 1;

    private BroadcastReceiver shutdownReceiver;

    static void start(Context context) {
        context.startForegroundService(new Intent(context, ShutdownGuardService.class));
    }

    static void stop(Context context) {
        context.stopService(new Intent(context, ShutdownGuardService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        shutdownReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_SHUTDOWN.equals(intent.getAction())
                        && RingerState.isEnabled(context)) {
                    RingerState.silenceForShutdown(context);
                }
            }
        };
        IntentFilter filter = new IntentFilter(Intent.ACTION_SHUTDOWN);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // System broadcasts still reach receivers that are not exported.
            registerReceiver(shutdownReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(shutdownReceiver, filter);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Called on every startForegroundService(), so startForeground() must run here too.
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        if (!RingerState.isEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (shutdownReceiver != null) {
            unregisterReceiver(shutdownReceiver);
            shutdownReceiver = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.deleteNotificationChannel(OLD_CHANNEL_ID);
        // LOW: visible in the shade and status bar, but silent.
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.channel_description));
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);

        PendingIntent openApp = PendingIntent.getActivity(this, 0,
                new Intent(this, StartupSoundViewActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_mute)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .setContentIntent(openApp)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setOngoing(true)
                .setShowWhen(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+ otherwise delays foreground service notifications by up to 10 s.
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder.build();
    }
}
