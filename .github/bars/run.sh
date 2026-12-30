set -x
mkdir -p out; rm -f out/*
($ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --list 2>/dev/null | grep -E "system-images;android-3[6-9]" | grep x86_64 > out/images.txt)
(cd .github/bars && python3 -m http.server 8000 >/dev/null 2>&1 &)
adb install -r old.apk
P=app.flump.klickdock
for p in POST_NOTIFICATIONS CAMERA; do adb shell pm grant $P android.permission.$p || true; done
adb shell dumpsys webviewupdate | grep -i current > out/webview.txt
adb logcat -c
shot(){ adb exec-out screencap -p > out/$1.png; }
me(){ adb shell input motionevent $1 $2 $3; }
open(){ adb shell am start -W -a android.intent.action.VIEW -d "$1" -p $P; sleep $2; }
run(){ # name x yhigh ylow url wait
 n=$1; x=$2; hi=$3; lo=$4
 open "$5" $6; shot $n-0-loaded
 # a slow drag by hand, stopping for a picture, up then back down
 me DOWN $x $lo; k=0; y=$lo; s=$(( (lo-hi)/12 ))
 for i in 1 2 3 4 5 6 7 8 9 10 11 12; do y=$((y-s)); me MOVE $x $y; k=$((k+1)); [ $((k%2)) = 0 ] && shot $n-1-up$(printf %02d $k); done
 for i in 1 2 3 4 5 6 7 8 9; do y=$((y+s)); me MOVE $x $y; k=$((k+1)); [ $((k%2)) = 0 ] && shot $n-2-down$(printf %02d $k); done
 me UP $x $y; sleep 2; shot $n-3-let-go
 adb shell screenrecord --time-limit 22 --bit-rate 8000000 /sdcard/$n.mp4 & r=$!
 sleep 2
 adb shell input swipe $x $lo $x $hi 1500; sleep 1
 adb shell input swipe $x $hi $x $lo 1500; sleep 1
 adb shell input swipe $x $lo $x $hi 250; sleep 2
 adb shell input swipe $x $hi $x $lo 250; sleep 2
 adb shell input swipe $x $lo $x $((lo-60)) 300; sleep 2
 wait $r; adb pull /sdcard/$n.mp4 out/ ; shot $n-4-end; }
adb shell settings put system accelerometer_rotation 0
adb shell wm size 1080x1528; adb shell wm density 210; adb shell settings put system user_rotation 1; sleep 3
open "http://10.0.2.2:8000/page.html" 25; adb shell input keyevent BACK; sleep 2
run old 900 300 900 "http://10.0.2.2:8000/page.html" 8
adb uninstall $P; adb install new.apk; for p in POST_NOTIFICATIONS CAMERA; do adb shell pm grant $P android.permission.$p || true; done
open "http://10.0.2.2:8000/page.html" 25; adb shell input keyevent BACK; sleep 2; shot first
run tablet 900 300 900 "http://10.0.2.2:8000/page.html" 8
run bbc 900 300 900 "https://www.bbc.co.uk/" 20
open "http://10.0.2.2:8000/page.html" 5; adb shell input tap 1437 136; sleep 3
run side 900 300 900 "http://10.0.2.2:8000/page.html" 6
adb shell settings put system user_rotation 0; adb shell wm size 1080x2340; adb shell wm density 420; sleep 4
run phone 700 800 1800 "http://10.0.2.2:8000/page.html" 10
adb logcat -d > out/log.txt; grep -nE "FATAL|AndroidRuntime" out/log.txt | head
pkill -f "http.server 8000"
true
