#!/bin/bash
# Emülatörde Araç Bakım'ı kurar; araç ekler, km/yakıt/bakım/masraf kaydı ve hatırlatıcı girer,
# sekmeleri, ayarları açar. Ekran görüntüsü, yazı kutusu kontrolleri ve çökme kaydı toplar.
set -u
OUT=smoke-out; mkdir -p $OUT
adb root || true; sleep 4; adb wait-for-device
adb install -r -g app/build/outputs/apk/debug/app-debug.apk 2>&1 | tee $OUT/install.txt
adb logcat -c
P=com.dragony.aracbakim
log() { echo "$*" | tee -a $OUT/steps.txt; }
shot() { sleep "$2"; adb exec-out screencap -p > $OUT/$1.png; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > $OUT/ui.xml; }
# find a node: mode id|text|has (text contains); seg index for segmented controls (n parts);
# free=1 -> no "visible band" check (dialogs, bottom buttons)
find_node() {
  python3 - "$1" "$2" "${3:--1}" "${4:-3}" "${5:-0}" <<'PY'
import re,sys,xml.etree.ElementTree as ET
mode,val,seg,n,free=sys.argv[1],sys.argv[2],int(sys.argv[3]),int(sys.argv[4]),sys.argv[5]=='1'
try: root=ET.parse('smoke-out/ui.xml').getroot()
except Exception: sys.exit(0)
H=0
for node in root.iter('node'):
    m=re.findall(r'\d+',node.get('bounds',''))
    if len(m)==4: H=max(H,int(m[3]))
for node in root.iter('node'):
    t=node.get('text','') or node.get('content-desc','')
    ok=(mode=='id' and node.get('resource-id')==val) or (mode=='text' and t.strip()==val) or (mode=='has' and val in t)
    if ok:
        m=re.findall(r'\d+',node.get('bounds',''))
        if len(m)==4:
            x1,y1,x2,y2=map(int,m)
            cy=(y1+y2)//2
            if not free and (cy<70 or cy>H-130): continue
            if seg>=0: print(int(x1+(seg+0.5)*(x2-x1)/n),cy)
            else: print((x1+x2)//2,cy)
            break
PY
}
tap() {
  local free=0; case "$2" in *arac_dlg_*|*_save|*_fab|*_ok) free=1;; esac
  dump; local b; b=$(find_node "$1" "$2" "${3:--1}" "${4:-3}" $free)
  if [ -z "$b" ] && [ $free = 0 ]; then
    for d in up up up up down down down down down down down; do
      if [ $d = up ]; then adb shell input swipe 160 470 160 230 400; else adb shell input swipe 160 230 160 470 400; fi
      sleep 1; dump; b=$(find_node "$1" "$2" "${3:--1}" "${4:-3}" 0); [ -n "$b" ] && break
    done
  fi
  if [ -n "$b" ]; then adb shell input tap $b; log "tap $1=$2 ${3:-} at $b"; else log "NOT FOUND $1=$2"; fi
}
tap_id() { tap id "$P:id/$1" "${2:--1}" "${3:-3}"; }
text_of() { dump; python3 - "$P:id/$1" <<'PY'
import sys,xml.etree.ElementTree as ET
r=ET.parse('smoke-out/ui.xml').getroot()
for n in r.iter('node'):
    if n.get('resource-id')==sys.argv[1]: print(repr(n.get('text'))); break
PY
}
hide_kb() { if adb shell dumpsys input_method | grep -q "mInputShown=true"; then adb shell input keyevent 4; sleep 1; log "keyboard hidden"; fi; }
# select all + type (replaces what is in the box)
type_in() { tap_id "$1"; sleep 1; adb shell input keycombination 113 29 >/dev/null 2>&1; sleep 0.3; adb shell input text "$2"; sleep 1; log "typed into $1 -> $(text_of $1)"; hide_kb; }
swipe_up() { adb shell input swipe 160 560 160 140 300; sleep 1; }
swipe_down() { adb shell input swipe 160 160 160 580 300; sleep 1; }
top() { swipe_down; swipe_down; swipe_down; }
L() { if [ $mode = yes ]; then echo "$2"; else echo "$1"; fi; }

