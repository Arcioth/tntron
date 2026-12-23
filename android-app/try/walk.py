#!/usr/bin/env python3
"""Walks through the app on a connected phone, checks that it does what it should and keeps a picture of every page.

walk.py OUT [part...]  parts: start play pages designs life tablet
"""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET

PKG = "com.arcioth.tntron"
OUT = sys.argv[1]
PARTS = sys.argv[2:] or ["start", "play", "pages", "designs", "life", "tablet"]
os.makedirs(OUT, exist_ok=True)
bad = []
shots = 0


def adb(*a, binary=False, timeout=60):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    return r.stdout if binary else r.stdout.decode(errors="replace")


def sh(cmd, timeout=60):
    return adb("shell", cmd, timeout=timeout).replace("\r", "")


def shot(name):
    global shots
    shots += 1
    path = f"{OUT}/{shots:02d}-{name}"
    open(path + ".png", "wb").write(adb("exec-out", "screencap", "-p", binary=True))
    subprocess.run(["convert", path + ".png", "-resize", "330x700", "-quality", "82", "-fill", "white", "-undercolor", "#000c", "-gravity", "south", "-pointsize", "13", "-annotate", "0", f"{shots:02d} {name}", path + ".jpg"])
    os.remove(path + ".png")


def check(what, ok, more=""):
    print(("ok    " if ok else "WRONG ") + what + (f"  ({more})" if more else ""), flush=True)
    if not ok:
        bad.append(what)
    return ok


def nodes():
    for _ in range(4):
        r = sh("uiautomator dump /sdcard/u.xml 2>&1")
        if "dumped" in r:
            try:
                return [n.attrib for n in ET.fromstring(sh("cat /sdcard/u.xml")).iter("node")]
            except ET.ParseError:
                pass
        time.sleep(1)
    return []


def middle(n):
    a, b, c, d = map(int, re.findall(r"\d+", n["bounds"]))
    return (a + c) // 2, (b + d) // 2


def find(text, all=None, part=False):
    hits = [n for n in (all if all is not None else nodes()) if text in (n["text"], n["content-desc"]) or part and (text in n["text"] or text in n["content-desc"])]
    return hits


def tap(text, part=False, last=False, hold=False, need=True):
    hits = find(text, part=part)
    if not hits:
        if need:
            check(f"there is something called '{text}' to tap", False, ", ".join(sorted({n["text"] or n["content-desc"] for n in nodes()} - {""}))[:400])
        return False
    x, y = middle(hits[-1 if last else 0])
    sh(f"input swipe {x} {y} {x} {y} 900" if hold else f"input tap {x} {y}")
    time.sleep(0.9)
    return True


def session():
    d = sh("dumpsys media_session")
    i = d.find("package=" + PKG)
    d = d[i:i + 4000] if i >= 0 else ""
    m = re.search(r"state=(?:PlaybackState \{state=)?(\w+)(?:\((\d+)\))?, position=(\d+)", d)
    t = re.search(r"description=([^\n]*)", d)
    state = m and (m.group(2) or m.group(1))
    return {"playing": state in ("3", "PLAYING"), "at": int(m.group(3)) if m else -1, "what": t.group(1) if t else "", "raw": d[:900]}


def alive():
    return bool(sh(f"pidof {PKG}").strip())


def log():
    t = sh("logcat -d -v brief *:W", timeout=60)
    keep = [l for l in t.splitlines() if re.search(r"AndroidRuntime|tntron|ExoPlayer|MediaSession|MediaCodecAudio|AudioTrack|StrictMode|Compose|ForegroundService|FATAL|ANR in|Not allowed|BackgroundService", l) and "avc:" not in l]
    return keep


def size():
    return map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])


def swipe_up():
    w, h = size()
    sh(f"input swipe {w // 2} {int(h * .72)} {w // 2} {int(h * .36)} 350")
    time.sleep(0.7)


def swipe_down():
    w, h = size()
    sh(f"input swipe {w // 2} {int(h * .36)} {w // 2} {int(h * .8)} 120")
    time.sleep(0.7)


def words(all=None):
    return " | ".join(sorted({n["text"] or n["content-desc"] for n in (nodes() if all is None else all)} - {""}))[:500]


def front():
    """Brings the app back when a step has left it."""
    if PKG not in sh("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'"):
        start()


def page(name):
    """Goes to one of the pages in the bar at the bottom, closing what is open on the way."""
    front()
    for _ in range(4):
        if tap(name, last=True, need=False):
            return True
        sh("input keyevent BACK")
        time.sleep(0.6)
        front()
    return check(f"the page '{name}' can be reached", False, words())


def open_from(where, name):
    """Opens an entry of a page, which may still be scrolled to where it was left."""
    page(where)
    if tap(name, need=False):
        return True
    swipe_down(); swipe_down()
    for _ in range(4):
        if tap(name, need=False):
            return True
        swipe_up()
    return check(f"'{name}' is on the page {where}", False, words())


def media(key, wait=2.0):
    sh("cmd media_session dispatch " + key)
    time.sleep(wait)


