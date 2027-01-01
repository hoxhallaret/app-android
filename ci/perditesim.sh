#!/bin/bash
# An OLD app (the one in Google Play) is installed and opened twice: does it take the newest page from the site by itself?
PKG=com.hoxhallarettane.app; mkdir -p shots; adb root; sleep 4; adb wait-for-device
adb install -r "$(find out -name Hoxhallaret.apk | head -1)" | tail -1
adb shell dumpsys package $PKG | grep -m1 versionCode; adb shell dumpsys package com.google.android.webview | grep -m1 versionName
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null
D=/data/data/$PKG/files/live
adb shell am start -n $PKG/.MainActivity >/dev/null
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do sleep 5; adb shell ls $D/index.html 2>/dev/null | grep -q index && { echo "UPDATE SAVED after about $((i*5)) s"; break; }; done
adb exec-out screencap -p > shots/1-hapja-e-pare.png
adb shell ls $D/index.html 2>/dev/null | grep -q index || { echo "RESULT NO UPDATE IN 60 s"; exit 1; }   # 1 Jan 2027: "OK" used to be written also when it came too late
adb shell "ls $D/f | wc -l; grep -o 'p5.js?v=[0-9]*' $D/index.html"
adb shell am force-stop $PKG; sleep 2; adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 15; adb exec-out screencap -p > shots/2-hapja-e-dyte.png
adb shell ls $D/index.html | grep -q index && echo "RESULT OK" || { echo "RESULT NO UPDATE"; exit 1; }
