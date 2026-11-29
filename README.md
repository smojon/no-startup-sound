# No Startup Sound

An Android app that stops your phone from playing its startup sound.

Just before the phone shuts down or restarts, the app switches the ringer to silent. The phone
boots quietly, and the app then puts your ringer mode back the way it was.

It was first published on Google Play in 2011 and rebuilt in 2026 for current Android versions.

## How it works

Some phones, many Samsung models for example, skip the startup sound when they boot in silent
mode. The app relies on that:

1. **At shutdown**, the app saves the current ringer mode and switches to silent. If Do Not
   Disturb access hasn't been granted, it switches to vibrate instead.
2. **At boot**, it restores the saved ringer mode as soon as the system reports boot completed,
   before you even unlock the phone.

Android only delivers the shutdown broadcast (`ACTION_SHUTDOWN`) to apps that are already
running; it is sent with `FLAG_RECEIVER_REGISTERED_ONLY`, so a receiver declared in the manifest
never gets it. That is why the app keeps a small foreground service running
(`foregroundServiceType="specialUse"`) while muting is turned on. It shows a silent notification
("Startup sound will be muted"); on Android 13 and later the app asks for notification permission
for it.

On phones that never play a startup sound (Google Pixel, for example), the app has nothing to do.

## Permissions

| Permission | Why |
| --- | --- |
| `RECEIVE_BOOT_COMPLETED` | Restore the ringer mode and restart the service after boot |
| `ACCESS_NOTIFICATION_POLICY` | Switch to and from silent (Do Not Disturb access, granted by you in Settings) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Stay running so the shutdown broadcast is received |
| `POST_NOTIFICATIONS` | Show the service's silent notification (Android 13+) |

The app has no internet permission and collects no data. See the [privacy policy](docs/privacy-policy.md).

## Building

Requirements: JDK 17 or later and the Android SDK (platform 36). Android Studio installs both.

```sh
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew bundleRelease      # app/build/outputs/bundle/release/app-release.aab
```

Release signing reads `keystore.properties` in the project root, which git ignores. Copy
[keystore.properties.example](keystore.properties.example) and fill it in. Without it, the
release build is left unsigned.

## License

[Apache License 2.0](LICENSE)
