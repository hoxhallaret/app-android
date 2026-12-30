#!/usr/bin/env bash
# The recitation with the screen off: surah after surah by itself, sleeping phone, buttons of the car (media keys)
set -u
S=rz; mkdir -p $S; PKG=com.hoxhallarettane.app
adb wait-for-device; for i in $(seq 1 90); do adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1 && break; sleep 3; done; sleep 15
adb install -r "$(find out -name Hoxhallaret.apk | head -1)" | tail -1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb logcat -c; adb shell am start -n $PKG/.MainActivity --es startHash kreu --ez noOnb true --es rz 113 >/dev/null; sleep 24
adb shell screencap -p /sdcard/a.png; adb pull /sdcard/a.png $S/1-luan.png >/dev/null
adb shell cmd statusbar expand-notifications; sleep 3; adb shell screencap -p /sdcard/a.png; adb pull /sdcard/a.png $S/2-njoftimi.png >/dev/null; adb shell cmd statusbar collapse
adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell input keyevent KEYCODE_SLEEP; sleep 2
adb shell dumpsys battery unplug; adb shell dumpsys deviceidle force-idle | tail -1
echo "SCREEN OFF $(adb shell dumpsys power | grep -m1 mWakefulness)" | tee $S/log.txt
sleep 110
adb shell dumpsys activity services $PKG | grep -i "isForeground\|PlayService" | head -4 >> $S/log.txt
adb shell dumpsys media_session | grep -A14 "hoxhallaret" | grep -i "state=\|active=\|description" | head -5 >> $S/log.txt
echo "KEYS" >> $S/log.txt
for k in KEYCODE_MEDIA_PAUSE KEYCODE_MEDIA_PLAY KEYCODE_MEDIA_NEXT KEYCODE_MEDIA_PREVIOUS; do adb shell input keyevent $k; sleep 5; done
adb shell input keyevent KEYCODE_WAKEUP; sleep 3; adb shell screencap -p /sdcard/a.png; adb pull /sdcard/a.png $S/3-ekrani-i-kycur.png >/dev/null
adb logcat -d -v time | grep "HXRZ" >> $S/log.txt; adb logcat -d | grep -A12 "FATAL EXCEPTION" | grep -A12 hoxhallar > $S/crash.txt
cat $S/log.txt; echo CRASH; cat $S/crash.txt
