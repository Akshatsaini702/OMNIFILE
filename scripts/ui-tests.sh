#!/bin/bash
# Starts an emulator, installs the release app and runs each UI test on its own, restarting the emulator if it dies.
# Layout matches a Galaxy S24 FE (384 x 832 dp) at fewer pixels, because the GPU is emulated in software.
SDK=${ANDROID_HOME:-$ANDROID_SDK_ROOT}; export PATH=$SDK/cmdline-tools/latest/bin:$SDK/emulator:$SDK/platform-tools:$PATH
IMG="system-images;android-34;google_apis;x86_64"; PKG=com.omnifile.app; mkdir -p out/shots; export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p "$ANDROID_AVD_HOME"
adb() { command timeout -k 5 ${T:-60} adb "$@"; }  # nothing may block the run
 say() { echo "$(date +%T) $*" | tee -a out/run.txt; }
yes | sdkmanager --licenses > /dev/null 2>&1; sdkmanager "platform-tools" "emulator" "$IMG" > out/sdk.txt 2>&1; emulator -version | head -1 >> out/run.txt
echo no | avdmanager create avd -f -n t -k "$IMG" -d pixel_7 >> out/sdk.txt 2>&1
CFG=$ANDROID_AVD_HOME/t.avd/config.ini; printf 'hw.lcd.width=720\nhw.lcd.height=1560\nhw.lcd.density=300\nhw.ramSize=6144\nhw.cpu.ncore=4\ndisk.dataPartition.size=8G\nhw.gpu.enabled=yes\nhw.keyboard=yes\n' >> "$CFG"
N=0
boot() {
  N=$((N+1)); pkill -f qemu-system 2>/dev/null; sleep 2; say "boot $N, gpu $GPU"
  nohup emulator -avd t -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics -camera-back none -gpu $GPU > out/emulator$N.txt 2>&1 &
  T=200 adb wait-for-device || return 1; for i in $(seq 80); do [ "$(T=10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 3; done; sleep 8
  for a in com.google.android.youtube com.google.android.googlequicksearchbox com.google.android.gm com.google.android.apps.messaging; do T=20 adb shell pm disable-user --user 0 $a; done > /dev/null 2>&1
  T=200 adb install -r "$(find apks -name 'app-x86_64-release.apk')" >> out/install.txt 2>&1; T=60 adb install -r -t "$(find apks -name 'uitest-debug-androidTest.apk')" >> out/install.txt 2>&1
  adb shell appops set $PKG MANAGE_EXTERNAL_STORAGE allow; adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS; adb shell settings put secure immersive_mode_confirmations confirmed
  adb shell mkdir -p /sdcard/Download/Samples /sdcard/Download/shots; T=100 adb push engine/src/androidTest/assets/samples/. /sdcard/Download/Samples/ > /dev/null
  T=60 adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null; adb logcat -G 8M; say "ready"
}
alive() { [ "$(T=15 adb shell echo ok 2>/dev/null | tr -d '\r')" = ok ]; }
GPU=${GPU:-swangle_indirect}; boot
# While working on the dev branch, "[ui name|name]" in a commit message runs only those flows. Main always runs them all.
ONLY=.; [ "${GITHUB_REF_NAME:-}" = dev ] && ONLY=$(git log -1 --pretty=%B | sed -n 's/.*\[ui \([^]]*\)\].*/\1/p' | head -1); [ "${ONLY:-.}" = . ] && ONLY=. || say "only $ONLY"
X=1; [ "${GITHUB_REF_NAME:-}" = dev ] && git log -1 --pretty=%B | grep -q "\[three times\]" && X=3
for t in $(for _ in $(seq $X); do grep -oE '@Test fun [a-zA-Z_]+' uitest/src/androidTest/java/com/omnifile/uitest/AppTest.kt | awk '{print $3}' | grep -E "$ONLY"; done); do
  for try in 1 2; do
    alive || { [ $GPU = swiftshader_indirect ] && GPU=swangle_indirect || GPU=swiftshader_indirect; boot || { say "no emulator"; tail -5 out/emulator$N.txt >> out/run.txt; ./scripts/save-results.sh ui running; continue; }; }
    say "test $t, try $try"; adb logcat -c; T=1500 adb shell am instrument -w -e class com.omnifile.uitest.AppTest#$t com.omnifile.uitest.test/androidx.test.runner.AndroidJUnitRunner > out/ui-$t.txt 2>&1
    T=20 adb shell dumpsys gfxinfo $PKG | head -30 > out/gfx-$t.txt
    T=60 adb pull /sdcard/Download/shots out/ > /dev/null 2>&1
    if alive; then T=30 adb logcat -d -s OmniFile:W Choreographer:I AndroidRuntime:E TestRunner:I > out/log-$t.txt; grep -q "^OK" out/ui-$t.txt && { say "  passed$([ $try = 2 ] && echo " on the second try")"; break; } || { say "  FAILED"; cp out/ui-$t.txt out/ui-$t-try$try.txt; [ $try = 2 ] && BAD="$BAD $t"; }; else say "  emulator died"; tail -3 out/emulator$N.txt >> out/run.txt; fi
  done
  ./scripts/save-results.sh ui running
done
T=20 adb shell dumpsys gfxinfo $PKG | head -24 > out/gfx.txt
pkill -f qemu-system
D=$(grep -c "  passed" out/run.txt); say "$D passed, failed:${BAD:- none}"
[ -z "$BAD" ] && [ "$D" -gt 0 ]
