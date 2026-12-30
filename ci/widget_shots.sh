#!/usr/bin/env bash
# The home-screen widget as the phone shows it: icon + name, the system question, the widget, the next prayer (clock moved)
# Usage: bash ci/widget_shots.sh    (APK in out/, pictures in widget/)
set -u
S=widget; mkdir -p $S; PKG=com.hoxhallarettane.app
shot() { timeout 40 adb emu screenrecord screenshot "$PWD/$S/$1.png" >/dev/null 2>&1
  [ -s "$S/$1.png" ] || { timeout 40 adb shell screencap -p /sdcard/hx.png; timeout 40 adb pull /sdcard/hx.png "$S/$1.png"; } >/dev/null 2>&1 || true; }
tap() { # tap the first button whose text matches $1
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml u.xml >/dev/null 2>&1
  python3 - "$1" <<'PY'
import re,sys
s=open('u.xml',encoding='utf-8').read()
for n in re.findall(r'<node [^>]*>',s):
    t=re.search(r' text="([^"]*)"',n)[1] or re.search(r'content-desc="([^"]*)"',n)[1]
    if re.fullmatch(sys.argv[1],t,re.I):
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n)[1]))); open('xy','w').write(f'{(a[0]+a[2])//2} {(a[1]+a[3])//2}'); print('tap',t,a); break
else: open('xy','w').write(''); print('NOT FOUND',sys.argv[1], re.findall(r' text="([^"]+)"',s)[:30])
PY
  [ -s xy ] && adb shell input tap $(cat xy); }
adb wait-for-device
for i in $(seq 1 90); do adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1 && break; sleep 3; done
sleep 25; adb root; sleep 6; adb wait-for-device; sleep 5
adb install -r "$(find out -name Hoxhallaret.apk | head -1)" | tail -1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell settings put system screen_off_timeout 1800000; adb shell settings put system time_12_24 24
adb shell settings put global auto_time 0; adb shell settings put global auto_time_zone 0; adb shell setprop persist.sys.timezone Europe/Skopje; adb shell service call alarm 3 s16 Europe/Skopje >/dev/null 2>&1
adb shell date 122413002026.00 >/dev/null; adb shell am broadcast -a android.intent.action.TIME_SET >/dev/null 2>&1; sleep 2; adb shell date
adb logcat -c
adb shell am start -n $PKG/.MainActivity --es startHash namazi --ez noOnb true --ez pinWidget true >/dev/null; sleep 32
adb shell pidof $PKG >/dev/null || { echo "app gone (Play services update), again"; adb shell am start -n $PKG/.MainActivity --es startHash namazi --ez noOnb true --ez pinWidget true >/dev/null; sleep 32; }
shot 1-pyetja; for i in 1 2 3 4; do rm -f xy; tap 'Add automatically'; [ -s xy ] || tap 'Add to home screen'; [ -s xy ] && break; sleep 4; done; sleep 5
adb shell input keyevent KEYCODE_HOME; sleep 4; shot 2-ne-ekran
adb shell date 122413572026.50 >/dev/null; adb shell am broadcast -a android.intent.action.TIME_SET >/dev/null 2>&1; sleep 5; shot 3-ikindia-afer; sleep 14; shot 4-pas-ikindise
adb shell date 122422102026.00 >/dev/null; adb shell am broadcast -a android.intent.action.TIME_SET >/dev/null 2>&1; sleep 5; shot 5-naten
# with the "Alarms & reminders" permission: the countdown turns by itself at the exact second
adb shell appops set $PKG SCHEDULE_EXACT_ALARM allow 2>/dev/null; adb shell date 122413572026.50 >/dev/null; adb shell am broadcast -a android.intent.action.TIME_SET >/dev/null 2>&1; sleep 5; shot 6-me-leje-para; sleep 14; shot 7-me-leje-pas
# ayah / hadith (user 30 Dec 2026): quiet reminder on the lock screen + its own widget
adb shell locksettings set-disabled false 2>/dev/null || true
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es startHash kreu --ez noOnb true --ez pinAyah true >/dev/null; sleep 34
shot a1-pyetja; for i in 1 2 3 4; do rm -f xy; tap 'Add automatically'; [ -s xy ] || tap 'Add to home screen'; [ -s xy ] && break; sleep 4; done; sleep 5
adb shell input keyevent KEYCODE_HOME; sleep 4; shot a2-ajeti-ne-ekran
adb shell cmd statusbar expand-notifications; sleep 3; shot a3-lista; adb shell cmd statusbar collapse; sleep 1
adb shell input keyevent KEYCODE_SLEEP; sleep 4; adb shell input keyevent KEYCODE_WAKEUP; sleep 4; shot a4-ekrani-i-mbyllur
adb shell input keyevent KEYCODE_MENU; adb shell wm dismiss-keyguard; sleep 2
# three hours later another text comes by itself
adb shell date 122417302026.00 >/dev/null; adb shell am broadcast -a android.intent.action.TIME_SET >/dev/null 2>&1; sleep 6; adb shell input keyevent KEYCODE_HOME; sleep 3; shot a5-pas-3-oreve
# the icon as the phone really draws it: list of all apps (the ring in the bottom row is the Pixel launcher's own "suggested app" mark)
adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell input swipe 540 1700 540 300 250; sleep 5; shot 8-lista
adb shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$PKG >/dev/null; sleep 5; shot 9-info
adb shell dumpsys appwidget 2>/dev/null | grep -i -A4 "hoxhallar" | head -40 | tee $S/appwidget.txt
adb logcat -d > $S/logcat.txt; grep -E "HXWIDGET|FATAL|Error inflating|RemoteViews" $S/logcat.txt | head -20
ls -la $S
