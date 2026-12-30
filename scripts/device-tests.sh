#!/bin/bash
# Runs on the CI runner with one emulator attached. Collects everything under out/.
mkdir -p out; adb root; adb wait-for-device; adb shell settings put global window_animation_scale 1; adb shell settings put secure immersive_mode_confirmations confirmed
ENG=$(find apks -name 'engine-debug-androidTest.apk'); UI=$(find apks -name 'uitest-debug-androidTest.apk'); APP=$(find apks -name 'app-x86_64-release.apk')
adb install -r -t "$ENG" > out/install.txt 2>&1
timeout 1500 adb shell am instrument -w ${1:+$1} com.omnifile.engine.test/androidx.test.runner.AndroidJUnitRunner > out/engine.txt 2>&1
adb pull /sdcard/Android/data/com.omnifile.engine.test/files/t/report out/report > /dev/null 2>&1; adb logcat -d -s route:W OmniFile:W AndroidRuntime:E > out/engine-log.txt; adb uninstall com.omnifile.engine.test > /dev/null
adb install -r "$APP" >> out/install.txt 2>&1; adb shell appops set com.omnifile.app MANAGE_EXTERNAL_STORAGE allow; adb shell pm grant com.omnifile.app android.permission.POST_NOTIFICATIONS
adb shell mkdir -p /sdcard/Download/Samples /sdcard/Pictures; adb push engine/src/androidTest/assets/samples/. /sdcard/Download/Samples/ > /dev/null; adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null
adb install -r -t "$UI" >> out/install.txt 2>&1; adb logcat -c
timeout 2100 adb shell am instrument -w com.omnifile.uitest.test/androidx.test.runner.AndroidJUnitRunner > out/ui.txt 2>&1
adb pull /sdcard/Android/data/com.omnifile.uitest.test/files/shots out/shots > /dev/null 2>&1; adb logcat -d -s OmniFile:W AndroidRuntime:E ActivityManager:E > out/ui-log.txt; adb shell dumpsys gfxinfo com.omnifile.app | head -40 > out/gfx.txt
for f in out/shots/*.png; do convert "$f" -quality 80 "${f%.png}.jpg" && rm "$f"; done; ls -la out/shots | wc -l; tail -5 out/engine.txt out/ui.txt; true
