#!/bin/bash
# Runs on the CI runner with one emulator attached. $1 is "engine" or "ui". Everything is collected under out/.
mkdir -p out; adb root; adb wait-for-device; adb shell settings put secure immersive_mode_confirmations confirmed
if [ "$1" = engine ]; then
  adb install -r -t "$(find apks -name 'engine-debug-androidTest.apk')" > out/install.txt 2>&1
  timeout 1800 adb shell am instrument -w com.omnifile.engine.test/androidx.test.runner.AndroidJUnitRunner > out/engine.txt 2>&1
  adb pull /sdcard/Android/data/com.omnifile.engine.test/files/t/report out/report > /dev/null 2>&1
  adb logcat -d -s route:W AndroidRuntime:E TestRunner:I > out/log.txt
else
  # The Galaxy S24 FE's layout size (384 x 832 dp) at fewer pixels, because this GPU is emulated in software.
  adb shell wm size 720x1560; adb shell wm density 300; for a in com.google.android.youtube com.google.android.googlequicksearchbox com.google.android.gm; do adb shell pm disable-user --user 0 $a; done > /dev/null 2>&1
  adb install -r "$(find apks -name 'app-x86_64-release.apk')" > out/install.txt 2>&1
  adb shell appops set com.omnifile.app MANAGE_EXTERNAL_STORAGE allow; adb shell pm grant com.omnifile.app android.permission.POST_NOTIFICATIONS
  adb shell mkdir -p /sdcard/Download/Samples /sdcard/Pictures; adb push engine/src/androidTest/assets/samples/. /sdcard/Download/Samples/ > /dev/null
  adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null
  adb install -r -t "$(find apks -name 'uitest-debug-androidTest.apk')" >> out/install.txt 2>&1; adb logcat -G 8M; adb logcat -c
  # First look: how long does the home screen take to draw, and is the phone still answering?
  { date +%T; timeout 60 adb shell am start -W -n com.omnifile.app/.MainActivity; date +%T; for i in 1 2 3; do sleep 4; timeout 40 adb exec-out screencap -p > out/first$i.png; date +%T; done; timeout 20 adb shell top -n 1 -b | head -14; timeout 20 adb shell dumpsys gfxinfo com.omnifile.app | head -30; } > out/first.txt 2>&1
  timeout 30 adb logcat -d > out/first-log.txt
  (while sleep 60; do timeout 30 adb pull /sdcard/Download/shots out/shots > /dev/null 2>&1; done) & PULL=$!
  timeout 1700 adb shell am instrument -w -r com.omnifile.uitest.test/androidx.test.runner.AndroidJUnitRunner > out/ui.txt 2>&1
  kill $PULL; timeout 30 adb pull /sdcard/Android/data/com.omnifile.uitest.test/files out/notes > /dev/null 2>&1; timeout 60 adb pull /sdcard/Download/shots out/shots > /dev/null 2>&1
  timeout 30 adb logcat -d -s OmniFile:W AndroidRuntime:E ActivityManager:E TestRunner:I > out/log.txt; timeout 20 adb shell dumpsys gfxinfo com.omnifile.app | head -40 > out/gfx.txt
  for f in out/shots/*.png out/first*.png; do convert "$f" -quality 80 "${f%.png}.jpg" && rm "$f"; done
fi
true
