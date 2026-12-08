#!/usr/bin/env bash
set -euo pipefail

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am start -W -n com.apkstudio.builder/.MainActivity
adb shell uiautomator dump /sdcard/apk-studio-home.xml >/dev/null
if ! adb shell cat /sdcard/apk-studio-home.xml | grep -F 'text="Importuj HTML lub ZIP"' >/dev/null; then
  adb logcat -d -b crash
  echo 'APK Studio did not display the import screen.' >&2
  exit 1
fi
echo 'APK Studio displayed the import screen.'

results=$(adb shell am instrument -w com.apkstudio.builder.test/androidx.test.runner.AndroidJUnitRunner)
printf '%s\n' "$results"
if ! grep -Fq 'OK (1 test)' <<< "$results"; then
  adb logcat -d -b crash
  adb logcat -d -s AndroidRuntime TestRunner ActivityManager
  exit 1
fi

artifact_dir=$(mktemp -d)
trap 'rm -rf "$artifact_dir"' EXIT
apk="$artifact_dir/generated.apk"
adb exec-out run-as com.apkstudio.builder cat files/integration.apk > "$apk"
sdk="${ANDROID_HOME:?}/build-tools/35.0.0"
"$sdk/apksigner" verify "$apk"
"$sdk/zipalign" -c 4 "$apk"
adb install -r "$apk"
adb shell am start -W -n com.apkstudio.integration/com.apkstudio.runtime.WebActivity
for attempt in $(seq 1 12); do
  adb shell uiautomator dump /sdcard/apk-studio-test.xml >/dev/null
  if adb shell cat /sdcard/apk-studio-test.xml | grep -F 'text="APK Studio Test"' >/dev/null; then
    echo 'Generated APK installed and rendered its bundled HTML.'
    exit 0
  fi
  sleep 2
done
echo 'The generated APK did not render the test page.' >&2
exit 1
