#!/usr/bin/env bash
set -euo pipefail
APK="${1:?APK required}"
SDK="${ANDROID_HOME:?}"
ADB="$SDK/platform-tools/adb"
EMU="$SDK/emulator/emulator"
AVDM="$SDK/cmdline-tools/12.0/bin/avdmanager"
MANAGER="$SDK/cmdline-tools/12.0/bin/sdkmanager"
PACKAGE=com.quickkeyboard.ime
# Use one explicit home for avdmanager and emulator.
export ANDROID_USER_HOME="${RUNNER_TEMP:-/tmp}/qk-android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
# Distinguish runner unavailability from a failure of the application.
if [[ ! -c /dev/kvm ]]; then
    echo "Android emulator unavailable: runner has no /dev/kvm." >&2
    exit 78
fi
sudo chmod 666 /dev/kvm
"$MANAGER" --sdk_root="$SDK" "platform-tools" "emulator" "system-images;android-35;google_apis;x86_64"
echo no | "$AVDM" create avd --force --name qk_smoke --package "system-images;android-35;google_apis;x86_64" --device pixel_6 --path "$ANDROID_AVD_HOME/qk_smoke.avd"
"$EMU" -list-avds | grep -Fx qk_smoke || { echo "AVD creation failed"; exit 78; }
"$EMU" -avd qk_smoke -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect -memory 2048 > emulator.log 2>&1 &
EMU_PID=$!
trap 'status=$?; if [[ $status != 0 ]]; then cat emulator.log >&2 || true; "$ADB" logcat -d -s AndroidRuntime > smoke-logcat.txt 2>/dev/null || true; fi; kill "$EMU_PID" 2>/dev/null || true' EXIT
for i in {1..120}; do
    if "$ADB" get-state 2>/dev/null | grep -Fxq device; then break; fi
    kill -0 "$EMU_PID" 2>/dev/null || { echo "Emulator exited before connecting"; exit 78; }
    sleep 2
done
"$ADB" get-state 2>/dev/null | grep -Fxq device || exit 78
for i in {1..120}; do
    if [[ "$("$ADB" shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]; then break; fi
    sleep 2
done
[[ "$("$ADB" shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] || exit 78
"$ADB" shell input keyevent 82
"$ADB" shell settings put global window_animation_scale 0
"$ADB" shell settings put global transition_animation_scale 0
"$ADB" shell settings put global animator_duration_scale 0
"$ADB" install -r "$APK"
"$ADB" logcat -c
"$ADB" shell am start -W -n "$PACKAGE/.SettingsActivity"
sleep 3
"$ADB" shell pidof "$PACKAGE"
"$ADB" shell uiautomator dump /sdcard/quickkeyboard.xml
"$ADB" pull /sdcard/quickkeyboard.xml smoke-screen.xml
grep -q 'QuickKeyboard test field' smoke-screen.xml
if grep -q 'Basic setup mode' smoke-screen.xml; then
    echo "Fallback settings screen detected; normal startup failed." >&2
    exit 1
fi
"$ADB" shell ime enable "$PACKAGE/.QuickImeService"
"$ADB" shell ime set "$PACKAGE/.QuickImeService"
# Find the actual test field coordinates, not fixed pixels.
read -r X Y < <(python3 - <<'PY'
import re, xml.etree.ElementTree as ET
for n in ET.parse("smoke-screen.xml").iter("node"):
    if n.get("content-desc") == "QuickKeyboard test field":
        x1,y1,x2,y2 = map(int,re.findall(r'\d+',n.get("bounds","")))
        print((x1+x2)//2,(y1+y2)//2)
        break
else:
    raise SystemExit("test field missing")
PY
)
"$ADB" shell input tap "$X" "$Y"
sleep 3
"$ADB" shell pidof "$PACKAGE"
"$ADB" shell dumpsys input_method > smoke-ime.txt
grep -q "$PACKAGE/.QuickImeService" smoke-ime.txt
"$ADB" shell uiautomator dump /sdcard/quickkeyboard-ime.xml
"$ADB" pull /sdcard/quickkeyboard-ime.xml smoke-ime.xml
# Drive real IME keys, then verify delayed replacement.
export ADB
python3 - <<'PYTEST'
import os
import re
import struct
import subprocess
import time
import xml.etree.ElementTree as ET

adb = os.environ["ADB"]

def shell(*args):
    return subprocess.check_output([adb, "shell", *args])

def read_screen(name):
    remote = "/sdcard/quickkeyboard.xml"
    shell("uiautomator", "dump", remote)
    subprocess.run([adb, "pull", remote, name], check=True)
    return list(ET.parse(name).iter("node"))

def field(nodes):
    return next(node for node in nodes if node.get("content-desc") == "QuickKeyboard test field")

# UI Automator only dumps the host app. Locate the rendered keyboard's
# left edge using the solid background from its default light/dark palette.
pixels = subprocess.check_output([adb, "exec-out", "screencap"])
right, height, pixel_format = struct.unpack_from("<III", pixels)
header = len(pixels) - 4 * right * height
assert pixel_format in (1, 2) and header in (12, 16), "Unexpected emulator screenshot format"
palette = {bytes.fromhex("e6ebf2"), bytes.fromhex("141820")}
top = next((y for y in range(height // 2, height)
            if pixels[header + 4 * right * y:header + 4 * right * y + 3] in palette), None)
assert top is not None, "Rendered keyboard not found"
left = 0
density = int(re.findall("[0-9]+", shell("wm", "density").decode())[-1]) / 160
def key_tap(letter):
    rows = ("йцукенгшщзхъ", "фывапролджэ")
    row, letters = next((row, letters) for row, letters in enumerate(rows) if letter in letters)
    width = right - left - 4 * density
    x = left + 2 * density + width * (letters.index(letter) + 0.5) / len(letters)
    y = top + (2 + 36 + 52 * (row + 0.5)) * density
    return f"input tap {round(x)} {round(y)}"

typo = "кноппка"
shell("; ".join(key_tap(letter) for letter in typo))
time.sleep(4)
corrected = read_screen("smoke-corrected.xml")
assert field(corrected).get("text") == "кнопка", "Expected common typo to autocorrect after idle"
PYTEST
"$ADB" logcat -d -s AndroidRuntime > smoke-logcat.txt
if grep -q 'Process: com.quickkeyboard.ime' smoke-logcat.txt; then
    cat smoke-logcat.txt >&2
    exit 1
fi
echo "Android 35 startup and autocorrect passed"
