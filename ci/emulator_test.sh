#!/usr/bin/env bash
# One Android version in the emulator (called by the "test" matrix in android.yml):
#  1. installs the APK people have NOW (the published link), then the new APK on top: the update must work
#     without uninstalling, on every Android version
#  2. the app must not crash and the page must not throw JavaScript errors
#  3. screenshots of the main screens (also with big system fonts) for a visual check
# Usage: bash ci/emulator_test.sh API_LEVEL     (APK in out/, pictures in shots/)
set -u
API="$1"; S=shots; mkdir -p $S
PKG=com.hoxhallarettane.app
APK=$(find out -name 'Hoxhallaret.apk' | head -1)
fail() { echo "::error::Android API $API: $1"; echo "FAIL: $1" >> $S/RESULT.txt; FAILED=1; }
FAILED=0

adb wait-for-device
for i in $(seq 1 90); do adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1 && break; sleep 3; done
for i in $(seq 1 60); do adb shell pm path android 2>/dev/null | grep -q package && break; sleep 5; done
sleep 20
adb shell settings put global package_verifier_enable 0 >/dev/null 2>&1 || true

echo "== WebView on this emulator"
( adb shell dumpsys webviewupdate 2>/dev/null | grep -iE "current webview package|valid package" | head -3
  for p in com.google.android.webview com.android.webview com.android.chrome; do
    v=$(adb shell dumpsys package $p 2>/dev/null | grep -m1 versionName); [ -n "$v" ] && echo "$p $v"; done ) | tee $S/webview.txt

echo "== update over the published APK"
curl -sL -o prev.apk https://github.com/hoxhallaret/app-android/releases/download/test-1/Hoxhallaret.apk
for i in 1 2 3; do timeout 300 adb install prev.apk && break; sleep 20; done
ok=0; for i in 1 2 3 4; do if timeout 300 adb install -r "$APK"; then ok=1; break; fi; sleep 20; done
[ $ok = 1 ] || fail "update over the published APK failed"
adb shell dumpsys package $PKG | grep -m2 "versionCode\|flags=" | tee -a $S/webview.txt

shot() { adb exec-out screencap -p > "$S/$1.png" 2>/dev/null || true; }
open() { adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es startHash "$1" --ez noOnb true >/dev/null; sleep "${2:-16}"; }

adb logcat -c
adb shell am start -n $PKG/.MainActivity --ez ci true >/dev/null; sleep 30; shot 0-hapja-e-pare
for h in kreu namazi hadithe kuran mushaf duate dhikri kibla video; do open $h; shot $h; done
adb shell input swipe 500 1600 500 500 400; sleep 3; shot video-poshte
adb shell settings put system font_scale 1.3; open kreu; shot kreu-shkronja-1.3; adb shell settings put system font_scale 1.0
open kreu 8; adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell am start -n $PKG/.MainActivity --ez ci true >/dev/null; sleep 6; shot kthim-ne-aplikacion

adb logcat -d > $S/logcat.txt 2>/dev/null || true
grep -iE "CONSOLE|chromium.*(error|uncaught)" $S/logcat.txt | tail -200 > $S/console.txt || true
if grep -q "FATAL EXCEPTION" $S/logcat.txt && grep -A3 "FATAL EXCEPTION" $S/logcat.txt | grep -q "$PKG"; then fail "the app crashed (FATAL EXCEPTION)"; fi
if grep -E "Uncaught" $S/console.txt | grep -q "appassets"; then fail "JavaScript error in the page"; grep -E "Uncaught" $S/console.txt | head -5; fi
[ $FAILED = 0 ] && echo "OK" >> $S/RESULT.txt
ls -la $S
exit $FAILED
