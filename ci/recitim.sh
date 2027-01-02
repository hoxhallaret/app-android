#!/usr/bin/env bash
# The recitation with the screen off: surah after surah by itself, sleeping phone, buttons of the car (media keys)
set -u
S=rz; mkdir -p $S; PKG=com.hoxhallarettane.app
adb wait-for-device; for i in $(seq 1 90); do adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1 && break; sleep 3; done; sleep 15
adb install -r "$(find out -name Hoxhallaret.apk | head -1)" | tail -1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
# play and stop at once, 12 times: the app must stay open and no service may stay behind
adb logcat -c; adb shell am start -n $PKG/.MainActivity --ez noOnb true --ez rzFlash true >/dev/null; sleep 40
echo "FLASH app open (want a number): $(adb shell pidof $PKG) | stops that waited: $(adb logcat -d | grep -c 'stop waits') | crashes (want 0): $(adb logcat -d | grep -c 'FATAL EXCEPTION\|DidNotStartInTime\|did not then call') | services left (want 0): $(adb shell dumpsys activity services $PKG | grep -c 'ServiceRecord.*PlayService')" | tee $S/flash.txt
adb shell am force-stop $PKG; sleep 2
adb shell screenrecord --time-limit 58 --bit-rate 4000000 /sdcard/v.mp4 &   # short film: starts, notification, app in the background
adb logcat -c; adb shell am start -n $PKG/.MainActivity --es startHash kreu --ez noOnb true --es rz 113 >/dev/null; sleep 24
adb shell screencap -p /sdcard/a.png; adb pull /sdcard/a.png $S/1-luan.png >/dev/null
adb shell cmd statusbar expand-notifications; sleep 3; adb shell screencap -p /sdcard/a.png; adb pull /sdcard/a.png $S/2-njoftimi.png >/dev/null; adb shell cmd statusbar collapse
adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell input keyevent KEYCODE_SLEEP; sleep 2
adb shell dumpsys battery unplug; adb shell dumpsys deviceidle force-idle | tail -1
echo "SCREEN OFF $(adb shell dumpsys power | grep -m1 mWakefulness)" | tee $S/log.txt
sleep 110
adb shell dumpsys activity services $PKG | grep -i "isForeground\|PlayService" | head -4 >> $S/log.txt
adb shell dumpsys media_session | grep -A14 "hoxhallaret" | grep -i "state=\|active=\|description" | head -5 >> $S/log.txt
adb shell dumpsys media_session > $S/session.txt; adb shell dumpsys audio | grep -i -A12 "playback activity\|players:" | head -40 >> $S/session.txt
mark() { adb shell log -t HXRZ "'--- $1'"; }
for k in KEYCODE_MEDIA_PAUSE KEYCODE_MEDIA_PLAY KEYCODE_MEDIA_NEXT KEYCODE_MEDIA_PREVIOUS; do mark "key $k"; adb shell input keyevent $k; sleep 6; done
for k in pause play next previous; do mark "dispatch $k"; adb shell "cmd media_session dispatch $k 2>/dev/null || media dispatch $k" >/dev/null 2>&1; sleep 6; done
adb shell input keyevent KEYCODE_WAKEUP; sleep 3; adb shell screencap -p /sdcard/a.png; adb pull /sdcard/a.png $S/3-ekrani-i-kycur.png >/dev/null
adb shell cmd statusbar expand-notifications; sleep 3; adb shell screencap -p /sdcard/a.png; adb pull /sdcard/a.png $S/4-njoftimi-pas.png >/dev/null; adb shell cmd statusbar collapse
mark "awake key pause"; adb shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 5
# the screen stays on while the Qur'an plays (user 30 Dec 2026), and goes dark by itself when it is stopped
adb shell settings put global stay_on_while_plugged_in 0; adb shell settings put system screen_off_timeout 15000
adb shell wm dismiss-keyguard; sleep 2; adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4; adb shell input keyevent KEYCODE_MEDIA_PLAY; sleep 40
echo "PLAYS 40 s, phone's own limit 15 s (want Awake): $(adb shell dumpsys power | grep -m1 mWakefulness=)" >> $S/log.txt
adb shell screencap -p /sdcard/a.png; adb pull /sdcard/a.png $S/5-ndezur.png >/dev/null
adb shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 45
echo "STOPPED 45 s (want Asleep or Dozing): $(adb shell dumpsys power | grep -m1 mWakefulness=)" >> $S/log.txt
adb pull /sdcard/v.mp4 $S/video.mp4 >/dev/null
adb logcat -d -v time | grep -i "MediaSession\|MediaButton" | tail -60 > $S/ms.txt
adb logcat -d -v time | grep "HXRZ" >> $S/log.txt; adb logcat -d | grep -A12 "FATAL EXCEPTION" | grep -A12 hoxhallar > $S/crash.txt
cat $S/flash.txt $S/log.txt; echo CRASH; cat $S/crash.txt
