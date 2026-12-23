#!/usr/bin/env bash
# Starts the optimised app on an emulator and walks through the main screens.
# Fails when the app crashes, does not come up, or does not find the test series.
set -u
APK=$1; OUT=${2:-smoke-out}; PKG=dev.bradonja.novacast.debug; HERE=$(cd "$(dirname "$0")" && pwd)
WAIT=${SMOKE_WAIT:-1}
mkdir -p "$OUT"
python3 -m http.server 8099 --directory "$HERE/site" > "$OUT/requests.log" 2>&1 & WEB=$!
trap 'kill $WEB' EXIT
pause() { sleep $(( $1 * WAIT )); }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > "$OUT/$1.xml"; }
fail() { echo "FAIL: $1"; adb logcat -d -t 400 > "$OUT/logcat.txt"; exit 1; }
alive() { adb logcat -d | grep -A25 "FATAL EXCEPTION" | grep -A25 "$PKG" && fail "crash after $1"; adb shell pidof $PKG > /dev/null || fail "app not running after $1"; echo "ok: $1"; }

adb reverse tcp:8099 tcp:8099
adb install -r "$APK" || fail "install"
adb logcat -c
adb shell am start -W -n $PKG/dev.bradonja.novacast.MainActivity | grep -E "Status|TotalTime"
pause 8; shot 1-home; dump home; alive "start"
grep -q "NovaCast" "$OUT/home.xml" || fail "home screen not shown"
adb shell am start -a android.intent.action.VIEW -d "http://localhost:8099/serie/testserie/" $PKG > /dev/null
pause 12; shot 2-browser; dump browser; alive "open web page"
grep -q "3 Folgen" "$OUT/browser.xml" || fail "episode list not detected"
echo "ok: episode list detected"
XY=$(python3 - "$OUT/browser.xml" <<'PY'
import re,sys
t=open(sys.argv[1],encoding='utf-8').read(); m=re.search(r'text="3 Folgen".*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',t)
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2)
PY
)
adb shell input tap $XY
pause 14; shot 3-series; dump series; alive "open series"
grep -q "Staffel 2" "$OUT/series.xml" || fail "seasons not shown"
grep -q "staffel-2" "$OUT/requests.log" || fail "second season was not read"
echo "ok: whole series stored"
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/dev.bradonja.novacast.MainActivity > /dev/null
pause 8; shot 4-restart; dump restart; alive "restart"
grep -q "Testserie" "$OUT/restart.xml" || fail "series lost after restart"
echo "ok: data survives restart"
XY=$(python3 - "$OUT/restart.xml" <<'PY'
import re,sys
t=open(sys.argv[1],encoding='utf-8').read(); m=re.search(r'content-desc="Testserie[^"]*abspielen".*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',t)
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2)
PY
)
adb shell input tap $XY
pause 14; shot 5-episode; dump episode; alive "start episode"
grep -q "film.mp4" "$OUT/requests.log" || fail "play was not pressed on the hidden page"
echo "ok: hidden page started its video"
echo "SMOKE TEST PASSED"
