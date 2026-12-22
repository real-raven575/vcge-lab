#!/usr/bin/env bash
# Smoke test on an emulator: install Helper Launcher, make it the home app, press Home, walk the welcome, Full,
# All apps, Easy and Settings screens, and fail if the app crashed or a screen did not show. Screenshots go to $2.
set -euo pipefail
APK="$1"
SHOTS="${2:-shots}"
PKG=com.herdofhelpers.helperlauncher.proto
HOME_ACT="$PKG/com.herdofhelpers.helperlauncher.HomeActivity"
mkdir -p "$SHOTS"
# On any failure: what crashed, what the app logged, and what Android did with the taps.
diagnose() {
  echo "--- focused window ---"; adb shell dumpsys window | tr -d '\r' | grep -E "mCurrentFocus|mFocusedApp" || true
  echo "--- crash buffer ---"; adb logcat -d -b crash | tail -60 || true
  echo "--- app and system log ---"
  adb logcat -d | grep -v AppsFilter | grep -iE "HLTEST|helperlauncher|AndroidRuntime|InputDispatcher|ActivityTaskManager" | tail -80 || true
  shot fail-screen
}
trap diagnose ERR

step() { echo; echo "=== $* ==="; }
shot() { adb exec-out screencap -p > "$SHOTS/$1.png" || true; }
screen_xml() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb shell cat /sdcard/ui.xml | tr -d '\r'; }
# Fails unless some text or description on screen contains $1.
expect() {
  for i in 1 2 3 4 5; do
    local xml; xml=$(screen_xml)
    if grep -q -- "$1" <<<"$xml"; then echo "OK: on screen: $1"; return 0; fi
    sleep 2
  done
  echo "::error::Not on screen: $1"; diagnose; screen_xml | tr '>' '\n' | grep -oE '(text|content-desc)="[^"]+"' | head -40; exit 1
}
# Android drops a tap sent before the window has input focus (both failed runs on PR #99 lost the very first tap
# after Home, with no click logged by the app). Wait until a Helper Launcher window is focused before tapping.
wait_focus() {
  local f=""
  for i in $(seq 1 20); do
    f=$(adb shell dumpsys window | tr -d '\r' | grep -m1 "mCurrentFocus" || true)
    if grep -q "helperlauncher" <<<"$f"; then return 0; fi
    sleep 1
  done
  echo "Focused window is not Helper Launcher: $f"
}
# Taps the middle of the first element whose text or description contains $1.
tap() {
  wait_focus
  local b xml
  # The home screen redraws when Android reports app changes; a dump taken mid-redraw can miss the target, so look
  # again for up to 5 seconds (CI run 49061031646). The target must still really be there to pass.
  for _ in 1 2 3 4 5; do
    xml=$(screen_xml)
    b=$(tr '>' '\n' <<<"$xml" | grep -E "(text|content-desc)=\"[^\"]*$1" | head -1 \
      | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | tr -c '0-9\n' ' ' || true)
    read -r X1 Y1 X2 Y2 <<<"$b"
    [[ -n "${Y2:-}" && "$Y2" -gt "$Y1" ]] && break
    sleep 1
  done
  [[ -n "${Y2:-}" ]] || { echo "::error::Nothing to tap for: $1"; diagnose; exit 1; }
  echo "tap \"$1\" at $(((X1+X2)/2)),$(((Y1+Y2)/2))"
  adb shell input tap $(((X1+X2)/2)) $(((Y1+Y2)/2))
}
# Press and hold (ms) on the first element whose text or description contains $1.
hold() {
  wait_focus
  local b; b=$(screen_xml | tr '>' '\n' | grep -E "(text|content-desc)=\"[^\"]*$1" | head -1 \
    | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | tr -c '0-9\n' ' ' || true)
  read -r X1 Y1 X2 Y2 <<<"$b"
  [[ -n "${Y2:-}" ]] || { echo "::error::Nothing to hold for: $1"; diagnose; exit 1; }
  echo "hold \"$1\" at $(((X1+X2)/2)),$(((Y1+Y2)/2)) for $2 ms"
  adb shell input swipe $(((X1+X2)/2)) $(((Y1+Y2)/2)) $(((X1+X2)/2)) $(((Y1+Y2)/2)) "$2"
}
no_crash() {
  local crashes; crashes=$(adb logcat -d -b crash || true)
  if grep -q "$PKG" <<<"$crashes"; then
    echo "::error::Helper Launcher crashed"; diagnose; exit 1
  fi
}

step "1 of 9: install"
adb install -r -g "$APK"
adb logcat -c; adb logcat -b crash -c || true

