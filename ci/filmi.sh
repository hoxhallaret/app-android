#!/usr/bin/env bash
# Short film for the foreground service declaration: Play is pressed, the notification with its buttons, the app in the background,
# the locked screen, back in the app, Stop
set -u
S=film; mkdir -p $S; PKG=com.hoxhallarettane.app
adb wait-for-device; for i in $(seq 1 90); do adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1 && break; sleep 3; done; sleep 15
adb install -r "$(find out -name Hoxhallaret.apk | head -1)" | tail -1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell settings put system show_touches 1; adb shell settings put system screen_off_timeout 600000
adb shell am start -n $PKG/.MainActivity --es startHash kreu --ez noOnb true --es rz 67 >/dev/null; sleep 45
P="237 1940"; X="967 1940"                      # play/pause and close of the player on a pixel_6 (1080x2400)
shot() { adb shell screencap -p /sdcard/a.png; adb pull /sdcard/a.png $S/$1.png >/dev/null; }
state() { echo "$1 $(adb shell dumpsys media_session | grep -A14 hoxhallaret | grep -o 'state=PlaybackState {state=[A-Z0-9_()]*' | head -1) fg=$(adb shell dumpsys activity services $PKG | grep -c 'isForeground=true')" | tee -a $S/log.txt; }
adb shell input tap $P; sleep 5; state paused; shot 0
adb shell screenrecord --time-limit 75 --bit-rate 6000000 /sdcard/v1.mp4 & sleep 4
adb shell input tap $P; sleep 9; state pressed-play; shot 1
adb shell cmd statusbar expand-notifications; sleep 6; shot 2; adb shell cmd statusbar collapse; sleep 2
adb shell input keyevent KEYCODE_HOME; sleep 5; state home; shot 3
adb shell cmd statusbar expand-notifications; sleep 6; shot 4; adb shell cmd statusbar collapse; sleep 2
adb shell pkill -INT screenrecord; sleep 3; adb pull /sdcard/v1.mp4 $S/v1.mp4 >/dev/null
adb shell input keyevent KEYCODE_SLEEP; sleep 6; state screen-off
adb shell input keyevent KEYCODE_WAKEUP; sleep 2
adb shell screenrecord --time-limit 60 --bit-rate 6000000 /sdcard/v2.mp4 & sleep 6; shot 5; state locked
adb shell wm dismiss-keyguard; sleep 2; adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 6; shot 6
adb shell input tap $X; sleep 4; state stopped; adb shell cmd statusbar expand-notifications; sleep 5; shot 7; adb shell cmd statusbar collapse; sleep 1
adb shell pkill -INT screenrecord; sleep 3; adb pull /sdcard/v2.mp4 $S/v2.mp4 >/dev/null
cat $S/log.txt; ls -la $S