def start():
    print(sh(f"am start -W -n {PKG}/.MainActivity").strip().replace("\n", ", "))
    time.sleep(3)


if "start" in PARTS:
    sh("logcat -c")
    start()
    check("the app starts", alive())
    shot("first-start")
    page("Folders"); shot("asks-first")
    if tap("Allow"):
        time.sleep(1.5); shot("android-asks")
        tap("Allow", need=False)
        time.sleep(3)
    sh(f"pm grant {PKG} android.permission.READ_MEDIA_AUDIO"); sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
    if not find("Night drive", part=True):
        time.sleep(4)
    all = nodes()
    check("the phone's folders are listed", bool(find("Night drive", all, True)), " | ".join(sorted({n["text"] or n["content-desc"] for n in all} - {""}))[:400])
    shot("folders")

if "play" in PARTS:
    page("Folders"); tap("Night drive", part=True); shot("folder")
    tap("Last Tram Home", part=True); time.sleep(3)
    a = session(); time.sleep(3); b = session()
    check("a song plays", a["playing"] and b["playing"], f"{b['what']}, {a['at']} ms, then {b['at']} ms")
    media("pause"); page("Song"); shot("paused"); media("play", 6); shot("playing"); time.sleep(3); shot("playing-later")
    names = []
    names.append(session()["what"])
    for k in range(2):
        media("next", 3.5); c = session(); names.append(c["what"]); check("the next song plays", c["playing"], c["what"]); shot(f"next-{k + 1}")
    check("three different songs came", len(set(names)) == 3, " / ".join(names))
    sh("cmd statusbar expand-notifications"); time.sleep(2); shot("notification"); sh("cmd statusbar collapse"); time.sleep(1)
    media("pause"); check("pause pauses", not session()["playing"])

if "pages" in PARTS:
    media("pause")
    page("Sound"); shot("sound"); swipe_up(); shot("sound-2")
    page("Setup"); shot("setup"); swipe_up(); shot("setup-2")
    for n in ("YouTube", "Podcasts", "Stream", "Stats", "Extensions", "Design", "Colours", "Motion", "Sleep", "Music folders", "Linked PC", "Lyrics", "About"):
        if not open_from("Setup", n):
            continue
        time.sleep(1)
        if check(f"'{n}' opens", alive()):
            shot(n.lower().replace(" ", "-"))
        else:
            start()

if "designs" in PARTS:
    setup = "Setup"
    for d in ("Disc", "Android", "Panels", "Cover", "Pixel"):
        open_from(setup, "Design"); tap(d); time.sleep(1.5); setup = "Setup" if d == "Pixel" else "Settings"
        check(f"the design {d} draws", alive()); shot(f"{d.lower()}-list")
        sh("input keyevent BACK"); time.sleep(0.6)
        for p in {"Disc": ("Song", "Folders", "Sound", "Settings"), "Android": ("Library", "Sound", "Settings"), "Panels": ("Player", "Library", "Sound", "Settings"), "Cover": ("Player", "Library", "Sound", "Settings"), "Pixel": ("Song",)}[d]:
            page(p); shot(f"{d.lower()}-{p.lower()}")

if "life" in PARTS:
    start(); media("play", 3)
    check("play starts it again", session()["playing"])
    sh("input keyevent HOME"); time.sleep(10); s = session(); check("music goes on behind other apps", s["playing"], f"at {s['at']} ms")
    sh("input keyevent SLEEP"); time.sleep(8); s = session(); check("music goes on with the screen off", s["playing"], f"at {s['at']} ms")
    sh("locksettings set-disabled false"); sh("input keyevent WAKEUP"); time.sleep(0.5); sh("input keyevent SLEEP"); time.sleep(1)
    sh("input keyevent WAKEUP"); time.sleep(2); shot("lock-screen"); sh("wm dismiss-keyguard"); time.sleep(1)
    before = session()["what"]; media("pause"); sh("input keyevent HOME"); time.sleep(1)
    sh(f"am force-stop {PKG}"); time.sleep(1); start(); time.sleep(2); shot("after-restart")
    media("play", 3); s = session(); check("it comes back with the same song", s["what"] == before and s["playing"], f"{before} / {s['what']}")
    media("pause")

if "tablet" in PARTS:
    media("pause"); sh("wm size 1600x2560"); sh("wm density 320"); sh("settings put system accelerometer_rotation 0")
    for turn, name in ((1, "wide"), (0, "tall")):
        sh(f"settings put system user_rotation {turn}"); time.sleep(3); start(); shot("tablet-" + name); check(f"the {name} tablet draws", alive())
    sh("wm size reset"); sh("wm density reset"); sh("settings put system user_rotation 0")

keep = log()
crash = [l for l in keep if "FATAL" in l or "AndroidRuntime" in l]
check("no crash in the log", not crash)
print("--- log"); print("\n".join(l[:400] for l in keep[-140:]))
print(f"--- {len(bad)} wrong: " + "; ".join(bad) if bad else "--- all right")
