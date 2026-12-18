#!/usr/bin/env bash
set -euo pipefail
package=com.neoxr.notify
mkdir -p preview
trap 'adb logcat -b crash -d > preview/crash.log || true' EXIT
adb shell wm size 810x1800
adb shell wm density 320
adb shell input keyevent 82

launch() {
  adb shell am start -S -W -n "$package/.ui.MainActivity" | grep -F 'Status: ok'
}

# Inspect the rendered Compose semantics so a splash screen or a crash cannot pass.
screen() {
  local name=$1 label=$2
  for attempt in {1..8}; do
    sleep 1
    adb shell uiautomator dump /sdcard/notify.xml >/dev/null || continue
    adb exec-out cat /sdcard/notify.xml > "preview/$name.xml"
    if grep -Fq "package=\"$package\"" "preview/$name.xml" &&
       grep -Fq "$label" "preview/$name.xml"; then
      adb exec-out screencap -p > "preview/$name.png"
      test -s "preview/$name.png"
      echo "Verified $name"
      return
    fi
    # Check the initial viewport first, then scroll in short steps on smaller screens.
    if [[ ${3:-} == scroll ]]; then
      # API 26 can keep its native display size despite the wm override.
      python3 - "preview/$name.xml" <<'PYTHON'
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
home = ET.parse(sys.argv[1]).find(".//node[@text='Home']")
left, top, right, bottom = map(int, re.findall(r'\d+', home.attrib['bounds']))
x = str(left // 2)
subprocess.run(['adb', 'shell', 'input', 'swipe', x, str(top * 3 // 4), x, str(top // 3), '700'], check=True)
PYTHON
    fi
  done
  echo "Missing $label on $name"
  adb shell dumpsys activity activities | grep -i 'resumed' || true
  return 1
}

# Locate Compose controls by label across screen densities and API levels.
tap() {
  python3 - "$1" "$2" <<'PY'
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
root = ET.parse('preview/' + sys.argv[1] + '.xml')
node = next(n for n in root.iter('node') if sys.argv[2] in n.get('text', ''))
x, y, right, bottom = map(int, re.findall(r'\d+', node.attrib['bounds']))
subprocess.run(['adb', 'shell', 'input', 'tap', str((x+right)//2), str((y+bottom)//2)], check=True)
PY
}

# Optional signed upgrade check. Seed history before installing the new APK.
if [[ -n "${2:-}" ]]; then
  adb install -r -g "$2" | grep -F Success
  launch
  screen previous "Send test notification"
  tap previous "Send test notification"
  sleep 6
  tap previous History
  screen before-upgrade "Test notification"
fi
adb install -r -g "$1" | grep -F Success
adb shell pm path "$package" | grep -F 'base.apk'
launch
screen home Stopped
if [[ -n "${2:-}" ]]; then
  tap home History
  screen after-upgrade "Test notification"
  tap after-upgrade Home
  screen home Stopped
fi
tap home Network
screen network "Custom path"
adb shell input keyevent 4
screen after-network "Receive notifications"
if grep -Fq 'Polling' preview/home.xml; then exit 1; fi
tap after-network FCM
screen fcm "Firebase Cloud Messaging"
tap fcm Home
screen test-home "Send test notification"
tap test-home "Send test notification"
# Wait for the heads-up notification to leave the history controls unobstructed.
sleep 6
tap test-home History
screen history "Clear all"
tap history "Clear all"
screen confirm "Clear all history?"
tap confirm Cancel
screen kept "Clear all"
tap kept "Clear all"
screen delete "This cannot be undone."
tap delete Delete
screen empty "No webhooks yet"
tap empty Backup
screen backup "Export configuration"
screen restore "Import configuration"
tap restore Settings
screen settings "Preset"
screen audio "Choose local audio" scroll
screen updates "Check for updates" scroll
# A clean debug install can exercise runtime Firebase initialization offline.
if [[ "$1" == *debug.apk ]] && grep -Fq "Import google-services.json" preview/fcm.xml; then
  adb shell am force-stop "$package"
  adb shell run-as "$package" mkdir -p no_backup
  printf '{"project":"demo-notify","sender":"12345","appId":"1:12345:android:abc123","apiKey":"A%038d"}' 0 |
    adb shell -T "run-as $package sh -c 'cat > no_backup/firebase-client.json'"
  launch
  screen restored-home "Receive notifications"
  tap restored-home FCM
  screen restored-fcm "demo-notify"
fi
if [[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') -ge 29 ]]; then
  adb shell cmd uimode night yes
  launch
  screen home-dark Stopped
fi
