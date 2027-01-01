#!/usr/bin/env bash
# Pictures of the prayer-time notification exactly as the app shows it (its own receiver, its own icon and texts):
#  1 while the phone is in use (pop-up at the top), 2 in the notification list, 3 on the lock screen (screen was off)
# Usage: bash ci/notif_shots.sh    (APK in out/, pictures in notif/)
set -u
S=notif; mkdir -p $S; PKG=com.hoxhallarettane.app
shot() { timeout 40 adb emu screenrecord screenshot "$PWD/$S/$1.png" >/dev/null 2>&1
  [ -s "$S/$1.png" ] || { timeout 40 adb shell screencap -p /sdcard/hx.png; timeout 40 adb pull /sdcard/hx.png "$S/$1.png"; } >/dev/null 2>&1 || true; }
adb wait-for-device
for i in $(seq 1 90); do adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1 && break; sleep 3; done
sleep 20
adb root; sleep 6; adb wait-for-device; sleep 5        # root: lets the test call the app's own (private) alarm receiver
adb install -r "$(find out -name Hoxhallaret.apk | head -1)" | tail -1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell settings put system screen_off_timeout 600000
adb shell locksettings set-disabled false 2>/dev/null || true     # a normal (swipe) lock screen, like a real phone
# the same broadcast the alarm sends at prayer time (texts as namazi.js builds them)
cat > n.sh <<'EOF'
am broadcast -n com.hoxhallarettane.app/.PrayerAlarmReceiver --ei id 1 --es title "Akshami 16:16" --es icon akshami --es body "Ezani po thërret · Strugë" --es kicker "EZANI PO THËRRET" --es big "Akshami" --es sub "16:16 · Strugë" --ez vib true --es hash namazi --ez ez true
EOF
cat > d.sh <<'EOF'
am broadcast -n com.hoxhallarettane.app/.PrayerAlarmReceiver --ei id 2 --es title "Dhikri i mbrëmjes" --es icon dhikre --es big "Dhikri i mbrëmjes" --ez vib true --es hash dhikri
EOF
adb push n.sh /data/local/tmp/n.sh >/dev/null; adb push d.sh /data/local/tmp/d.sh >/dev/null; sed 's/mbrëmjes/mëngjesit/g;s/--ei id 2/--ei id 3/' d.sh > e.sh; adb push e.sh /data/local/tmp/e.sh >/dev/null; cat e.sh

adb shell am start -n $PKG/.MainActivity --es startHash kreu --ez noOnb true >/dev/null; sleep 25
adb shell sh /data/local/tmp/n.sh; sleep 1.5; shot 1-duke-perdorur-telefonin
sleep 8; adb shell sh /data/local/tmp/d.sh; sleep 1.5; shot 1b-dhikri; sleep 7; adb shell cmd statusbar expand-notifications; sleep 3; shot 2-lista-e-njoftimeve
# the ezan channel (user 9 Dec 2026): its sound must be res/raw/ezan, and the notification must be playing it
adb shell dumpsys notification noredact > $S/dumpsys.txt 2>&1; grep -n -A6 "namaz_ezan3" $S/dumpsys.txt | head -40 > $S/ezan_channel.txt; grep -n -i "mSoundNotificationKey\|ezan" $S/dumpsys.txt | head -20 >> $S/ezan_channel.txt
adb shell cmd statusbar collapse; sleep 2
adb shell cmd notification cancel_all 2>/dev/null; adb shell service call notification 1 >/dev/null 2>&1
adb shell input keyevent KEYCODE_SLEEP; sleep 6
adb shell sh /data/local/tmp/n.sh; sleep 1; adb shell sh /data/local/tmp/e.sh; sleep 3
adb shell input keyevent KEYCODE_WAKEUP; sleep 4; shot 3-ekrani-i-fikur
adb shell dumpsys notification noredact > $S/dumpsys_lock.txt 2>&1; adb shell dumpsys window policy | grep -i "showing\|keyguard" > $S/lock_state.txt 2>&1
adb shell cmd statusbar expand-notifications; sleep 3; shot 4-lista-ne-ekranin-e-fikur
ls -la $S
