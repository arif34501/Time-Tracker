#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell svc wifi disable
adb shell svc data disable
for step in step1_offlineAndAddTask step2_persistBackupRestore; do
  adb shell am instrument -w -e class "com.ariful.tracker.TrackerTest#$step" \
    com.ariful.tracker.test/androidx.test.runner.AndroidJUnitRunner | tee "$step.log"
  grep -q "OK (1 test)" "$step.log"
  adb shell am force-stop com.ariful.tracker
done
