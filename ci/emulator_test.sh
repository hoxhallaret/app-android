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
# old adb/pm return exit code 0 even on failure: trust only the word "Success"
inst() { for i in 1 2 3 4 5 6; do out=$(timeout 300 adb install $2 "$1" 2>&1); echo "$out" | tail -2; echo "$out" | grep -q "^Success" && return 0; sleep 30; done; return 1; }
inst prev.apk "" || echo "::warning::could not install the published APK first (API $API)"
inst "$APK" "-r" || fail "update over the published APK failed"
adb shell dumpsys package $PKG | grep -m2 "versionCode\|flags=" | tee -a $S/webview.txt

# screenshot taken by the emulator itself (in-guest screencap kills the API 33+ emulators); fallback: screencap
shot() { timeout 40 adb emu screenrecord screenshot "$PWD/$S/$1.png" >/dev/null 2>&1
  [ -s "$S/$1.png" ] || { timeout 40 adb shell screencap -p /sdcard/hx.png >/dev/null 2>&1; timeout 40 adb pull /sdcard/hx.png "$S/$1.png" >/dev/null 2>&1; } || true; }
open() { adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es startHash "$1" --ez noOnb true >/dev/null; sleep "${2:-16}"; }
# page state written by the app itself (only in test launches): which view is shown, JS errors
state() { timeout 30 adb logcat -d -s HXDEBUG:I 2>/dev/null | tail -1 | sed "s/^.*HXDEBUG *: /$1: /" >> $S/state.txt; }

adb logcat -c
shot 00-para-aplikacionit; sleep 20
adb get-state >/dev/null 2>&1 && echo "emulator alive before the app" || fail "the emulator stopped before the app was opened"
adb shell am start -n $PKG/.MainActivity --ez ci true >/dev/null; sleep 30; shot 0-hapja-e-pare
state hapja-e-pare
# a tiny scroll down/up before the second picture forces old WebViews in the emulator to repaint
nudge() { adb shell input swipe 540 1500 540 1150 400; sleep 1; adb shell input swipe 540 1150 540 1500 400; sleep 3; }
for h in kreu namazi hadithe kuran mushaf duate dhikri kibla video; do open $h; shot $h; state $h; done
open kreu; nudge; shot kreu-pas-levizjes; state kreu-pas-levizjes
# no internet (airplane mode): Qur'an, prayer times, hadiths, prayers and dhikr must still work
adb shell svc wifi disable; adb shell svc data disable; sleep 5
for h in mushaf-300 namazi hadithe duate dhikri; do open $h; nudge; shot pa-internet-$h; state pa-internet-$h; done
adb shell svc wifi enable; adb shell svc data enable
# the counter and the Qur'an page must survive closing the app at once (like swiping it away from recent apps)
open numeruesi; for i in 1 2 3 4 5; do adb shell input tap 541 1694; sleep 0.4; done; sleep 1; shot numeruesi-5-prekje
adb shell am force-stop $PKG; open numeruesi; shot numeruesi-pas-mbylljes; state numeruesi-pas-mbylljes
open kuran; shot kurani-pas-mbylljes; state kurani-pas-mbylljes
echo "after closing: $(grep -E '^numeruesi-pas-mbylljes' $S/state.txt | grep -o 'cn=[^ ]*') $(grep -E '^kurani-pas-mbylljes' $S/state.txt | grep -o 'mp=[^ ]*')" | tee -a $S/RESULT.txt
adb shell input swipe 500 1600 500 500 400; sleep 3; shot video-poshte
adb shell settings put system font_scale 1.3; open kreu; shot kreu-shkronja-1.3; adb shell settings put system font_scale 1.0
open kreu 8; adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell am start -n $PKG/.MainActivity --ez ci true >/dev/null; sleep 6; shot kthim-ne-aplikacion

timeout 90 adb logcat -d > $S/logcat.txt 2>/dev/null || true
timeout 30 adb logcat -b crash -d > $S/crash.txt 2>/dev/null || true
grep -iE "CONSOLE|chromium.*(error|uncaught)" $S/logcat.txt | tail -200 > $S/console.txt || true
if cat $S/crash.txt $S/logcat.txt | grep -A3 "FATAL EXCEPTION" | grep -q "$PKG"; then fail "the app crashed (FATAL EXCEPTION)"; grep -A15 "FATAL EXCEPTION" $S/crash.txt | head -30; fi
if grep -q "blocked wv=" $S/state.txt; then
  echo "old WebView on this emulator: the app shows the 'update Android System WebView' screen (expected)" | tee -a $S/RESULT.txt
  grep -q "blocked wv=" $S/state.txt && [ -s "$S/0-hapja-e-pare.png" ] || fail "update screen missing"
elif grep -q "err=\[[^]]" $S/state.txt; then fail "JavaScript error in the page"; grep "err=" $S/state.txt | head -5; fi
if ! grep -q "blocked wv=" $S/state.txt; then
  grep -E "^(kreu|hapja-e-pare): " $S/state.txt | grep -q "on=none" && fail "a screen stayed empty"
  grep -E "/o0\.[0-9]" $S/state.txt && fail "a screen stayed half transparent"
fi
cat $S/state.txt
for f in 0-hapja-e-pare kreu namazi mushaf; do [ -s "$S/$f.png" ] || fail "no screenshot of $f (emulator lost?)"; done
adb get-state >/dev/null 2>&1 || fail "the emulator stopped during the test"
if grep -E "Uncaught" $S/console.txt | grep -q "appassets"; then fail "JavaScript error in the page"; grep -E "Uncaught" $S/console.txt | head -5; fi
[ $FAILED = 0 ] && echo "OK" >> $S/RESULT.txt
ls -la $S
exit $FAILED
