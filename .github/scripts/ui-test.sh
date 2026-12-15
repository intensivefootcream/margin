#!/usr/bin/env bash
# Runs Margin on an emulator shaped like a 10.3" e-ink tablet, takes screenshots of
# every page with sample data, then taps around randomly and fails on any crash.
set -u
APK=app/build/outputs/apk/debug/app-debug.apk
mkdir -p shots
adb shell wm size 1240x1654
adb shell wm density 213
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r "$APK"
adb shell cmd package set-home-activity app.margin/.MainActivity
adb logcat -c

shot() { sleep "${2:-4}"; adb exec-out screencap -p > "shots/$1.png"; echo "took $1"; }

adb shell am start -n app.margin/.MainActivity --ez demo true --es tab home
shot home 6
for t in read write focus ask apps; do
  adb shell am start -n app.margin/.MainActivity --es tab $t
  shot $t
done
adb shell am start -n app.margin/.MainActivity --es tab home --es open journal
shot journal
adb shell input keyevent KEYCODE_BACK
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings
shot settings
adb shell input keyevent KEYCODE_BACK
adb shell am start -n app.margin/.AskActivity -a android.intent.action.PROCESS_TEXT -t text/plain --es android.intent.extra.PROCESS_TEXT "Deep_work_is_rare_and_valuable"
shot askmargin
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_HOME
sleep 2

echo "== monkey =="
adb shell monkey -p app.margin -s 42 --throttle 120 --pct-syskeys 0 --pct-appswitch 0 \
  --ignore-security-exceptions -v 1500 > monkey.txt 2>&1
tail -5 monkey.txt

adb logcat -d > logcat.txt
grep -n -A 40 "FATAL EXCEPTION" logcat.txt | grep -B2 -A40 "Process: app.margin" > crash.txt || true

for f in shots/*.png; do
  echo "SHOT $(basename "$f" .png) $(base64 -w0 "$f")"
done

if [ -s crash.txt ] || grep -q "CRASH: app.margin" monkey.txt; then
  echo "== CRASH =="
  cat crash.txt
  grep -A 30 "CRASH" monkey.txt | head -60
  exit 1
fi
echo "No crashes."
