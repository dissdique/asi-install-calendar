#!/usr/bin/env bash
# Runs sample mode on an emulated phone, adds the widget and takes pictures.
set -x
mkdir -p shots; adb install -r ASI-Installs.apk || exit 1
tap() { # tap the first element whose text matches
  adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull /sdcard/u.xml u.xml >/dev/null
  read -r x y < <(python3 - "$1" <<'P'
import re,sys
for n in re.findall(r'<node [^>]*>',open('u.xml',encoding='utf-8').read()):
    t=re.search(r' text="([^"]*)"',n)
    if t and re.fullmatch(sys.argv[1],t[1],re.I):
        a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups());print((a+c)//2,(b+d)//2);break
P
)
  [ -n "$x" ] && adb shell input tap $x $y || echo "NOT FOUND: $1"; sleep 3; }
shot() { adb exec-out screencap -p > "shots/$1.png"; }
adb logcat -c; adb shell am start -W -n com.dissdique.asiinstalls/.MainActivity; sleep 4; shot 1-setup
tap 'Try with sample jobs'; shot 2-app
tap 'Add widget'; shot 3-pin; tap 'Add( to home screen| automatically)?'; sleep 2; adb shell input keyevent HOME; sleep 6; shot 4-widget
adb shell uiautomator dump /sdcard/u.xml; adb pull /sdcard/u.xml shots/home.xml
tap '.*10001 Sample Bank.*'; shot 6-preview-production; tap 'Install'; shot 7-preview-install
adb shell input keyevent BACK; sleep 2; shot 8-back
tap 'List ▾'; shot 9a-widget-week; tap 'Week ▾'; shot 9b-widget-month
adb shell am start -W -n com.dissdique.asiinstalls/.MainActivity; sleep 3; tap 'Week'; shot 9c-app-week; tap 'Month'; shot 9d-app-month; tap '4'; shot 9e-day-tapped
tap 'List'; tap '.*10008 Sample Church.*'; shot 9f-placeholder; tap 'Production'; shot 9g-placeholder-production; adb shell input keyevent BACK
adb shell input keyevent HOME; sleep 2; adb shell cmd uimode night yes; sleep 5; shot 5-widget-dark
adb logcat -d -s AndroidRuntime:E > shots/crashes.txt; cat shots/crashes.txt
! grep -q 'com.dissdique.asiinstalls' shots/crashes.txt
