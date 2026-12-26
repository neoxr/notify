#!/usr/bin/env bash
set -euo pipefail
package=com.neoxr.notify
mkdir -p preview
trap 'adb logcat -b crash -d > preview/crash.log || true' EXIT
adb shell wm size 810x1800
adb shell wm density 320
# Allow Launcher and the display size override to settle after a cold API 35 boot.
if [[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') -ge 35 ]]; then
  sleep 20
fi
adb shell input keyevent 82

launch() {
  adb shell am start -S -W -n "$package/.ui.MainActivity" | grep -F 'Status: ok'
}

# Inspect the rendered Compose semantics so a splash screen or a crash cannot pass.
screen() {
  local name=$1 label=$2 attempts=${4:-8}
  for ((attempt=1; attempt<=attempts; attempt++)); do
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
# The FCM back button can also be labelled Home. Measure the bottom navigation.
home = max(ET.parse(sys.argv[1]).findall(".//node[@text='Home']"),
           key=lambda n: int(re.findall(r'\d+', n.attrib['bounds'])[1]))
left, top, right, bottom = map(int, re.findall(r'\d+', home.attrib['bounds']))
fcmpage = sys.argv[1].split('/')[-1] in ('scan.xml','qr-image.xml','pairing.xml','pairing-input.xml','admin.xml')
x = str((left+right)//2 if fcmpage else left//2)
# Keep the compact endpoint panel in view on small displays.
end = top * 11 // 20 if fcmpage or sys.argv[1].endswith('/endpoint.xml') else top // 3
if sys.argv[1].endswith('/chat-network.xml'):
    # The left edge of the Home label can fall outside Chat's padded scroll area.
    # Swipe through the content in short steps to keep Start room in view.
    bounds = ET.parse(sys.argv[1]).find('.//node').get('bounds')
    x = str(int(re.findall(r'\d+', bounds)[2]) // 2)
    end = top * 11 // 20
subprocess.run(['adb', 'shell', 'input', 'swipe', x, str(top * 3 // 4), x, str(end), '700'], check=True)
PYTHON
    fi
  done
  echo "Missing $label on $name"
  grep -o 'text="[^"]*"' "preview/$name.xml" | tail -25 || true
  adb logcat -b crash -d | tail -30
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
matches = [n for n in root.iter('node') if sys.argv[2] in n.get('text', '')]
exact = [n for n in matches if sys.argv[2] == n.get('text')]
node = (exact or matches)[-1 if sys.argv[2] in ('Settings','Backup','History','Home') else 0]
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
  sleep 9
  screen previous-ready "Send test notification"
  tap previous-ready History
  screen before-upgrade "Test notification"
  adb shell am force-stop "$package"
fi
adb install -r -g "$1" | grep -F Success
adb shell pm path "$package" | grep -F 'base.apk'
# Verify the package-scoped HTTPS intent used by the browser fallback without
# opening a real invite or creating a room membership.
if [[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') -ge 33 ]]; then
  adb shell cmd package query-activities --brief -a android.intent.action.VIEW \
    -c android.intent.category.BROWSABLE -p "$package" \
    -d https://chat.neoxr.eu/r/00000000000000000000000000000000 | grep -F "$package/"
  adb shell pm get-app-links "$package"
fi
# Exercise the shared endpoint row with a long, synthetic URL on the debug emulator.
if [[ "$1" == *debug.apk && $(adb shell getprop ro.build.version.sdk | tr -d '\r') -eq 35 ]]; then
  adb shell run-as "$package" mkdir -p shared_prefs
  adb shell -T "run-as $package sh -c 'cat > shared_prefs/notify_settings.xml'" <<'XML'
<map><string name="settings_v1">{"path":"/api/webhook/long-endpoint-test/00000000-0000-4000-8000-000000000000"}</string></map>
XML
fi
launch
screen home Stopped
if [[ -n "${2:-}" ]]; then
  tap home History
  screen after-upgrade "Test notification"
  tap after-upgrade Home
  screen home Stopped
fi
tap home "LTC Chat"
screen chat "Create room"
tap chat Cloud
screen cloud-chat "Worker URL or invite link"
if grep -Fq 'Create room' preview/cloud-chat.xml; then exit 1; fi
tap cloud-chat Local
screen chat-local "Create room"
screen chat-network "Start room" scroll
if grep -Fq "Open Network" preview/chat-network.xml; then exit 1; fi
tap chat-network Home
screen home Stopped
tap home Network
screen network "Custom path"
adb shell input keyevent 4
screen after-network "Receive notifications"
if grep -Fq 'Polling' preview/home.xml; then exit 1; fi
tap after-network FCM
screen fcm "Firebase Cloud Messaging"
screen scan "Scan QR" scroll
if [[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') -ge 35 ]]; then
  tap scan "Scan QR"
  screen camera-dialog "Cancel"
  grep -Eq 'Center the QR code|Allow camera access' preview/camera-dialog.xml
  tap camera-dialog Cancel
fi
screen qr-image "Read QR image" scroll
screen pairing "Pairing code" scroll
if [[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') -ge 35 ]]; then
  tap pairing "Pairing code"
  screen pairing-input "6 characters" scroll
fi
screen admin "Manage Worker" scroll
tap fcm Home
screen test-home "Send test notification"
tap test-home "Send test notification"
# Wait for the heads-up notification to leave the history controls unobstructed.
sleep 9
screen ready-history "Send test notification"
# Test the actual PendingIntent. Android 13+ rejects external shell intents
# for private actions on a launcher activity.
tap_notification() {
  for attempt in {1..4}; do
    adb shell cmd statusbar expand-notifications
    sleep 2
    adb shell uiautomator dump /sdcard/notify.xml >/dev/null || continue
    adb exec-out cat /sdcard/notify.xml > preview/shade.xml
    if grep -Fq 'Test notification' preview/shade.xml; then
      tap shade 'Test notification'
      echo "Tapped Android notification"
      return
    fi
  done
  grep -o 'text="[^"]*"' preview/shade.xml | tail -25 || true
  return 1
}
tap_notification
screen warm-highlight "Selected notification"
tap warm-highlight Home
screen second-home "Send test notification"
screen activity-window "Last 15 minutes" scroll
# Return to the top if the small emulator had to scroll to the chart.
adb shell input swipe 50 390 50 1450 450
screen second-ready "Send test notification"
tap second-ready "Send test notification"
sleep 8
adb shell input keyevent KEYCODE_HOME
sleep 3
if [[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') == 26 ]]; then
  # Oreo can keep the process after am kill. Force-stop also removes its
  # notifications, so replay the newest notification's intent after stopping.
  entry=$(adb shell dumpsys notification | python3 -c '
import re, sys
ids = re.findall(r"\|com\.neoxr\.notify\|0\|(\d{15,})\|", sys.stdin.read())
print(max(ids, key=int))')
  adb shell am force-stop "$package"
  adb shell am start -W -n "$package/.ui.MainActivity" -a com.neoxr.notify.OPEN_HISTORY \
    -d "notify://history/$entry" -f 0x34000000
else
  for attempt in {1..4}; do
    adb shell am kill "$package"
    sleep 2
    if ! adb shell pidof "$package" | grep -q '[0-9]'; then break; fi
  done
  if adb shell pidof "$package" | grep -q '[0-9]'; then exit 1; fi
  tap_notification
fi
screen cold-highlight "Selected notification"
screen read-all "Read all"
tap read-all "Read all"
screen history "Clear all"
if grep -Fq '● Test notification' preview/history.xml; then
  echo "Unread test notification remained after Read all"
  exit 1
fi
tap history "Clear all"
screen confirm "Clear all history?"
screen pin-option "Include pinned notifications"
tap confirm Cancel
screen kept "Clear all"
tap kept "Clear all"
screen delete "Moved to Trash"
tap delete Delete
screen empty "No webhooks yet"
tap empty Music
screen music "My Music"
tap music Settings
screen settings-backup "Backup" scroll
tap settings-backup "Backup"
screen backup "Export configuration"
screen restore "Import configuration"
adb shell input keyevent 4
screen settings "Notification"
tap settings "Notification"
screen general "Preset"
screen audio "Choose local audio" scroll
adb shell input keyevent 4
screen menu "Appearance"
tap menu "Appearance"
screen font "System font" scroll
# Record the actual OS navigation area in every theme, then restore System.
adb shell getprop ro.build.version.sdk > preview/sdk.txt
previous=font
for mode in 'Dark Blur' 'Light Blur' Dark Light AMOLED System; do
  label="theme-${mode// /-}"
  tap "$previous" "$mode"
  screen "$label" "$mode"
  if grep -Eq 'text="(Glass Blur|Chat wallpaper)"' "preview/$label.xml"; then exit 1; fi
  previous=$label
done
java -Djava.awt.headless=true .github/scripts/CheckNavigation.java
adb shell input keyevent 4
screen menu-storage "storage" scroll
tap menu-storage "History & storage"
screen storage "Auto clear"
screen one-day "1 day"
tap one-day "1 day"
screen retention "Apply changes?"
tap retention Cancel
screen unchanged "3 days"
adb shell input keyevent 4
screen menu-lock "privacy" scroll
tap menu-lock "Security & privacy"
screen security "App lock"
screen pin "PIN"
if [[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') == 35 ]]; then
  tap pin PIN
  screen setup-pin "Enter exactly six digits"
  screen delay "5 min"
  # Use a throwaway six-digit code only on this disposable CI emulator.
  enter_pin() {
    python3 - "$1" "$2" <<'PY'
import re, subprocess, sys, xml.etree.ElementTree as ET
fields = ET.parse("preview/"+sys.argv[2]+".xml").findall(".//node[@class='android.widget.EditText']")
x,y,r,b = map(int, re.findall(r'\d+',fields[int(sys.argv[1])].attrib['bounds']))
subprocess.run(['adb','shell','input','tap',str((x+r)//2),str((y+b)//2)],check=True)
PY
    sleep 1
    adb shell input text 123456
    sleep 1
    # A hardware keyboard can leave the IME hidden. Back would exit App Lock.
    if [[ $2 == setup-pin ]] && adb shell dumpsys input_method | grep 'mInputShown=true' >/dev/null; then
      adb shell input keyevent 4
      sleep 1
    fi
  }
  # Center the form and re-read bounds after Compose scrolls a focused field into view.
  adb shell input swipe 40 1280 40 740 650
  for index in 0 1; do
    screen setup-pin "Repeat" scroll
    enter_pin "$index" setup-pin
  done
  screen save-pin "Save lock" scroll
  tap save-pin "Save lock"
  sleep 2
  adb shell input swipe 40 400 40 1470 400
  screen locked-pin "Current · PIN"
  tap locked-pin Immediately
  screen change-delay "Current · PIN"
  # Return to the same task after locking and verify automatic PIN submission.
  adb shell input keyevent KEYCODE_HOME
  sleep 2
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n "$package/.ui.MainActivity"
  screen unlock-pin "Forgot PIN?"
  if grep -Fq 'text="Unlock"' preview/unlock-pin.xml; then exit 1; fi
  enter_pin 0 unlock-pin
  screen unlocked "Current · PIN"
  if [[ ${GITHUB_ACTIONS:-} == true && $(adb shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]; then
    # Only set a screen lock on the disposable GitHub Actions emulator.
    adb shell locksettings set-pin 726395 | grep -i 'set to'
    adb shell input keyevent KEYCODE_HOME
    sleep 2
    adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n "$package/.ui.MainActivity"
    screen forgot "Forgot PIN?"
    wait_for_credential() {
      for attempt in {1..12}; do
        sleep 1
        if adb shell dumpsys activity activities | grep 'topResumedActivity=.*ConfirmDeviceCredential' >/dev/null; then
          sleep 2
          return 0
        fi
      done
      return 1
    }
    tap forgot "Forgot PIN?"
    wait_for_credential
    # Some Android versions close the numeric keyboard before dismissing the prompt.
    for attempt in {1..3}; do
      adb shell input keyevent KEYCODE_BACK
      sleep 2
      if adb shell dumpsys activity activities | grep 'topResumedActivity=.*com.neoxr.notify/' >/dev/null; then break; fi
    done
    screen cancelled-recovery "Forgot PIN?"
    tap cancelled-recovery "Forgot PIN?"
    wait_for_credential
    adb shell input keyevent KEYCODE_7 KEYCODE_2 KEYCODE_6 KEYCODE_3 KEYCODE_9 KEYCODE_5 KEYCODE_ENTER
    screen recovered "Current · Device credential"
    adb shell locksettings clear --old 726395
    tap recovered None
  else
    tap unlocked None
  fi
  screen disable "Disable lock" scroll
  tap disable "Disable lock"
  screen disabled "Current · None"
  screen masking "Sensitive masking" scroll
  # Locate the switch on the same row. Keep the default off after checking both transitions.
  for state in false true done; do
    screen masking "Sensitive masking"
    python3 - "$state" <<'PYMASK'
import re, subprocess, sys, xml.etree.ElementTree as ET
nodes = list(ET.parse("preview/masking.xml").iter("node"))
def bounds(n):
    return list(map(int,re.findall(r'\d+',n.get('bounds',''))))
label = next(n for n in nodes if n.get("text")=="Sensitive masking")
_,top,_,bottom = bounds(label)
switches = [n for n in nodes if n.get('checkable')=='true' and bounds(n)[1] <= (top+bottom)//2 <= bounds(n)[3]]
assert len(switches)==1 and switches[0].get("checked")==("true" if sys.argv[1]=="true" else "false"), "Unexpected masking switch state"
left,y,right,b= bounds(switches[0])
print("Verified masking", switches[0].get("checked"))
if sys.argv[1] != "done":
    subprocess.run(["adb","shell","input","tap",str((left+right)//2),str((y+b)//2)],check=True)
PYMASK
  done
fi
adb shell input keyevent 4
screen menu-voice "Text to Speech" scroll
tap menu-voice "Text to Speech"
screen speech "Read notifications aloud"
screen reset-tts "Reset TTS settings" scroll
tap reset-tts "Reset TTS settings"
adb shell input keyevent 4
screen menu-stats "Statistics" scroll
tap menu-stats Statistics
screen chart "Notification activity"
screen periods "Monthly"
screen by-source "By source" scroll
screen reset-statistics "Reset statistics" scroll
adb shell input keyevent 4
screen menu-tools "Developer tools" scroll
tap menu-tools "Developer tools"
screen tools "Payload Playground" scroll
screen live "Live preview" scroll
if [[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') -eq 26 ]]; then
  screen endpoint 'text="http://' scroll 24
else
  screen endpoint "Copy endpoint" scroll 24
fi
if [[ "$1" == *debug.apk && $(adb shell getprop ro.build.version.sdk | tr -d '\r') -eq 35 ]]; then
  python3 - <<'PY'
import re
import subprocess
import xml.etree.ElementTree as ET

def bounds(n):
    return list(map(int, re.findall(r'\d+', n.get('bounds'))))

def locate(root):
    nodes = list(root.iter('node'))
    for n in nodes:
        if 'long-endpoint-test' not in n.get('text', '') or n.get('class') == 'android.widget.EditText':
            continue
        left, top, right, bottom = bounds(n)
        y = (top + bottom) // 2
        for control in nodes:
            if 'Copy endpoint' not in control.get('content-desc', ''):
                continue
            button = bounds(control)
            if button[1] <= y <= button[3]:
                right = min(right, button[0])
                assert right - left > 48 and button[2] > button[0]
                return left, right, y, button
    raise AssertionError([(n.get('class'),n.get('text','')[:24],n.get('content-desc'),n.get('bounds'))
                          for n in nodes if n.get('text') or n.get('content-desc')])

left, right, y, button = locate(ET.parse('preview/endpoint.xml'))
subprocess.run(['adb','shell','input','swipe',str(right-12),str(y),str(left+12),str(y),'500'],check=True)
subprocess.run(['adb','shell','uiautomator','dump','/sdcard/notify.xml'],check=True)
after = ET.fromstring(subprocess.check_output(['adb','exec-out','cat','/sdcard/notify.xml']))
assert locate(after)[3] == button
PY
  adb exec-out screencap -p > preview/long-scrolled.png
fi
screen code "request.sh" scroll
adb shell input keyevent 4
screen menu-about "About" scroll
tap menu-about "About"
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
  java -Djava.awt.headless=true .github/scripts/CheckNavigation.java home-dark
fi
if [[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') -ge 33 ]]; then
  adb shell pm revoke "$package" android.permission.POST_NOTIFICATIONS
  launch
  screen permission "Allow notifications"
  adb shell input keyevent KEYCODE_HOME
  sleep 1
  adb shell pm grant "$package" android.permission.POST_NOTIFICATIONS
  adb shell am start -W -n "$package/.ui.MainActivity"
  screen granted "Receive notifications"
  if grep -Fq "Allow notifications" preview/granted.xml; then
    echo "Permission card still visible after grant"
    exit 1
  fi
fi
