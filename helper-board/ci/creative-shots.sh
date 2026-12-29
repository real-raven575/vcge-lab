#!/usr/bin/env bash
# Screenshots for Creative (CRTV-0143 number pad, CRTV-0144 Settings cards), taken on the CI emulator with made-up data
# only, so raven575 doesn't have to take them by hand (raven575 18:54 UTC 12-28). Four screens: a folding phone's cover
# and inner screen, each upright and sideways. Never fails the build: a missed shot is just missing.
set -uo pipefail
OUT="${1:-shots/creative}"
PKG=com.herdofhelpers.helperboard.proto
ACT="$PKG/com.herdofhelpers.helperboard.VaultActivity"
mkdir -p "$OUT"
# The smoke test leaves a take running, and its floating 🎙 bubble covered part of every shot in build 160. End it
# from the app (build 162 tried force-stop: Android then fell back to its own keyboard, and Settings showed a freeze).
adb shell am start -W -n "$ACT" --ez stopTake true >/dev/null 2>&1 || true
adb logcat -d -s HBTEST:I | grep -iE "take|record" | tail -5 || true
sleep 2
CARDS=("⭐ Everyday" "🖼 Layout" "🎙 Voice takes" "⌨ Keys" "🪭 Fan (hold a key for more)" "✍ Typing help"
  "🕐 Time and date" "🔊 Sound and buzz" "🎙 Recording key look" "🎙 When the keyboard hides mid-take"
  "🎙 Voice storage and settings" "💾 Back up my settings (beta)" "🗂 Crash and freeze log" "🎨 Look (all free)"
  "📖 My words" "🔒 Privacy" "🧪 Test the keyboard" "1. Set up")
shot() { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
screen() {  # name size density rotation
  adb shell wm size "$2"; adb shell wm density "$3"
  adb shell settings put system accelerometer_rotation 0
  adb shell settings put system user_rotation "$4"; sleep 2
}
tapbox() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 0
  local b; b=$(adb shell cat /sdcard/ui.xml | tr -d '\r' | tr '>' '\n' | grep 'class="android.widget.EditText"' | head -1 \
    | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | tr -c '0-9\n' ' ')
  local x1 y1 x2 y2; read -r x1 y1 x2 y2 <<<"$b"
  [[ -n "${y2:-}" ]] && adb shell input tap $(((x1+x2)/2)) $(((y1+y2)/2))
}
for cfg in "cover-upright 904x2316 420 0" "cover-sideways 904x2316 420 1" "inner-upright 1856x2160 420 0" "inner-sideways 1856x2160 420 1"; do
  read -r NAME SIZE DENS ROT <<<"$cfg"
  echo "=== Creative shots: $NAME ==="
  screen "$NAME" "$SIZE" "$DENS" "$ROT"
  # Settings v3.3 Basic home (CRTV-0148), then every part in Advanced.
  adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
  adb shell am start -W -f 0x10008000 -n "$ACT" --es settingsMode basic >/dev/null 2>&1 || true
  sleep 2; shot "$NAME-settings-00-basic"
  i=0
  for c in "${CARDS[@]}"; do
    i=$((i+1)); n=$(printf '%02d' "$i")
    adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
    adb shell am start -W -f 0x10008000 -n "$ACT" --es open "'$c'" --es settingsMode advanced >/dev/null 2>&1 || true
    sleep 2; shot "$NAME-settings-$n"
    # Scroll by screen size: sideways cover screens are short, so the open card sits below the first shot.
    # Real picture size from the shot just taken (build 160: wm size said 2316 tall, the screen was 1920).
    read -r W H < <(python3 -c "import struct,sys;d=open(sys.argv[1],'rb').read(24);print(*struct.unpack('>II',d[16:24]))" "$OUT/$NAME-settings-$n.png" 2>/dev/null || echo "900 900")
    for k in 1 2; do
      adb shell input swipe $((W*3/4)) $((H*85/100)) $((W*3/4)) $((H*20/100)) 500 >/dev/null 2>&1 || true
      sleep 1; shot "$NAME-settings-$n-more$k"
    done
  done
  # The 123 page: a number box opens straight on it (build 159). Then the letters page in a text box.
  adb shell am start -W -f 0x10008000 -n "$ACT" --ez focusTry true --ez tryNumber true >/dev/null 2>&1 || true
  sleep 2; tapbox; sleep 3; shot "$NAME-keyboard-123"
  adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
  adb shell am start -W -f 0x10008000 -n "$ACT" --ez focusTry true >/dev/null 2>&1 || true
  sleep 2; tapbox; sleep 3; shot "$NAME-keyboard-abc"
  adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
done
printf '%s\n' "${CARDS[@]}" | nl -w2 -s'  ' > "$OUT/cards.txt"
adb shell wm size reset; adb shell wm density reset; adb shell settings put system user_rotation 0
( cd "$OUT" && sha256sum *.png > SHA256SUMS.txt ) || true
echo "Creative shots: $(ls "$OUT"/*.png 2>/dev/null | wc -l) pictures"
exit 0
