#!/usr/bin/env bash
# End-to-end reboot test, run against a booted emulator (see .github/workflows/ci.yml).
#
# Checks that the app receives ACTION_SHUTDOWN during a real reboot, switches the ringer
# (vibrate without Do Not Disturb access, silent with it), restores the ringer mode after
# boot, and restarts its foreground service. The emulator has no startup sound, so whether
# the sound is really muted can only be checked on a physical phone.
set -uo pipefail

PKG=com.smojon.startupsound
APK=app/build/outputs/apk/debug/app-debug.apk
OUT=${OUT_DIR:-test-output}
mkdir -p "$OUT"

fail() { echo "::error::$*"; exit 1; }
step() { echo; echo "=== $*"; }

wait_for_boot() {
  adb wait-for-device
  for _ in $(seq 1 150); do
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && return 0
    sleep 2
  done
  fail "emulator did not finish booting"
}

# Ringer mode as stored by AudioService: 0 = silent, 1 = vibrate, 2 = normal.
ringer() { adb shell settings get global mode_ringer | tr -d '\r'; }

service_running() {
  adb shell dumpsys activity services "$PKG" | grep -q "ShutdownGuardService"
}

# Reboots through PowerManager (so ShutdownThread sends ACTION_SHUTDOWN; "adb reboot" would
# skip it), streaming the app's log until the device goes away.
reboot_and_capture() {
  local name=$1
  adb logcat -c
  adb logcat -v time > "$OUT/$name-shutdown-full.log" 2>&1 &
  local logcat_pid=$!
  sleep 2
  adb shell svc power reboot || true
  timeout 180 adb wait-for-disconnect || echo "(no disconnect seen)"
  kill "$logcat_pid" 2>/dev/null || true
  wait_for_boot
  sleep 15 # let LOCKED_BOOT_COMPLETED / BOOT_COMPLETED receivers run
  adb logcat -d -v time > "$OUT/$name-boot-full.log"
  grep "StartupSound" "$OUT/$name-shutdown-full.log" > "$OUT/$name-shutdown.log" || true
  grep "StartupSound" "$OUT/$name-boot-full.log" > "$OUT/$name-boot.log" || true
  echo "--- shutdown log"; cat "$OUT/$name-shutdown.log"
  echo "--- boot log"; cat "$OUT/$name-boot.log"
}

expect_line() { # file, text
  grep -qF "$2" "$1" || fail "expected '$2' in $(basename "$1")"
}

# Restoring the ringer while still shutting down would bring the startup sound back.
expect_no_early_restore() { # name
  ! grep -qF "Boot: ringer restored" "$OUT/$1-shutdown.log" \
    || fail "ringer was restored before the device restarted ($1)"
}

# Do Not Disturb: 0 = off. Switching to silent can turn it on (seen on a Pixel 9 Pro).
zen() { adb shell settings get global zen_mode | tr -d '\r'; }

check_after_boot() {
  local r; r=$(ringer)
  [ "$r" = "2" ] || fail "ringer mode after boot is $r, expected 2 (normal)"
  local z; z=$(zen)
  [ "$z" = "0" ] || fail "Do Not Disturb is still on after boot (zen_mode=$z)"
  service_running || fail "ShutdownGuardService was not restarted after boot"
  echo "ringer restored to normal, service running"
}

step "Install and launch"
wait_for_boot
adb install -r -g "$APK" || fail "install failed" # -g pre-grants notification permission
adb shell am start -W -n "$PKG/.StartupSoundViewActivity" || fail "could not start activity"
sleep 5
service_running || fail "ShutdownGuardService not running after launching the app"
notification_posted() { adb shell dumpsys notification --noredact | grep -q "pkg=$PKG"; }
for _ in $(seq 1 10); do notification_posted && break; sleep 2; done
if ! notification_posted; then
  adb shell dumpsys notification --noredact > "$OUT/dumpsys-notification.txt"
  fail "the service notification is not posted"
fi
echo "service notification posted"

# Store-listing screenshots (English, then French via per-app locale on Android 13+).
adb exec-out screencap -p > "$OUT/screenshot-en.png"
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 33 ]; then
  adb shell cmd locale set-app-locales "$PKG" --locales fr-FR
  sleep 2
  adb shell am start -W -n "$PKG/.StartupSoundViewActivity" >/dev/null
  sleep 3
  adb exec-out screencap -p > "$OUT/screenshot-fr.png"
  adb shell cmd locale set-app-locales "$PKG" --locales ""
  adb shell am start -W -n "$PKG/.StartupSoundViewActivity" >/dev/null
  sleep 3
  service_running || fail "ShutdownGuardService not running after relaunch"
fi
[ "$(ringer)" = "2" ] || fail "emulator ringer mode is $(ringer), expected 2 (normal)"
[ "$(zen)" = "0" ] || fail "Do Not Disturb is already on before the test (zen_mode=$(zen))"
adb shell dumpsys activity services "$PKG" | grep -E "ServiceRecord|isForeground" | tee "$OUT/service.txt"

step "Reboot 1: no Do Not Disturb access -> expect vibrate at shutdown"
adb shell cmd notification disallow_dnd "$PKG" >/dev/null 2>&1 || true
reboot_and_capture no-dnd
expect_line "$OUT/no-dnd-shutdown.log" "Shutdown: ringer 2 -> vibrate (no DND access)"
expect_no_early_restore no-dnd
expect_line "$OUT/no-dnd-boot.log" "Boot: ringer restored to 2"
check_after_boot

step "Reboot 2: with Do Not Disturb access -> expect silent at shutdown"
adb shell cmd notification allow_dnd "$PKG" || fail "could not grant DND access"
reboot_and_capture with-dnd
expect_line "$OUT/with-dnd-shutdown.log" "Shutdown: ringer 2 -> silent"
expect_no_early_restore with-dnd
expect_line "$OUT/with-dnd-boot.log" "Boot: ringer restored to 2"
check_after_boot

step "PASS"
