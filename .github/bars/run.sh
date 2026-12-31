set -x
mkdir -p out; rm -rf out/*
(cd .github/bars && python3 serve.py >/dev/null 2>&1 &)
P=app.flump.klickdock; U=http://10.0.2.2:8000
adb shell dumpsys webviewupdate | grep -i current > out/webview.txt
open(){ adb shell am start -W -a android.intent.action.VIEW -d "$1" -p $P; sleep $2; }
find(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb shell cat /sdcard/u.xml > u.xml; python3 - "$1" <<'P'
import re,sys
s=open('u.xml').read()
for n in re.findall(r'<node[^>]*>',s):
    if re.search('(content-desc|text)="'+sys.argv[1],n):
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n).group(1)))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
P
}
tap(){ adb shell input tap $1; }
adb shell settings put system accelerometer_rotation 0; adb shell settings put system show_touches 1
adb shell wm size 1528x1080; adb shell wm density 210; adb shell settings put system user_rotation 0; sleep 3
rec(){ adb shell screenrecord --time-limit $2 --bit-rate 8000000 /sdcard/$1.mp4 & r=$!; sleep 1.5; }
fin(){ wait $r; adb pull /sdcard/$1.mp4 out/; adb exec-out screencap -p > out/$1-end.png; }
trace(){ # what the app is doing, several times a second, from a cold start
 adb shell am force-stop $P; sleep 3; adb shell rm -rf '/data/anr/*'
 adb shell am start -a android.intent.action.VIEW -d "$U/wide.html?load" -p $P
 for i in $(seq 1 40); do sleep 0.35; adb shell 'kill -3 $(pidof '$P')'; done; sleep 2
 mkdir -p out/$1-anr; adb pull /data/anr out/$1-anr/ >/dev/null; for f in $(command find out/$1-anr -type f); do python3 .github/bars/main.py "$f"; done > out/$1-main.txt; rm -rf out/$1-anr; }
go(){ n=$1
 for p in POST_NOTIFICATIONS CAMERA; do adb shell pm grant $P android.permission.$p || true; done
 adb shell cmd package compile -m speed -f $P
 adb shell am start -W -n $P/$(adb shell cmd package resolve-activity --brief $P | tail -1 | cut -d/ -f2 | tr -d '\r'); sleep 12
 K="$(find Skip)"; tap "${K:-1466 74}"; sleep 3
 open "$U/wide.html?a" 25; K="$(find 'Not now')"; [ -n "$K" ] && tap "$K"; sleep 3
 for u in $U/wide.html?b https://www.bbc.co.uk/ https://github.com/Flumpster/KlickDock https://en.wikipedia.org/wiki/Moon https://www.theverge.com/ "$U/wide.html?busy" https://www.engadget.com/ https://developer.mozilla.org/ https://techcrunch.com/ https://github.com/torvalds/linux https://en.wikipedia.org/wiki/Sun https://www.nasa.gov/news/ https://www.theguardian.com/uk $U/wide.html?c https://github.com/android https://en.wikipedia.org/wiki/Mars https://stackoverflow.com/ https://www.python.org/ https://arstechnica.com/ https://github.com/chromium/chromium https://en.wikipedia.org/wiki/Venus https://www.bbc.co.uk/news https://www.bbc.co.uk/sport $U/wide.html?d https://www.kernel.org/ https://en.wikipedia.org/wiki/Pluto $U/wide.html?e; do open "$u" 2.5; done; sleep 8
 adb exec-out screencap -p > out/$n-many.png
 T="1437 135"; S="1494 65"
 if [ $n = new ]; then
 rec $n-still 10; for i in 1 2; do tap "$T"; sleep 2; tap "$S"; sleep 2; done; fin $n-still
 rec $n-load 18; open "$U/wide.html?load" 2; for i in 1 2 3; do tap "$T"; sleep 2; tap "$S"; sleep 2; done; fin $n-load
 rec $n-quick 14; for i in 1 2 3 4; do tap "$T"; tap "$S"; done; sleep 2; tap "$T"; fin $n-quick; tap "$S"; sleep 2
 rec $n-nasa 26; open "https://www.nasa.gov/" 4; for i in 1 2 3; do tap "$T"; sleep 3; tap "$S"; sleep 3; done; fin $n-nasa
 rec $n-git 26; open "https://github.com/Flumpster/KlickDock" 3; for i in 1 2 3; do tap "$T"; sleep 2.5; tap "$S"; sleep 2.5; done; adb shell input swipe 900 800 900 300 300; sleep 1; adb shell input swipe 900 300 900 800 300; sleep 1; tap "$T"; sleep 2; adb shell input swipe 900 800 900 300 600; fin $n-git; adb shell input swipe 900 300 900 900 200; sleep 2; tap "$S"; sleep 2
 rec $n-start 18; tap "1478 66"; sleep 3; for i in 1 2 3; do tap "$T"; sleep 2; tap "$S"; sleep 2; done; fin $n-start
 fi
 true
 adb shell am force-stop $P; sleep 2
 rec $n-cold 45; adb shell am start -a android.intent.action.VIEW -d "https://www.nasa.gov/" -p $P; sleep 20; for i in 1 2 3 4 5 6; do tap "$T"; sleep 2; tap "$S"; sleep 2; done; fin $n-cold; }
adb root; sleep 4
adb logcat -c
adb install -r new.apk; go new
true
adb logcat -d > log.txt; grep -nE "FATAL|ANR in|Skipped [0-9]+ frames|Davey" log.txt | cut -c1-220 | head -120 > out/crash.txt
pkill -f serve.py
true