for mode in no yes; do
  adb shell pm clear $P >> $OUT/steps.txt 2>&1
  adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
  if [ $mode = yes ]; then adb shell cmd locale set-app-locales $P --locales tr >> $OUT/steps.txt 2>&1; fi
  adb shell cmd uimode night $mode; sleep 2
  adb shell am start -W -n $P/.ui.MainActivity >> $OUT/steps.txt 2>&1
  shot welcome-$mode 5
  # --- new vehicle ---
  tap_id arac_main_add_vehicle; sleep 3
  shot vehicle-new-$mode 1
  type_in arac_veh_name "Aile"
  type_in arac_veh_plate "34abc123"
  type_in arac_veh_model "Corolla"
  swipe_up
  type_in arac_veh_year "2019"
  type_in arac_veh_km "124580"
  shot vehicle-typed-$mode 1
  swipe_up; swipe_up; shot vehicle-reminders-$mode 1
  tap_id arac_veh_sw_traffic; sleep 2
  shot date-dialog-$mode 1
  type_in arac_dlg_day "15"; type_in arac_dlg_month "03"; type_in arac_dlg_year "2027"
  log "date words: $(text_of arac_dlg_date_words)"
  shot date-typed-$mode 1
  hide_kb; tap_id arac_dlg_ok; sleep 1
  shot vehicle-reminders2-$mode 1
  tap_id arac_veh_save; sleep 3
  shot main-$mode 2
  # --- odometer ---
  tap_id arac_main_km; sleep 2
  type_in arac_dlg_number "125000"
  shot km-dialog-$mode 1
  hide_kb; tap_id arac_dlg_ok; sleep 2
  log "km now: $(text_of arac_main_km)"
  # --- fuel record ---
  tap_id arac_main_quick_fuel; sleep 3
  type_in arac_rec_km "125400"
  type_in arac_rec_liters "40"
  type_in arac_rec_price "42.5"
  log "total auto: $(text_of arac_rec_total)"
  hide_kb; shot fuel-$mode 1
  tap_id arac_rec_save; sleep 3
  # second full fill-up for consumption
  tap_id arac_main_quick_fuel; sleep 3
  type_in arac_rec_km "125950"
  type_in arac_rec_liters "38"
  type_in arac_rec_total "1700"
  hide_kb; shot fuel2-$mode 1
  tap_id arac_rec_save; sleep 3
  # --- service record ---
  tap_id arac_main_quick_service; sleep 3
  tap has "$(L 'Oil change' 'Yağ değişimi')"
  swipe_up; swipe_up
  type_in arac_rec_cost "2500"
  log "update item switch: $(dump; grep -c arac_rec_update_item smoke-out/ui.xml)"
  hide_kb; shot service-$mode 1
  tap_id arac_rec_save; sleep 3
  # --- expense ---
  tap_id arac_main_quick_expense; sleep 3
  tap has "$(L 'Car wash' 'Yıkama')"
  swipe_up; swipe_up
  type_in arac_rec_cost "150"
  type_in arac_rec_note "Kopuklu"
  hide_kb; shot expense-$mode 1
  tap_id arac_rec_save; sleep 3
  shot main-after-$mode 2
  # --- new reminder: tires by date + custom title ---
  swipe_up; swipe_up
  tap_id arac_main_add_item; sleep 2
  shot choice-$mode 1
  tap has "$(L 'Periodic service' 'Periyodik bakım')"; sleep 3
  shot item-new-top-$mode 1
  swipe_up
  type_in arac_item_title "Buyuk bakim"
  swipe_up
  type_in arac_item_due_km "140000"
  shot item-new-$mode 1
  swipe_up; swipe_up; shot item-new2-$mode 1
  tap_id arac_item_save; sleep 3
  top; shot reminders-$mode 2; swipe_up; shot reminders2-$mode 2
  # --- open a reminder and mark done ---
  tap_id arac_main_item_title; sleep 3
  shot item-existing-$mode 1
  tap_id arac_item_mark_done; sleep 2
  shot done-sheet-empty-$mode 1
  type_in arac_item_done_cost "3000"
  hide_kb; shot done-sheet-$mode 1
  tap_id arac_item_done_save; sleep 2
  shot item-after-done-$mode 1
  adb shell input keyevent 4; sleep 2
  # --- tabs ---
  top
  tap_id arac_main_tabs 1 3; shot history-$mode 2; swipe_up; shot history2-$mode 2
  top; tap_id arac_main_tabs 2 3; shot stats-$mode 2; swipe_up; shot stats2-$mode 2; swipe_up; shot stats3-$mode 2
  top; tap_id arac_main_tabs 0 3; sleep 1
  # --- edit vehicle ---
  tap_id arac_main_edit_vehicle; sleep 3; shot vehicle-edit-$mode 1; adb shell input keyevent 4; sleep 2
  # --- FAB menu ---
  tap_id arac_main_fab; sleep 2; shot fab-$mode 1; adb shell input keyevent 4; sleep 1
  # --- settings ---
  adb shell am start -W -n $P/.ui.SettingsActivity >> $OUT/steps.txt 2>&1
  shot settings-$mode 4
  tap text "$(L 'Reminder time' 'Hatırlatma saati')"
  shot time-dialog-$mode 2
  type_in arac_set_time_hour "7"
  hide_kb; tap_id arac_set_time_save; sleep 1; log "reminder row: $(dump; grep -o '07:00' smoke-out/ui.xml | head -1)"
  swipe_up; shot settings2-$mode 2; swipe_up; shot settings3-$mode 2; swipe_up; shot settings4-$mode 2
  adb shell am force-stop $P; sleep 2
done
# test notification
adb shell am start -W -n $P/.ui.SettingsActivity >> $OUT/steps.txt 2>&1; sleep 3
tap text "Deneme bildirimi gönder"; sleep 2
adb shell cmd statusbar expand-notifications; shot notification 3
adb shell cmd statusbar collapse
adb logcat -d -b crash > $OUT/crash.txt
adb logcat -d '*:E' > $OUT/errors.txt
adb logcat -d > $OUT/full.txt
echo "--- crash buffer ---"; head -150 $OUT/crash.txt
grep -iE "aracbakim|AndroidRuntime|FATAL" $OUT/full.txt | head -80
grep -E "typed|words|total|km now|NOT FOUND|reminder row" $OUT/steps.txt
