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
go(){ n=$1
 for p in POST_NOTIFICATIONS CAMERA; do adb shell pm grant $P android.permission.$p || true; done
 adb shell am start -W -n $P/$(adb shell cmd package resolve-activity --brief $P | tail -1 | cut -d/ -f2 | tr -d '\r'); sleep 12
 K="$(find Skip)"; tap "${K:-1466 74}"; sleep 3; adb exec-out screencap -p > out/$n-home.png
 open "$U/wide.html?a" 25; sleep 3; K="$(find 'Not now')"; [ -n "$K" ] && tap "$K"; sleep 3; adb exec-out screencap -p > out/$n-first.png
 cp u.xml out/$n-u.xml 2>/dev/null
 i=0; for u in $U/wide.html?b https://www.bbc.co.uk/ https://github.com/Flumpster/KlickDock https://en.wikipedia.org/wiki/Moon https://www.theverge.com/ "$U/wide.html?busy" https://www.engadget.com/ https://developer.mozilla.org/ https://techcrunch.com/ https://github.com/torvalds/linux https://en.wikipedia.org/wiki/Sun https://www.nasa.gov/news/ https://www.theguardian.com/uk $U/wide.html?c https://github.com/android https://en.wikipedia.org/wiki/Mars https://stackoverflow.com/ https://www.python.org/ https://arstechnica.com/ https://github.com/chromium/chromium https://en.wikipedia.org/wiki/Venus https://www.bbc.co.uk/news https://www.bbc.co.uk/sport $U/wide.html?d https://www.kernel.org/ https://en.wikipedia.org/wiki/Pluto $U/wide.html?e; do open "$u" 3; done; sleep 8
 adb exec-out screencap -p > out/$n-many.png; adb shell dumpsys meminfo $P | grep -E "TOTAL|WebViews" > out/$n-mem.txt
 T="$(find "Tabs o")"; cp u.xml out/$n-u1.xml; [ -z "$T" ] && { adb exec-out screencap -p > out/$n-lost.png; return; }; tap "$T"; sleep 3; S="$(find 'Tabs ')"; adb exec-out screencap -p > out/$n-side.png; tap "$S"; sleep 3; echo "$n top=$T side=$S" >> out/spots.txt; cp u.xml out/$n-u.xml
 rec $n-still 16; for i in 1 2 3; do tap "$T"; sleep 2; tap "$S"; sleep 2; done; fin $n-still
 rec $n-load 24; open "$U/wide.html?load" 2; for i in 1 2 3; do tap "$T"; sleep 2; tap "$S"; sleep 2; done; tap "$T"; fin $n-load; tap "$S"; sleep 2
 rec $n-busy 22; open "$U/wide.html?load,busy" 3; for i in 1 2; do tap "$T"; sleep 3; tap "$S"; sleep 3; done; fin $n-busy
 rec $n-nasa 30; open "https://www.nasa.gov/" 5; for i in 1 2 3; do tap "$T"; sleep 3; tap "$S"; sleep 3; done; fin $n-nasa
 adb shell am force-stop $P; sleep 2
 rec $n-cold 45; adb shell am start -a android.intent.action.VIEW -d "https://www.nasa.gov/" -p $P; sleep 6; for i in 1 2 3 4 5; do tap "$T"; sleep 1.6; tap "$S"; sleep 1.6; done; adb shell input tap 700 40; sleep 2; for i in 1 2 3; do tap "$T"; sleep 1.6; tap "$S"; sleep 1.6; done; fin $n-cold
 adb shell am force-stop $P; sleep 2
 rec $n-coldload 40; adb shell am start -a android.intent.action.VIEW -d "$U/wide.html?load" -p $P; sleep 6; for i in 1 2 3 4 5 6; do tap "$T"; sleep 1.6; tap "$S"; sleep 1.6; done; tap "$T"; fin $n-coldload; tap "$S"; sleep 2
 N="$(find 'New tab')"; echo "$n new=$N" >> out/spots.txt
 rec $n-start 18; tap "$N"; sleep 3; for i in 1 2 3; do tap "$T"; sleep 2; tap "$S"; sleep 2; done; fin $n-start; }
adb logcat -c
adb install -r old.apk; go old
adb uninstall $P; adb install new.apk; go new
adb logcat -d > log.txt; grep -nE "FATAL|AndroidRuntime|Uncaught" log.txt | head -40 > out/crash.txt
pkill -f serve.py
true
