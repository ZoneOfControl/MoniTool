#!/usr/bin/env bash
# Store screenshots from the real app in demo mode, on a running emulator (see .github/workflows/store-screens.yml).
# Usage: tools/store_screens.sh <apk> <out dir> <phone|tablet>
set -euo pipefail
apk=$1; out=$2; kind=$3
mkdir -p "$out"
pkg=com.monitool.app

if [ "$kind" = tablet ]; then
  adb shell wm size 2560x1600
  adb shell wm density 320
  adb shell settings put system accelerometer_rotation 0
  adb shell settings put system user_rotation 1
  adb shell wm user-rotation lock 1 >/dev/null 2>&1 || true
else
  adb shell wm size 1080x2160   # Play wants the long side at most twice the short one
  adb shell wm density 420
fi
adb shell settings put system accelerometer_rotation 0
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
# clean status bar for screenshots
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter >/dev/null
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1200 >/dev/null
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false >/dev/null
adb shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 >/dev/null
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false >/dev/null

# no "Viewing full screen" hint over the app
adb shell settings put secure immersive_mode_confirmations confirmed
adb install -r "$apk" >/dev/null
adb shell pm clear $pkg >/dev/null
size=$(adb shell wm size | tail -1 | grep -o '[0-9]*x[0-9]*')
W=${size%x*}; H=${size#*x}
if [ "$kind" = tablet ] && [ "$W" -lt "$H" ]; then t=$W; W=$H; H=$t; fi

shot() { sleep "${2:-2}"; adb exec-out screencap -p > "$out/$1.png"; echo "shot $1"; }

# centre of the first node whose text contains $1, empty if none
find_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -F "text=\"$1" | head -1 \
    | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | grep -o '[0-9]*' | tr '\n' ' ' \
    | awk 'NF==4 { printf "%d %d", ($1+$3)/2, ($2+$4)/2 }' || true
}
tap_text() {
  local p; p=$(find_text "$1")
  # controls hidden? the strip under the grid brings them back (off-centre, clear of the page dots)
  if [ -z "$p" ]; then adb shell input tap $((W / 5)) $((H - 20)); sleep 1; p=$(find_text "$1"); fi
  for _ in 1 2 3; do  # further down a scrolling screen?
    [ -n "$p" ] && break
    adb shell input swipe $((W / 2)) $((H * 75 / 100)) $((W / 2)) $((H * 30 / 100)) 300; sleep 1; p=$(find_text "$1")
  done
  [ -n "$p" ] || { echo "no '$1' on screen"; return 1; }
  adb shell input tap $p
}

adb shell am start -n $pkg/.MainActivity >/dev/null
shot 1-connect 4
tap_text "No PC nearby"
shot 2-dashboard 8                      # let the sparklines fill
for _ in 1 2 3; do  # to the remote page; a big screen can miss the first swipe
  adb shell input swipe $((W * 85 / 100)) $((H / 2)) $((W * 15 / 100)) $((H / 2)) 400; sleep 2
  [ -n "$(find_text "Midnight Drive")" ] && break
done
shot 3-remote 2
adb shell input swipe $((W * 15 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 400
sleep 5                                  # controls hide by themselves
tap_text "Sensors" && shot 4-sensors 3 && adb shell input keyevent KEYCODE_BACK
sleep 5
tap_text "Settings" && shot 5-settings 3
# a skin: Cyberpunk, then back to the dashboard
tap_text "Cyber" && sleep 1 && adb shell input keyevent KEYCODE_BACK && shot 6-cyber 6 || true
