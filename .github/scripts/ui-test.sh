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
adb shell settings put secure immersive_mode_confirmations confirmed
adb install -r "$APK"
adb shell cmd package set-home-activity app.margin/.MainActivity
adb logcat -c

# A local calendar with a few events today, so Home can show its Schedule.
adb shell pm grant app.margin android.permission.READ_CALENDAR
adb shell "content insert --uri 'content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=demo&account_type=LOCAL' --bind account_name:s:demo --bind account_type:s:LOCAL --bind name:s:Demo --bind calendar_displayName:s:Demo --bind calendar_color:i:255 --bind calendar_access_level:i:700 --bind ownerAccount:s:demo --bind visible:i:1 --bind sync_events:i:1"
CAL=$(adb shell content query --uri content://com.android.calendar/calendars --projection _id | grep -o '_id=[0-9]*' | tail -1 | cut -d= -f2)
NOW=$(adb shell date +%s | tr -d '\r')
DAY=$(( NOW - NOW % 86400 ))
ev() { # title, start hour (UTC, may be fractional *4), minutes
  local s=$(( (DAY + $2 * 900) * 1000 )) e=$(( (DAY + $2 * 900 + $3 * 60) * 1000 ))
  adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$CAL --bind title:s:'$1' --bind dtstart:l:$s --bind dtend:l:$e --bind eventTimezone:s:UTC"
}
H=$(( (NOW % 86400) / 900 ))  # quarter-hours since midnight
ev "Seminar on attention and memory" $(( H - 6 )) 60
ev "Lunch with Jonas" $(( H + 8 )) 45
ev "Call with the editor" $(( H + 20 )) 30
adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$CAL --bind title:s:'Library books due' --bind dtstart:l:$(( DAY * 1000 )) --bind dtend:l:$(( (DAY + 86400) * 1000 )) --bind allDay:i:1 --bind eventTimezone:s:UTC"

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
echo "== pen journal and pen box =="
tapdesc() { # taps the view whose content description is $1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep "content-desc=\"$1\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]*' | tr '\n' ' ')
  set -- $b
  if [ $# -ge 4 ]; then adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); else echo "no view for that description"; fi
}
adb shell am start -n app.margin/.MainActivity --es tab home --ez penJournal true --es open journal
sleep 4
adb shell input stylus swipe 300 700 700 760 400
adb shell input stylus swipe 300 800 900 820 400
shot penjournal 3
tapdesc Pen
shot penmenu 3
tapdesc Blue
tapdesc Bold
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input stylus swipe 300 950 900 980 400
tapdesc Highlighter
adb shell input stylus swipe 280 760 720 760 400
shot penblue 3
tapdesc Undo
tapdesc Undo
shot penundo 3
tapdesc Redo
tapdesc Eraser
adb shell input stylus swipe 280 700 900 1000 400
shot penerase 3
adb shell input keyevent KEYCODE_BACK
adb shell am start -n app.margin/.MainActivity --es tab home --ez penJournal false
sleep 2
echo "== updates =="
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section about
sleep 3
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
B=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep 'text="Check for updates"' | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]*' | tr '\n' ' ')
set -- $B
if [ $# -ge 4 ]; then adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); fi
shot aboutcheck 1
shot aboutchecked 5
adb shell input keyevent KEYCODE_BACK
curl -s -m 20 -H "Accept: application/vnd.github+json" https://api.github.com/repos/intensivefootcream/margin/releases/latest | grep -o '"tag_name": *"[^"]*"\|"browser_download_url": *"[^"]*apk"'
echo "== Open Library from the runner (API shape check) =="
curl -s -m 20 "https://openlibrary.org/search.json?limit=2&fields=cover_i&q=Thinking+Fast+and+Slow" | head -c 300; echo
curl -s -m 20 -o /dev/null -w "cover http %{http_code} %{size_download} bytes\n" -L "https://covers.openlibrary.org/b/id/8231856-M.jpg"
adb shell am start -n app.margin/.MainActivity --es tab home --es open handpad
shot handpad
tapdesc Red
tapdesc Eraser
shot handpadtools 3
tapdesc Undo
shot handpadundo 3
adb shell input keyevent KEYCODE_BACK
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings
shot settings
adb shell input keyevent KEYCODE_BACK
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section home
shot settingshome
adb shell input keyevent KEYCODE_BACK
for sec in today reading writing permissions screen gestures ai about; do
  adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section $sec
  shot settings$sec
  adb shell input keyevent KEYCODE_BACK
done
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section tasks
shot settingstasks
adb shell input keyevent KEYCODE_BACK
for pg in 0 1 2 5 6; do
  adb shell am start -n app.margin/.MainActivity --es tab home --es open tour --ei page $pg
  shot tour$pg
  adb shell input keyevent KEYCODE_BACK
done
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section ai
shot settingsai
adb shell input keyevent KEYCODE_BACK
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section look
shot settingslook
adb shell input keyevent KEYCODE_BACK
for th in clay mono; do
  adb shell am start -n app.margin/.MainActivity --es tab home --es theme $th
  shot home$th
  adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section look
  shot look$th
  adb shell input keyevent KEYCODE_BACK
done
adb shell am start -n app.margin/.MainActivity --es tab focus --es theme clay
shot focusclay
adb shell am start -n app.margin/.MainActivity --es tab home --es theme paper
sleep 2

echo "== hide Android's bar =="
adb shell am start -n app.margin/.MainActivity --es tab home --ez hideNav true
shot homehidenav 5
adb shell am start -n app.margin/.MainActivity --es tab home --ez hideTop false
shot hometopbar 5
adb shell am start -n app.margin/.MainActivity --es tab home --ez hideTop true
sleep 2
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section screen
shot settingshomehide
adb shell input keyevent KEYCODE_BACK
sleep 2

echo "== gestures =="
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section gestures
shot settingsgest
adb shell input keyevent KEYCODE_BACK
adb shell am start -n app.margin/.MainActivity --es tab write
sleep 3
# Swipe down pulls the notification shade (no helper needed now).
adb shell input swipe 700 600 700 1200 200
shot gestshade 3
adb shell cmd statusbar collapse
sleep 2
adb shell input swipe 700 1200 700 600 200
shot gestup 3
# Lock off: a double-tap asks to allow the screen lock.
adb shell am start -n app.margin/.MainActivity --es tab home
sleep 3
adb shell "input tap 40 1000 & sleep 0.12; input tap 40 1000"
shot gestnolock 3
adb shell input keyevent KEYCODE_BACK
# Lock on (device admin): a double-tap locks.
adb shell dpm set-active-admin app.margin/.LockAdmin || true
sleep 2
adb shell am start -n app.margin/.MainActivity --es tab home
sleep 3
adb shell "input tap 40 1000 & sleep 0.12; input tap 40 1000"
shot gestlock 3
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
sleep 2
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section gestures
shot settingsgeston
adb shell input keyevent KEYCODE_BACK
adb shell am start -n app.margin/.MainActivity --es tab home --es open settings --es section permissions
shot settingsperm2
adb shell input keyevent KEYCODE_BACK
adb shell dpm remove-active-admin app.margin/.LockAdmin || true
sleep 2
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