step "2 of 9: make Helper Launcher the home app and press Home"
adb shell cmd role add-role-holder android.app.role.HOME "$PKG" 0 || adb shell cmd package set-home-activity "$HOME_ACT"
sleep 2
adb shell input keyevent KEYCODE_HOME
sleep 3
TOP=$(adb shell dumpsys activity activities | tr -d '\r' | grep -E "topResumedActivity|mResumedActivity" || true)
echo "$TOP"
grep -q "HomeActivity" <<<"$TOP"
expect "Welcome to Helper Launcher"
shot 1-welcome
no_crash

step "3 of 9: choose Full, like a person would"
tap "Full: all my apps"
sleep 2
expect "All apps"
shot 2-full-home
no_crash

step "4 of 9: open All apps and search"
tap "All apps"
sleep 2
expect "Search apps"
shot 3-all-apps
tap "Search apps"
sleep 1
adb shell input text "set"
sleep 2
expect "Settings"
shot 4-search
no_crash

step "5 of 9: Home closes the drawer"
adb shell input keyevent KEYCODE_HOME
sleep 2
expect "Good "
no_crash

step "6 of 9: Easy preview (big buttons)"
adb shell am start -W -n "$HOME_ACT" --es previewMode easy
sleep 2
expect "Phone"
shot 5-easy-home
# First tap of an Easy button asks once which app it should open (raven575 12-16). Cancel keeps it unasked.
tap "Camera"
sleep 2
expect "Which app should Camera open"
shot 5b-which-app
adb shell input keyevent KEYCODE_BACK
sleep 1
expect "Phone"
no_crash

step "7 of 9: Settings open locked"
tap "Settings"
sleep 2
expect "Locked: hold here to unlock"
# raven575's phone showed the mouse note on a touch screen (12-12); a touch screen must get the touch note.
expect "Tap a setting to change it"
shot 6-settings-locked
# Hold the lock like a finger (0.6 s, no movement): the dial-style lock opens at 0.25 s, while the finger is down.
hold "Locked: hold here to unlock" 600
sleep 1
expect "Settings unlocked"
shot 6b-settings-unlocked
no_crash
# Connect a computer (raven575 12-22): unlocked Settings opens the guide; Android 14 gets the Wi-Fi steps.
read -r SW SH <<<"$(adb shell wm size | tr -d '\r' | grep -o '[0-9]*x[0-9]*' | tail -1 | tr x ' ')"
for _ in $(seq 1 12); do
  if screen_xml | tr '>' '\n' | grep -q 'text="[^"]*Set up developer mode'; then break; fi
  adb shell input swipe $((SW/2)) $((SH*6/10)) $((SW/2)) $((SH*4/10)) 300; sleep 1
done
tap "Set up developer mode"
sleep 2
expect "This phone can do it over Wi-Fi"
expect "Open About phone"
shot 6c-connect-a-computer
adb shell input keyevent KEYCODE_BACK
sleep 2
no_crash

step "8 of 9: What this app can see (never locked) shows the no-internet badge"
# Swipe up inside the real screen (this emulator is small; a fixed 1600 px start was off the screen, run 49061779071).
read -r SW SH <<<"$(adb shell wm size | tr -d '\r' | grep -o '[0-9]*x[0-9]*' | tail -1 | tr x ' ')"
echo "screen ${SW}x${SH}"
# Small swipes until the button is on screen: a fixed count overshot once the Tester log section made the page
# longer (run 49432185192 scrolled the button off the top).
for _ in $(seq 1 12); do
  if screen_xml | tr '>' '\n' | grep -q 'text="[^"]*What this app can see'; then break; fi
  adb shell input swipe $((SW/2)) $((SH*6/10)) $((SW/2)) $((SH*4/10)) 300; sleep 1
done
tap "What this app can see"
sleep 2
expect "No internet: Helper Launcher cannot go online"
shot 7-permissions
no_crash

step "9 of 9: tester log is being written on the phone (raven575 12-15)"
LOG="$(adb shell run-as "$PKG" cat files/tester-log.txt 2>/dev/null | tr -d '\r')"
echo "$LOG" | tail -15
grep -q "| start | Helper Launcher started" <<<"$LOG" || { echo "::error::tester log has no start line"; diagnose; exit 1; }
grep -q "| screen | Showing Full home" <<<"$LOG" || { echo "::error::tester log has no screen line"; diagnose; exit 1; }
grep -q "| screen | Settings opened" <<<"$LOG" || { echo "::error::tester log has no Settings line"; diagnose; exit 1; }
echo; echo "Smoke test passed."
