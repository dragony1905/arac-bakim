#!/bin/bash
# Emülatörde Önemli Günler'i kurar, ekranları açar, yazı kutularına yazar, kaydeder;
# ekran görüntüsü, arayüz dökümü ve çökme kaydı toplar.
set -u
OUT=smoke-out; mkdir -p $OUT
adb root || true; sleep 4; adb wait-for-device
adb install -r -g app/build/outputs/apk/debug/app-debug.apk 2>&1 | tee $OUT/install.txt
adb logcat -c
P=com.dragony.aracbakim
log() { echo "$*" | tee -a $OUT/steps.txt; }
shot() { sleep "$2"; adb exec-out screencap -p > $OUT/$1.png; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > $OUT/ui.xml; }
# tap the center of the first node matching an attribute (resource-id or text)
tap_attr() {
  dump
  local b
  b=$(python3 - "$1" "$2" <<'PY'
import re,sys,xml.etree.ElementTree as ET
attr,val=sys.argv[1],sys.argv[2]
try:
    root=ET.parse('smoke-out/ui.xml').getroot()
except Exception:
    sys.exit(0)
for n in root.iter('node'):
    v=n.get(attr,'')
    if v==val or (attr=='text' and v.strip()==val):
        m=re.findall(r'\d+',n.get('bounds',''))
        if len(m)==4:
            x1,y1,x2,y2=map(int,m); print((x1+x2)//2,(y1+y2)//2); break
PY
)
  if [ -n "$b" ]; then adb shell input tap $b; log "tap $1=$2 at $b"; else log "NOT FOUND $1=$2"; fi
}
tap_id() { tap_attr resource-id "$P:id/$1"; }
tap_text() { tap_attr text "$1"; }
text_of() { dump; python3 - "$P:id/$1" <<'PY'
import sys,xml.etree.ElementTree as ET
r=ET.parse('smoke-out/ui.xml').getroot()
for n in r.iter('node'):
    if n.get('resource-id')==sys.argv[1]: print(repr(n.get('text'))); break
PY
}
hide_kb() { if adb shell dumpsys input_method | grep -q "mInputShown=true"; then adb shell input keyevent 4; sleep 1; log "keyboard hidden"; fi; }
type_in() { tap_id "$1"; sleep 1; adb shell input text "$2"; sleep 1; log "typed into $1 -> $(text_of $1)"; }
swipe_up() { adb shell input swipe 160 560 160 120 300; }
swipe_down() { adb shell input swipe 160 120 160 560 300; }

pass=0
for mode in no yes; do
  pass=$((pass+1))
  adb shell pm clear $P >> $OUT/steps.txt 2>&1
  adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
  if [ $mode = yes ]; then adb shell cmd locale set-app-locales $P --locales tr >> $OUT/steps.txt 2>&1; fi
  adb shell cmd uimode night $mode; sleep 2
  adb shell am start -W -n $P/.ui.MainActivity >> $OUT/steps.txt 2>&1
  shot empty-$mode 5
  # ready-made days
  tap_id arac_empty_presets; shot presets-$mode 3
  # add a birthday by typing
  adb shell am start -W -n $P/.ui.EditActivity >> $OUT/steps.txt 2>&1; sleep 3
  shot edit-new-$mode 1
  type_in arac_edit_name "Annem"
  hide_kb
  type_in arac_edit_day "28"
  hide_kb
  if [ $mode = yes ]; then tap_text "Ara"; else tap_text "Dec"; fi
  type_in arac_edit_year "1966"
  hide_kb
  shot edit-filled-$mode 1
  log "preview: $(text_of arac_edit_preview)"
  shot edit-preview-$mode 1
  tap_id arac_edit_save; shot list-$mode 3
  # a one-time exam date
  adb shell am start -W -n $P/.ui.EditActivity >> $OUT/steps.txt 2>&1; sleep 3
  if [ $mode = yes ]; then tap_text "📌  Diğer"; else tap_text "📌  Other"; fi
  type_in arac_edit_name "Exam"
  hide_kb
  type_in arac_edit_day "15"
  hide_kb
  if [ $mode = yes ]; then tap_text "Şub"; else tap_text "Feb"; fi
  tap_id arac_edit_yearly; sleep 1
  type_in arac_edit_year "2027"
  hide_kb
  swipe_up; sleep 1
  type_in arac_edit_note "Matematik"
  hide_kb
  shot edit-exam-$mode 1
  swipe_down; swipe_down; swipe_down; sleep 1
  tap_id arac_edit_save; sleep 3
  adb shell input swipe 160 120 160 560 300
  shot list-top-$mode 2
  swipe_up; shot list2-$mode 2; swipe_up; shot list3-$mode 2
  # search box (6+ days)
  adb shell input swipe 160 120 160 560 300; adb shell input swipe 160 120 160 560 300; sleep 1
  type_in arac_search "Ann"
  hide_kb; shot search-$mode 2
  tap_id arac_search_clear; sleep 1
  # filter: birthdays
  if [ $mode = yes ]; then tap_text "🎂  Doğum günleri"; else tap_text "🎂  Birthdays"; fi
  shot filter-$mode 2
  # open the birthday, then the delete dialog
  tap_id arac_day_title; shot edit-existing-$mode 3
  swipe_up; swipe_up; swipe_up; sleep 1
  tap_id arac_edit_delete; shot delete-dialog-$mode 2
  adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 2
  # settings
  adb shell am start -W -n $P/.ui.SettingsActivity >> $OUT/steps.txt 2>&1
  shot settings-$mode 4
  if [ $mode = yes ]; then tap_text "Hatırlatma saati"; else tap_text "Reminder time"; fi
  shot time-dialog-$mode 2
  type_in arac_set_time_hour "7"
  shot time-typed-$mode 1
  hide_kb; tap_id arac_set_time_save; sleep 1; log "reminder row: $(dump; grep -o '07:00' smoke-out/ui.xml | head -1)"
  swipe_up; shot settings2-$mode 2; swipe_up; shot settings3-$mode 2
  adb shell am force-stop $P; sleep 2
done
# Test notification in the shade
adb shell am start -W -n $P/.ui.SettingsActivity >> $OUT/steps.txt 2>&1; sleep 3
tap_text "Deneme bildirimi gönder"; sleep 2
adb shell cmd statusbar expand-notifications; shot notification 3
adb shell cmd statusbar collapse
adb logcat -d -b crash > $OUT/crash.txt
adb logcat -d '*:E' > $OUT/errors.txt
adb logcat -d > $OUT/full.txt
echo "--- crash buffer ---"; head -150 $OUT/crash.txt
grep -iE "aracbakim|AndroidRuntime|FATAL" $OUT/full.txt | head -80
cat $OUT/steps.txt | grep -E "typed|preview|NOT FOUND|tap"
