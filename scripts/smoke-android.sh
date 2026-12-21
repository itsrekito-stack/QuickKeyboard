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
# Exercise actual keyboard taps (including an unlisted fuzzy typo).
python3 - "$ADB" <<'PYTEST'
import re, subprocess, sys, time, xml.etree.ElementTree as ET
adb = sys.argv[1]
nodes = list(ET.parse("smoke-ime.xml").iter("node"))
def center(node):
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get("bounds", "")))
    return (x1+x2)//2, (y1+y2)//2
keys = {}
for n in nodes:
    t = n.get("text", "")
    if len(t) == 1 and t.isalpha() and n.get("clickable") == "true":
        keys[t] = center(n)
    if n.get("content-desc") == "Space":
        keys[" "] = center(n)
word = "привнт"
if not all(c in keys for c in word):
    # UIAutomator exposes only the active application window on some Android
    # builds, even though the separate IME window is shown. Derive key centers
    # from the real IME window height and its known default row geometry.
    dump = open("smoke-ime.txt").read()
    assert "mIsInputViewShown=true" in dump, "IME input view not shown"
    nav = re.search(r"mNavigationBarFrame=.*?0,\d+-(\d+),(\d+)\}", dump)
    assert nav, "Cannot locate IME window from its navigation frame"
    width, ime_height = map(int, nav.groups())
    size = subprocess.check_output([adb, "shell", "wm", "size"], text=True)
    screen_width, screen_height = map(int, re.findall(r"(\d+)x(\d+)", size)[-1])
    density = subprocess.check_output([adb, "shell", "wm", "density"], text=True)
    scale = int(re.findall(r"(\d+)", density)[-1]) / 160
    assert width == screen_width and 0 < ime_height < screen_height
    dp = lambda n: int(n * scale + 0.5)
    top = screen_height - ime_height
    # Match the 2dp inset, 36dp toolbar, 52dp letter rows and equal-width Russian shift/delete.
    inset = dp(2)
    rows = ["йцукенгшщзх", "фывапролджэ", "ячсмитьбю"]
    for row, letters in enumerate(rows):
        offset = 1.0 if row == 2 else 0
        total = len(letters) + (2.0 if row == 2 else 0)
        for column, letter in enumerate(letters):
            x = round(inset + (width - 2*inset) * (offset + column + 0.5) / total)
            y = top + inset + dp(36) + row * dp(52) + dp(52)//2
            keys[letter] = (x, y)
    print("Using IME geometry fallback:", {c: keys[c] for c in word})
cmd = "; ".join(f"input tap {keys[c][0]} {keys[c][1]}" for c in word)
subprocess.run([adb, "shell", cmd], check=True)
time.sleep(4)
subprocess.run([adb, "shell", "uiautomator", "dump", "/sdcard/quickkeyboard-correction.xml"], check=True)
subprocess.run([adb, "pull", "/sdcard/quickkeyboard-correction.xml", "smoke-correction.xml"], check=True)
for n in ET.parse("smoke-correction.xml").iter("node"):
    if n.get("content-desc") == "QuickKeyboard test field":
        assert n.get("text", "").strip() == "привет", "Automatic fuzzy correction failed"
        break
else:
    raise AssertionError("Correction test field unavailable")
PYTEST
"$ADB" logcat -d -s AndroidRuntime > smoke-logcat.txt
if grep -q 'Process: com.quickkeyboard.ime' smoke-logcat.txt; then
    cat smoke-logcat.txt >&2
    exit 1
fi
echo "Android 35 startup, IME selection and fuzzy correction passed"
