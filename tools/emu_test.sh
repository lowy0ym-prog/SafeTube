#!/bin/bash
# Runs inside the CI emulator. Output goes to ./shots (committed to branch "shots" by the workflow).
mkdir -p shots
PKG=com.lowy.safetube.oss
APK=$(ls apk/*.apk | head -1)
adb install -r "$APK" > shots/install.txt 2>&1
adb logcat -c
shot() { adb exec-out screencap -p > "shots/$1.png"; adb shell uiautomator dump /sdcard/$1.xml >/dev/null 2>&1; adb pull /sdcard/$1.xml shots/$1.xml >/dev/null 2>&1; }
tapnode() { python3 - "$1" "$2" "${3:-9999}" "${4:-0}" <<'PY'
import re,sys
x=open(sys.argv[1],encoding='utf-8').read(); key=sys.argv[2].lower()
for m in re.finditer(r'<node[^>]*>',x):
    n=m.group(0)
    t=(re.search(r' text="([^"]*)"',n) or [0,''])[1]+(re.search(r'content-desc="([^"]*)"',n) or [0,''])[1]
    b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
    if key in t.lower() and b and int(b.group(1))<int(sys.argv[3]) and int(b.group(1))>=int(sys.argv[4]):
        a,bb,c,d=map(int,b.groups()); print((a+c)//2,(bb+d)//2); sys.exit(0)
print("NONE")
PY
}
# clickable rows of a dump: "x y label"
rows() { python3 - "$1" <<'PY'
import re,sys
x=open(sys.argv[1],encoding='utf-8').read()
seen=set()
for m in re.finditer(r'<node[^>]*>',x):
    n=m.group(0)
    if 'clickable="true"' not in n: continue
    b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
    if not b: continue
    a,bb,c,d=map(int,b.groups())
    if c-a<5 or d-bb<5: continue
    # label: own text or desc, else text of children inside bounds
    t=(re.search(r' text="([^"]*)"',n) or [0,''])[1] or (re.search(r'content-desc="([^"]*)"',n) or [0,''])[1]
    if not t:
        for m2 in re.finditer(r'<node[^>]*text="([^"]+)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x):
            tt,a2,b2,c2,d2=m2.group(1),*map(int,m2.groups()[1:])
            if a2>=a and b2>=bb and c2<=c and d2<=d: t=tt; break
    key=(a,bb)
    if key in seen: continue
    seen.add(key); print((a+c)//2,(bb+d)//2,t.replace(' ','_') or 'unlabeled')
PY
}
titles() { cat shots/$1_*.xml 2>/dev/null | grep -o ' text="[^"]\{12,\}"' | sort -u; }

visit_channel() { # $1 = tag
  adb logcat -c
  adb shell am force-stop $PKG; sleep 2
  adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
  sleep 20
  adb shell input tap 28 52; sleep 3; shot $1_drawer
  read X Y <<< "$(tapnode shots/$1_drawer.xml freecodecamp 400 50)"; echo "$1 fcc tap: $X $Y" >> shots/steps.txt
  [ "$X" = "NONE" ] && return
  adb shell input tap $X $Y; sleep 25; shot $1_channel_0
  for i in 1 2 3 4 5 6 7 8; do adb shell input swipe 160 560 160 160 400; sleep 3; shot $1_channel_$i; done
  titles $1_channel > shots/$1_titles.txt
  adb logcat -d -v brief 2>/dev/null | grep SAFETUBE_FEED > shots/$1_feed.txt
}

# ---- Phase 1: baseline with default rules, first launch (also first-run seeding)
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > shots/launch.txt 2>&1
sleep 25; shot 01_home_25s
visit_channel base
shot 09_base_last

# ---- Phase 1b: scroll deep through the freeCodeCamp channel (old videos) and compare every title seen
# against the reviewed list: none of the 261 blocked titles may appear; allowed titles are positive controls.
mkdir -p shots/deep
adb shell am force-stop $PKG; sleep 2
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 20
adb shell input tap 28 52; sleep 3; shot deep_drawer
read X Y <<< "$(tapnode shots/deep_drawer.xml freecodecamp 400 50)"
adb shell input tap $X $Y; sleep 25
for i in $(seq 1 90); do
  adb shell uiautomator dump /sdcard/d.xml >/dev/null 2>&1; adb pull /sdcard/d.xml shots/deep/d_$i.xml >/dev/null 2>&1
  adb shell input swipe 160 560 160 130 350; sleep 3
done
python3 - <<'PY' > shots/deep_check.txt
import glob,re,html
seen=set()
for f in glob.glob('shots/deep/d_*.xml'):
    for m in re.finditer(r' text="([^"]{12,})"',open(f,encoding='utf-8').read()):
        seen.add(html.unescape(m.group(1)).strip().lower())
def load(p): return [l.strip().lower() for l in open(p,encoding='utf-8') if l.strip()]
def hit(t,seen):
    k=t[:28]
    return any(s.startswith(k) or k in s for s in seen)
bl=load('tools/fcc_blocked_titles.txt'); al=load('tools/fcc_allowed_titles.txt')
bh=[t for t in bl if hit(t,seen)]; ah=[t for t in al if hit(t,seen)]
print("distinct text lines seen:",len(seen))
print("allowed (positive control) titles seen:",len(ah))
print("BLOCKED titles seen (must be 0):",len(bh))
for t in bh: print("  LEAK:",t)
PY
rm -rf shots/deep

# ---- Phase 2: verification of the "named person" rule on the newest videos (RSS descriptions).
# Test name "beau" appears in credits ("created by @beau") of several recent freeCodeCamp videos.
adb shell "run-as $PKG sh -c 'echo beau > files/extra_blocked_people.txt'" > shots/hook.txt 2>&1
visit_channel beau
diff <(sort shots/base_titles.txt) <(sort shots/beau_titles.txt) > shots/titles_diff.txt
echo "titles base: $(wc -l < shots/base_titles.txt)  with-test-name: $(wc -l < shots/beau_titles.txt)" > shots/verify_summary.txt
echo "removed by test name (lines starting <):" >> shots/verify_summary.txt
grep '^<' shots/titles_diff.txt >> shots/verify_summary.txt
adb shell "run-as $PKG rm -f files/extra_blocked_people.txt"

# keyword check on baseline: titles of videos that must NOT appear
for k in "MCP Security" "Hybrid Search" "Gemini 4 Argon" "Dijkstra" "Apple Engineer" "Shaders" "Hong Kong Hackathon" "Zapier" "Godot Game" "Fine-Tuning Large" "Transformer"; do
  echo "$k: $(grep -ci "$k" shots/base_titles.txt)" >> shots/blocked_title_check.txt
done

# ---- Phase 3: player (playback itself is expected to fail: YouTube 403s the CI IP)
adb shell am force-stop $PKG; sleep 2
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 15
adb shell input tap 28 52; sleep 3
read X Y <<< "$(tapnode shots/base_drawer.xml "professor messer" 400 50)"
adb shell input tap $X $Y; sleep 20; shot 20_messer
adb shell input tap 160 400; sleep 10; shot 21_player_10s
adb shell input tap 160 100; sleep 2; shot 22_player_controls
adb shell input keyevent KEYCODE_BACK; sleep 2; adb shell input keyevent KEYCODE_BACK; sleep 2

# ---- Phase 4: walk every settings / menu screen
adb shell am force-stop $PKG; sleep 2
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 15
shot 30_main
adb shell input tap 300 52; sleep 2; shot 31_overflow
rows shots/31_overflow.xml > shots/31_rows.txt
# Administrator screen and Watched Video Cleaner (only look, no changes)
read AX AY <<< "$(tapnode shots/31_overflow.xml administrator)"; echo "admin tap: $AX $AY" > shots/walk_admin.txt
adb shell input tap $AX $AY; sleep 3; shot 35_admin
read NX NY <<< "$(tapnode shots/35_admin.xml "new pin")"; adb shell input tap $NX $NY; adb shell input text 2468; adb shell input keyevent KEYCODE_TAB
read RX2 RY2 <<< "$(tapnode shots/35_admin.xml "repeat pin")"; adb shell input tap $RX2 $RY2; adb shell input text 2468; adb shell input keyevent KEYCODE_BACK
sleep 1; shot 35b_admin_filled
read SX SY <<< "$(tapnode shots/35b_admin_filled.xml "save pin")"; adb shell input tap $SX $SY; sleep 3; shot 35c_admin_home
rows shots/35c_admin_home.xml > shots/35c_rows.txt
adb shell input swipe 160 500 160 200 300; sleep 1; shot 35d_admin_scrolled
for k in 1 2 3 4 5 6; do
  adb shell uiautomator dump /sdcard/lk.xml >/dev/null 2>&1; adb pull /sdcard/lk.xml shots/lk_$k.xml >/dev/null 2>&1
  grep -q "Lock new freeCodeCamp videos: " shots/lk_$k.xml && break
  adb shell input swipe 160 500 160 200 300; sleep 1
done
grep -o 'Lock new freeCodeCamp videos: [A-Z][A-Z]* (tap' shots/lk_$k.xml | head -1 > shots/lock_ui.txt
read LX LY <<< "$(tapnode shots/lk_$k.xml "videos: off" 9999)"
echo "lock tap: $LX $LY" >> shots/lock_ui.txt
if [ "$LX" != "NONE" ]; then
  adb shell input tap $LX $LY; sleep 2
  adb shell uiautomator dump /sdcard/lk2.xml >/dev/null 2>&1; adb pull /sdcard/lk2.xml shots/lk_after.xml >/dev/null 2>&1
  grep -o 'Lock new freeCodeCamp videos: [A-Z][A-Z]* (tap' shots/lk_after.xml | head -1 >> shots/lock_ui.txt
fi
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input tap 300 52; sleep 2
read WX WY <<< "$(tapnode shots/31_overflow.xml cleaner)"
adb shell input tap $WX $WY; sleep 3; shot 36_cleaner
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input tap 28 52; sleep 2; shot 32_drawer; rows shots/32_drawer.xml > shots/32_rows.txt
adb shell input swipe 100 500 100 100 300; sleep 1; shot 33_drawer_scrolled
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell input tap 300 52; sleep 2
read X Y <<< "$(tapnode shots/31_overflow.xml preferences)"
echo "settings tap: $X $Y" > shots/walk.txt
if [ "$X" != "NONE" ]; then
  adb shell input tap $X $Y; sleep 3; shot 40_settings
  rows shots/40_settings.xml > shots/40_rows.txt
  n=0
  while read -u 3 RX RY RL; do
    case "$RL" in Navigate_up) continue;; esac
    n=$((n+1)); [ $n -gt 14 ] && break
    echo "tap $n: $RX $RY $RL" >> shots/walk.txt
    adb shell input tap $RX $RY; sleep 2; shot 41_settings_item_$n
    adb shell input keyevent KEYCODE_BACK; sleep 1
    shot 41_after_back_$n
    # if a dialog / sub screen is still open, back once more to return to the list
    if ! grep -qi "$(head -1 shots/40_settings.xml | grep -o 'text="[^"]*"' | head -1 | cut -d'"' -f2 | head -c 5)" shots/41_after_back_$n.xml 2>/dev/null; then adb shell input keyevent KEYCODE_BACK; sleep 1; fi
  done 3< shots/40_rows.txt
fi

# ---- Phase 5: lock ON (switched through the admin screen above). Simulate 4 recent videos as "new" (test hook, used once).
adb shell "run-as $PKG sh -c 'cp /dev/null files/lock_forget.txt'" > /dev/null 2>&1
while read -u 3 -r ID; do adb shell "run-as $PKG sh -c 'echo $ID >> files/lock_forget.txt'"; done 3< tools/lock_forget_ids.txt
visit_channel lockon
t4() { while read -r t; do k=$(echo "${t:0:28}" | sed 's/&/\&amp;/g'); echo "  base:$(grep -ci -F "$k" shots/base_titles.txt) now:$(grep -ci -F "$k" shots/$1_titles.txt)  $t"; done < tools/lock_forget_titles.txt; }
{
echo "== A. lock ON, 4 videos pretend-new: now must be 0 (hidden)"; t4 lockon
} > shots/lock_check.txt
# ---- Phase 6: lock OFF (same method the button calls), videos were checked meanwhile -> visible again
adb shell "run-as $PKG sh -c 'echo off > files/lock_cmd.txt'"
visit_channel lockoff
{ echo "== B. lock OFF: the 4 must be visible again (now:1)"; t4 lockoff; } >> shots/lock_check.txt
# ---- Phase 7: lock ON again -> what is cleared at that moment stays visible
adb shell "run-as $PKG sh -c 'echo on > files/lock_cmd.txt'"
visit_channel lockback
{ echo "== C. lock turned ON again: the 4 cleared videos stay visible (now:1)"; t4 lockback;
  echo "titles: base $(wc -l < shots/base_titles.txt) lockon $(wc -l < shots/lockon_titles.txt) lockoff $(wc -l < shots/lockoff_titles.txt) lockback $(wc -l < shots/lockback_titles.txt)"; } >> shots/lock_check.txt

# ---- Phase 8: playlist covers (freeCodeCamp Playlists tab). Reads the app's own SAFETUBE_COVER log lines.
open_playlists() { # $1 = tag ; opens freeCodeCamp > Playlists, scrolls the whole tab
  adb logcat -c
  adb shell am force-stop $PKG; sleep 2
  adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 20
  adb shell input tap 28 52; sleep 3; shot $1_drawer
  read X Y <<< "$(tapnode shots/$1_drawer.xml freecodecamp 400 50)"; adb shell input tap $X $Y; sleep 20
  shot $1_ch; read PX PY <<< "$(tapnode shots/$1_ch.xml playlists)"; echo "$1 playlists tab: $PX $PY" >> shots/steps.txt
  adb shell input tap $PX $PY; sleep 15; shot $1_pl_0
  for i in $(seq 1 40); do adb shell input swipe 160 560 160 130 350; sleep 2; done
  shot $1_pl_end
  adb logcat -d -v brief 2>/dev/null | grep SAFETUBE_COVER | sed 's/^.*SAFETUBE_COVER[^:]*: //' | sort -u > shots/$1_cover.txt
}
adb shell "run-as $PKG rm -f files/lock_cmd.txt files/lock_forget.txt"
adb shell "run-as $PKG sh -c 'cp /dev/null files/cover_forget.txt'" > /dev/null 2>&1
while read -u 3 -r ID; do adb shell "run-as $PKG sh -c 'echo $ID >> files/cover_forget.txt'"; done 3< tools/cover_forget_ids.txt
open_playlists plA     # guard ON (default), 3 covers pretend-new
adb shell "run-as $PKG sh -c 'echo off > files/cover_cmd.txt'"
open_playlists plB     # guard OFF: new covers load
adb shell "run-as $PKG sh -c 'echo on > files/cover_cmd.txt'"
open_playlists plC     # guard ON again: what was seen while OFF stays
python3 - <<'PY' > shots/cover_check.txt
def load(p): 
    d={}
    for l in open(p,encoding='utf-8'):
        if ' | ' in l: st,t=l.rstrip('\n').split(' | ',1); d.setdefault(t,set()).add(st)
    return d
blocked=[l.strip() for l in open('tools/fcc_playlist_cover_blocked_titles.txt',encoding='utf-8') if l.strip()]
clear=[l.strip() for l in open('tools/fcc_playlist_cover_clear_titles.txt',encoding='utf-8') if l.strip()]
fg=[l.strip() for l in open('tools/cover_forget_titles.txt') if l.strip()]
for tag,label in (('plA','A guard ON (default)'),('plB','B guard OFF'),('plC','C guard ON again')):
    d=load(f'shots/{tag}_cover.txt')
    print(f'== {label}: playlists seen: {len(d)}')
    print('  woman-cover playlists seen:',sum(1 for t in blocked if t in d),'of',len(blocked),'| shown:',[t for t in blocked if 'shown' in d.get(t,())])
    print('  reviewed-clear playlists shown:',sum(1 for t in clear if 'shown' in d.get(t,())),'| hidden:',[t for t in clear if 'hidden' in d.get(t,()) and t not in fg])
    print('  pretend-new covers:',{t:sorted(d.get(t,[])) for t in fg})
    print('  not in my reviewed list (new/unknown) shown:',[t for t,s in d.items() if t not in blocked and t not in clear and 'shown' in s])
PY
# per-playlist "Hide this cover": tap the options button of the first visible playlist, choose the item
adb shell am force-stop $PKG; sleep 2; adb logcat -c
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 20
adb shell input tap 28 52; sleep 3; shot plD_drawer
read X Y <<< "$(tapnode shots/plD_drawer.xml freecodecamp 400 50)"; adb shell input tap $X $Y; sleep 20
shot plD_ch; read PX PY <<< "$(tapnode shots/plD_ch.xml playlists)"; adb shell input tap $PX $PY; sleep 15; shot plD_0
python3 - <<'PY' > shots/plD_opt.txt
import re
x=open('shots/plD_0.xml',encoding='utf-8').read()
for m in re.finditer(r'<node[^>]*options_button[^>]*>',x):
    b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',m.group(0)); a,bb,c,d=map(int,b.groups()); print((a+c)//2,(bb+d)//2); break
else: print("NONE")
PY
read OX OY < shots/plD_opt.txt; echo "options tap: $OX $OY" >> shots/steps.txt
if [ "$OX" != "NONE" ]; then adb shell input tap $OX $OY; sleep 2; shot plD_menu; read HX HY <<< "$(tapnode shots/plD_menu.xml "hide this cover")"; adb shell input tap $HX $HY; sleep 2; shot plD_after; fi
adb logcat -d -v brief 2>/dev/null | grep SAFETUBE_COVER | grep "hidden-by-user" > shots/plD_cover.txt

# ---- Phase 9: open one playlist page (header cover/banner), search screen, then random-input stress test
adb shell am force-stop $PKG; sleep 2; adb logcat -c
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 20
adb shell input tap 28 52; sleep 3
read X Y <<< "$(tapnode shots/plD_drawer.xml freecodecamp 400 50)"; adb shell input tap $X $Y; sleep 20
read PX PY <<< "$(tapnode shots/plD_ch.xml playlists)"; adb shell input tap $PX $PY; sleep 15
python3 - <<'PY' > shots/pl9_tap.txt
import re
x=open('shots/plD_0.xml',encoding='utf-8').read()
for m in re.finditer(r'<node[^>]*>',x):
    s=m.group(0)
    if 'thumbnail' in s.lower() and 'ImageView' in s:
        b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s); a,bb,c,d=map(int,b.groups()); print((a+c)//2,(bb+d)//2); break
else: print("NONE")
PY
read QX QY < shots/pl9_tap.txt; echo "playlist open tap: $QX $QY" >> shots/steps.txt
adb shell input tap 160 380; sleep 15; shot pl9_page; adb shell input keyevent 4; sleep 3; adb shell input swipe 160 500 160 200 300; sleep 2; adb shell input tap 160 380; sleep 15; shot pl9_page2
adb logcat -d -v brief 2>/dev/null | grep -E "SAFETUBE_COVER|SAFETUBE_AVATAR" | sed 's/^.*SAFETUBE_//' | sort | uniq -c > shots/pl9_log.txt
# search screen
adb shell am force-stop $PKG; sleep 2
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 20
shot s9_home
adb shell input tap 250 52; sleep 2; adb shell input text "python"; adb shell input keyevent 66; sleep 15; shot s9_search
# random-input stress test (no system keys / app switching), fixed seeds so it can be repeated
adb shell am force-stop $PKG; sleep 2; adb logcat -c
for seed in 11 42; do
  adb shell monkey -p $PKG --pct-syskeys 0 --pct-appswitch 0 --pct-nav 0 --pct-majornav 5 --throttle 250 -s $seed -v 1500 > shots/monkey_$seed.txt 2>&1
done
{ echo "monkey runs: 2 x 1500 events"; grep -hE "Events injected|CRASH|ANR|Network stats|// " shots/monkey_11.txt shots/monkey_42.txt | head -20
  echo "FATAL EXCEPTION lines in log: $(adb logcat -d 2>/dev/null | grep -c 'FATAL EXCEPTION')"
  echo "ANR lines in log: $(adb logcat -d 2>/dev/null | grep -c 'ANR in')"; } > shots/monkey_check.txt
shot s9_after_monkey

adb logcat -d -v time > shots/logcat_full.txt 2>&1
grep -E " E/| F/|AndroidRuntime|FATAL|SAFETUBE|Whitelist" shots/logcat_full.txt | grep -v "mdi\|MDD" | tail -300 > shots/logcat_filtered.txt
rm shots/logcat_full.txt
ls shots
