#!/bin/bash
# Runs on the CI runner with one emulator attached. $1 is "engine" or "ui". Everything is collected under out/.
mkdir -p out; adb root; adb wait-for-device; adb logcat -G 16M; adb shell settings put secure immersive_mode_confirmations confirmed
if [ "$1" = engine ]; then
  adb install -r -t "$(find apks -name 'engine-debug-androidTest.apk')" > out/install.txt 2>&1
  timeout 2700 adb shell am instrument -w com.omnifile.engine.test/androidx.test.runner.AndroidJUnitRunner > out/engine.txt 2>&1
  adb pull /sdcard/Android/data/com.omnifile.engine.test/files/t/report out/report > /dev/null 2>&1
  adb logcat -d -s route:W AndroidRuntime:E TestRunner:I > out/log.txt
else
  exec ./scripts/ui-tests.sh
  # "OK (n tests)" is printed only when every test passed.
  grep -q "^OK (" out/engine.txt || { echo "Engine tests failed"; exit 1; }
fi
