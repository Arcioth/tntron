#!/usr/bin/env python3
"""Walks through the app on a connected phone, checks that it does what it should and keeps a picture of every page.

walk.py OUT [part...]  parts: buttons start play pages designs life tablet basics repeats ext file widget car pc online stream
The computer this runs on plays the PC: for `pc` tntron has to run on it with its messages in pc.log.
"""
import json, os, re, socket, subprocess, sys, time, traceback, zipfile
import xml.etree.ElementTree as ET

PKG = "com.arcioth.tntron"
OUT = sys.argv[1]
SDK = int(subprocess.run(["adb", "shell", "getprop", "ro.build.version.sdk"], capture_output=True).stdout.decode().strip() or 35)
PARTS = sys.argv[2:] or ["start", "play", "pages", "designs", "life", "tablet"]
os.makedirs(OUT, exist_ok=True)
HERE = os.path.dirname(os.path.abspath(__file__))
bad = []
shots = 0


def adb(*a, binary=False, timeout=60):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    return r.stdout if binary else r.stdout.decode(errors="replace")


def sh(cmd, timeout=60):
    return adb("shell", cmd, timeout=timeout).replace("\r", "")


def shot(name):
    """Keeps a picture of the screen. Returns how clearly Android's own three buttons stand out in it, 0 to 1."""
    global shots
    shots += 1
    path = f"{OUT}/{shots:02d}-{name}"
    open(path + ".png", "wb").write(adb("exec-out", "screencap", "-p", binary=True))
    r = subprocess.run(["convert", path + ".png", "-gravity", "south", "-crop", "100%x5%+0+0", "+repage", "-gravity", "center", "-crop", "70%x40%+0+0", "+repage", "-colorspace", "gray", "-crop", "3x1@", "+repage", "-format", "%[fx:maxima-minima] ", "info:"], capture_output=True)
    clear = min(map(float, r.stdout.split()), default=0)
    subprocess.run(["convert", path + ".png", "-resize", "330x700", "-quality", "82", "-fill", "white", "-undercolor", "#000c", "-gravity", "south", "-pointsize", "13", "-annotate", "0", f"{shots:02d} {name}", path + ".jpg"])
    os.remove(path + ".png")
    return clear


def line_at(share):
    """Rows of pixels around a place on the screen that are brighter than those above and below, at its left edge."""
    w, h = size(); top = int(h * (share - .02))
    r = subprocess.run(["convert", "png:-", "-crop", f"1x{int(h * .04)}+{int(w * .04)}+{top}", "+repage", "-colorspace", "gray", "-depth", "8", "gray:-"], input=adb("exec-out", "screencap", "-p", binary=True), capture_output=True).stdout
    return [top + i for i in range(3, len(r) - 3) if r[i] - max(r[i - 3], r[i + 3]) > 12]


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


def edges(n):
    return list(map(int, re.findall(r"\d+", n["bounds"])))


def middle(n):
    a, b, c, d = edges(n)
    return (a + c) // 2, (b + d) // 2


def holds(n, spot):
    a, b, c, d = edges(n)
    return a <= spot[0] <= c and b <= spot[1] <= d


def press(n):
    x, y = middle(n)
    sh(f"input tap {x} {y}")
    time.sleep(0.9)


def find(text, all=None, part=False):
    hits = [n for n in (all if all is not None else nodes()) if text in (n["text"], n["content-desc"]) or part and (text in n["text"] or text in n["content-desc"])]
    return hits


def colour(name):
    """How colourful the picture at the start of a line in a list is: 0 is plain grey."""
    hits = find(name, part=True)
    if not hits:
        return -1
    w, _ = size(); d = int(w * .1); y = middle(hits[0])[1] - d // 2
    r = subprocess.run(["convert", "png:-", "-crop", f"{d}x{d}+{int(w * .06)}+{y}", "+repage", "-colorspace", "HSL", "-channel", "G", "-separate", "+channel", "-format", "%[fx:mean]", "info:"], input=adb("exec-out", "screencap", "-p", binary=True), capture_output=True)
    return round(float(r.stdout or -1), 2)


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
    keep = [l for l in t.splitlines() if re.search(r"AndroidRuntime|Fatal signal|tntron|ExoPlayer|MediaSession|MediaCodecAudio|AudioTrack|StrictMode|Compose|ForegroundService|FATAL|ANR in|Not allowed|BackgroundService", l) and "avc:" not in l]
    return keep


def size():
    return map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])


def swipe_up():
    w, h = size()
    sh(f"input swipe {w // 2} {int(h * .7)} {w // 2} {int(h * .34)} 350")
    time.sleep(0.7)


def swipe_down():
    w, h = size()
    sh(f"input swipe {w // 2} {int(h * .36)} {w // 2} {int(h * .8)} 120")
    time.sleep(0.7)


def swipe_back():
    """As slow as swipe_up, so nothing is skipped."""
    w, h = size()
    sh(f"input swipe {w // 2} {int(h * .36)} {w // 2} {int(h * .72)} 350")
    time.sleep(0.7)


def words(all=None):
    return " | ".join(sorted({n["text"] or n["content-desc"] for n in (nodes() if all is None else all)} - {""}))[:500]


def front():
    """Brings the app back when a step has left it."""
    if PKG not in sh("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'"):
        launch()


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


KEYS = {"play": 126, "pause": 127, "next": 87, "previous": 88}


def media(key, wait=2.0):
    """A key of a headset."""
    sh(f"input keyevent {KEYS[key]}")
    time.sleep(wait)


def typing(text, field=None, enter=False):
    if field:
        seek(lambda all: find(field, all)); tap(field)  # the keyboard may cover it
    sh("input text '" + text.replace(" ", "%s") + "'")
    time.sleep(0.8)
    if enter:
        sh("input keyevent 66")
        time.sleep(0.8)


def until(ready, seconds=15):
    """Waits for something and says whether it came."""
    end = time.time() + seconds
    while time.time() < end:
        r = ready()
        if r:
            return r
        time.sleep(0.7)
    return ready()


def there(text, seconds=8):
    return bool(until(lambda: find(text, part=True), seconds))


def seek(want):
    """Looks for something on a page that may have to be scrolled: on from here, then back to the start."""
    everything = nodes(); hit = want(everything)
    for way in (swipe_up, swipe_back):
        while not hit:
            before = words(everything); way(); everything = nodes(); hit = want(everything)
            if words(everything) == before:
                break
    return hit


def scroll_to(text):
    return bool(seek(lambda all: find(text, all))) or check(f"'{text}' is on this page", False, words())


def row(text):
    """The line of a list that a text belongs to."""
    all = nodes()
    for hit in find(text, all):
        for n in all:
            if n["clickable"] == "true" and holds(n, middle(hit)):
                return n


def toggle(name, on=True):
    """Flips the switch that belongs to a line of a list."""
    def switch(all):
        # The name stands on a node of its own when a switch is made of several parts.
        named = [middle(n) for n in all if n["content-desc"] == name]
        return [n for n in all if n["checkable"] == "true" and any(holds(n, m) for m in named)]
    hit = seek(switch)
    if hit and middle(hit[0])[1] > list(size())[1] * .93:
        swipe_up(); hit = switch(nodes())  # only its edge was in sight, where Android listens for swipes
    if not hit:
        return check(f"there is a switch called '{name}'", False, " ".join(str(n) for n in find(name))[:900] or words())
    if (hit[0]["checked"] == "true") != on:
        x, y = middle(hit[0]); sh(f"input tap {x} {y}"); time.sleep(1.5); hit = switch(nodes())
    return check(f"'{name}' is {'on' if on else 'off'}", bool(hit) and (hit[0]["checked"] == "true") == on)


def rows_below(text, all=None):
    """The lines of a list under a heading or a key."""
    all = nodes() if all is None else all; mark = find(text, all); wide = list(size())[0] * .8
    if not mark:
        return []
    # The small player at the bottom is as wide as a line, too.
    player = [middle(n) for n in find("Next song", all)]; below = edges(mark[-1])[3]
    hits = [n for n in all if n["clickable"] == "true" and edges(n)[1] >= below - 4 and edges(n)[2] - edges(n)[0] > wide and not any(holds(n, m) for m in player)]
    return sorted(hits, key=lambda n: edges(n)[1])


def choose(name):
    """Picks a file in Android's own list of files."""
    time.sleep(3)
    if not find(name, part=True) and tap("Show roots", need=False):
        time.sleep(1); tap("Downloads", last=True, need=False); time.sleep(2)
    tap(name, part=True); time.sleep(3)


def wheel(name):
    """Turns the disc to an entry and opens it."""
    for _ in range(40):
        if tap("Open " + name, need=False):
            return True
        if not tap(name, need=False):
            tap("Next")
    return check(f"the disc has '{name}'", False, words())


parts = {}


def part(f):
    parts[f.__name__] = f
    return f


def launch():
    print(sh(f"am start -W -n {PKG}/.MainActivity").strip().replace("\n", ", "))
    time.sleep(3)
    clear()


def clear():
    """Virtual phones sometimes lose a program of their own; the message about it would hide the app."""
    for _ in range(3):
        hits = [n for n in nodes() if re.search(r"has stopped|keeps stopping|isn.t responding", n["text"]) and "tntron" not in n["text"]]
        if not hits:
            return
        print("the phone says:", hits[0]["text"]); tap("Close app", need=False) or tap("Wait", need=False) or sh("input keyevent BACK"); time.sleep(4)


@part
def start():
    sh("logcat -c")
    launch()
    check("the app starts", alive())
    shot("first-start")
    page("Folders"); shot("asks-first")
    if tap("Allow"):
        time.sleep(1.5); shot("android-asks")
        tap("Allow", need=False) or tap("ALLOW", need=False)
        time.sleep(3)
    for p in ("READ_MEDIA_AUDIO", "POST_NOTIFICATIONS") if SDK >= 33 else ("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE"):
        sh(f"pm grant {PKG} android.permission.{p}")
    if not find("Night drive", part=True):
        time.sleep(4)
    all = nodes()
    check("the phone's folders are listed", bool(find("Night drive", all, True)), " | ".join(sorted({n["text"] or n["content-desc"] for n in all} - {""}))[:400])
    shot("folders")

@part
def play():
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
    # The middle song has one before and one after it, so the card shows all keys.
    media("previous", 1); media("previous", 2); sh("cmd statusbar expand-notifications"); time.sleep(4); shot("notification"); sh("cmd statusbar collapse"); time.sleep(1)
    media("next"); media("pause"); check("pause pauses", not session()["playing"])

@part
def pages():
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
            launch()

@part
def buttons():
    """Many phones have three buttons at the bottom instead of the line for swiping, Samsung's even by default."""
    sh("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton"); time.sleep(5)


def buttons_info():
    """What Android believes to be behind its three buttons."""
    d = sh("dumpsys window windows"); i = d.find(PKG + "/" + PKG + ".MainActivity")
    print("window:", " ".join(re.findall(r"(?:apr|bhv|pfl|fl|vsysui|sysuil)=[^\n]*", d[i:i + 6000])[:6]))
    for l in sh("dumpsys window windows | grep -E 'Window #.*(NavigationBar|Taskbar)'").splitlines(): print("drawn by:", l.strip()[:200])
    for l in sh("dumpsys window displays | grep -iE 'appearance|NavBarColor|NavBarBack'").splitlines()[:8]: print("display:", l.strip()[:200])
    for l in sh("dumpsys activity service com.android.systemui/.SystemUIService LightBarController | head -60").splitlines(): print("bar:", l.strip()[:200])
    for l in sh("dumpsys activity service com.google.android.apps.nexuslauncher/com.android.quickstep.TouchInteractionService | grep -iE 'intensity|navbutton|isPhone|Darktheme|taskbarMode' | head -30").splitlines(): print("launcher:", l.strip()[:200])


@part
def designs():
    setup = "Setup"
    for d in ("Disc", "Android", "Panels", "Cover", "Pixel"):
        if d == "Android":  # Disc has its settings on a wheel
            page("Settings"); wheel("Design")
        else:
            open_from(setup, "Design")
        time.sleep(0.8); tap(d); time.sleep(1.5); setup = "Setup" if d == "Pixel" else "Settings"
        check(f"the design {d} draws", alive()); clear = {"list": shot(f"{d.lower()}-list")}
        sh("input keyevent BACK"); time.sleep(0.6)
        for p in {"Disc": ("Song", "Folders", "Sound", "Settings"), "Android": ("Library", "Sound", "Settings"), "Panels": ("Player", "Library", "Sound", "Settings"), "Cover": ("Player", "Library", "Sound", "Settings"), "Pixel": ("Song",)}[d]:
            page(p); clear[p] = shot(f"{d.lower()}-{p.lower()}")
            if (d, p) == ("Cover", "Player"):
                rows = line_at(.62); check("the cover runs out without a line", not rows, f"rows {rows}")
        if d == "Disc":
            page("Song"); was = session()["at"]; w, h = size()
            sh(f"input swipe {int(w * .25)} {int(h * .55)} {int(w * .7)} {int(h * .55)} 700"); time.sleep(1.5)
            check("turning the disc moves through the song", session()["at"] - was > 5000, f"from {was} to {session()['at']} ms"); shot("disc-turned")
        if not check(f"Android's three buttons can be seen in {d}", min(clear.values()) > .35, ", ".join(f"{k} {v:.2f}" for k, v in clear.items())) and d == "Disc":
            buttons_info()
            sh("input keyevent HOME"); time.sleep(2); launch(); print("after a visit to the home screen:", shot("back-from-home"))
            sh("cmd uimode night yes"); time.sleep(3); launch(); print("with a dark phone:", shot("dark-phone")); buttons_info()
            sh("cmd uimode night no"); time.sleep(3); launch(); print("with a light phone again:", shot("light-phone"))

@part
def life():
    launch(); media("play", 3)
    check("play starts it again", session()["playing"])
    sh("input keyevent HOME"); time.sleep(10); s = session(); check("music goes on behind other apps", s["playing"], f"at {s['at']} ms")
    sh("input keyevent SLEEP"); time.sleep(8); s = session(); check("music goes on with the screen off", s["playing"], f"at {s['at']} ms")
    sh("locksettings set-disabled false"); sh("input keyevent WAKEUP"); time.sleep(0.5); sh("input keyevent SLEEP"); time.sleep(1)
    sh("input keyevent WAKEUP"); time.sleep(2); shot("lock-screen"); sh("wm dismiss-keyguard"); time.sleep(1)
    # Half of a song has to be heard before the stats count it.
    until(lambda: session()["at"] > 46_000, 30); before = session()["what"]; media("pause"); sh("input keyevent HOME"); time.sleep(1)
    sh(f"am force-stop {PKG}"); time.sleep(1); launch(); time.sleep(2); shot("after-restart")
    media("play", 3); s = session(); check("it comes back with the same song", s["what"] == before and s["playing"], f"{before} / {s['what']}")
    media("pause"); open_from("Setup", "Stats"); time.sleep(1); shot("stats-heard")
    check("the stats still know what was heard", there("Most played", 3), words()); sh("input keyevent BACK")

@part
def tablet():
    media("pause"); sh("wm size 1600x2560"); sh("wm density 320"); sh("settings put system accelerometer_rotation 0")
    for turn, name in ((1, "wide"), (0, "tall")):
        sh(f"settings put system user_rotation {turn}"); time.sleep(3); launch(); shot("tablet-" + name); check(f"the {name} tablet draws", alive())
    sh("wm size reset"); sh("wm density reset"); sh("settings put system user_rotation 0")
    # Android can make all text larger.
    sh("settings put system font_scale 1.3"); time.sleep(3); launch()
    for p in ("Song", "Folders", "Sound", "Setup"):
        page(p); shot("large-text-" + p.lower())
    check("it draws with large text", alive()); sh("settings put system font_scale 1.0"); time.sleep(3); launch()


@part
def basics():
    """What one does every day: searching, favourites, the queue, folders that stay away, and other colours."""
    page("Folders"); tap("Night drive", part=True); tap("Last Tram Home", part=True); time.sleep(1); media("pause", 1)
    page("Folders"); tap("Search"); typing("ember juno", "Song or artist"); time.sleep(1); shot("search")
    check("the search finds a song by its title and artist", there("Ember Road"), words())
    tap("Ember Road", hold=True); time.sleep(0.5); shot("song-menu"); tap("Play next"); time.sleep(1)
    def queue():
        page("Folders"); tap("Next up"); time.sleep(0.5)
        return [n["text"] for n in nodes() if n["text"] in ("Last Tram Home", "Low Orbit", "Static Bloom", "Ember Road")]
    q = queue(); shot("next-up"); check("a song can be put after the one that plays", q[:2] == ["Last Tram Home", "Ember Road"], str(q))
    tap("Remove Ember Road"); q = queue(); check("and be taken out again", q[:2] == ["Last Tram Home", "Low Orbit"], str(q))
    page("Song"); tap("Like"); page("Folders"); check("a song that is liked is among the favourites", there("Favourites"), words()); shot("favourites")
    page("Song"); tap("Like"); page("Folders"); check("and only as long as it is liked", not find("Favourites"), words())
    open_from("Setup", "Music folders"); toggle("Gym", on=False); page("Folders"); check("a folder can stay away", not find("Gym") and bool(find("Slow Sunday")), words())
    open_from("Setup", "Music folders"); toggle("Gym"); page("Folders"); check("and come back", there("Gym"), words())
    for c in ("From the cover", "From the wallpaper"):
        open_from("Setup", "Colours")
        if tap(c, need=c == "From the cover" or SDK >= 31):
            time.sleep(1.5); page("Song"); shot("colours-" + c.split()[-1]); check(f"it draws in colours {c.lower()}", alive())
    open_from("Setup", "Colours"); tap("Openify"); check("and in its own again", there("Openify"))


@part
def repeats():
    """A part of a song again and again, a finger across the picture, and the end of a song as the end of the evening."""
    page("Folders"); tap("Night drive", part=True); tap("Last Tram Home", part=True); time.sleep(1)
    # A screen that never stands still cannot be read, so the music rests while the script looks for things.
    media("pause", 1); page("Sound"); key = seek(lambda all: find("Repeat a part", all))
    if check("there is a key for repeating a part", bool(key), words()):
        media("play", 4); press(key[0]); shot("repeats-from"); time.sleep(6); press(key[0]); shot("repeats-to")
        media("pause", 1); page("Song"); shot("repeats"); said = " ".join(n["text"] for n in find(" to ", part=True))
        t = [(int(m) * 60 + int(x)) * 1000 for m, x in re.findall(r"(\d+):(\d\d)", said)]; at = []
        if check("the song says which part repeats", len(t) == 2 and 3000 < t[1] - t[0] < 15_000, said or words()):
            media("play", 1)
            for _ in range(12):
                at.append(session()["at"]); time.sleep(1.5)
            check("the part plays again and again", any(y < x for x, y in zip(at, at[1:])) and min(at) >= t[0] - 1500 and max(at) <= t[1] + 1500, f"{said}: {at}")
        media("pause", 1); page("Sound"); key = seek(lambda all: find("Repeat a part", all)); press(key[0]); page("Song"); check("a third press ends it", not find(" to ", part=True), words())
    picture = find("Song position")
    if check("the picture can be rubbed", bool(picture), words()):
        a, b, c, d = edges(picture[0]); y = (b + d) // 2
        sh(f"input swipe {a + (c - a) // 4} {y} {a + (c - a) * 9 // 10} {y} 600"); time.sleep(1); shot("rubbed")
        check("a finger across the picture moves through the song", 78_000 < session()["at"] < 94_000, f"at {session()['at']} of 95000 ms")
    page("Sound"); seek(lambda all: find("Sleep timer", all)); tap("Sleep timer"); time.sleep(0.5); shot("sleep-timer"); tap("End of song"); media("play", 1)
    check("the music stops at the end of the song", until(lambda: not session()["playing"], 30) and "Low Orbit" in session()["what"], str(session()["what"])); shot("asleep")

@part
def ext():
    """The PC's extensions: switched on, looked at and pressed."""
    open_from("Setup", "Extensions"); time.sleep(1); shot("extensions")
    for n in ("Better Speed & Pitch Studio", "Better Themes", "Better Visualizer", "Neat Facts & Vibe Quips", "Playback Queue Manager", "Playlists (Folders)"):
        toggle(n)
    shot("extensions-on")
    page("Folders"); tap("Night drive", part=True); tap("Last Tram Home", part=True); time.sleep(2)
    page("Song"); time.sleep(2); shot("badges")
    open_from("Setup", "Speed & Pitch"); time.sleep(1.5); shot("speed")
    tap("1.25x"); ok = until(lambda: "speed=1.25" in session()["raw"], 6)
    check("an extension changes the speed", ok, session()["raw"][:300]); shot("speed-125")
    scroll_to("Normal"); tap("Normal"); check("and sets it back", until(lambda: "speed=1.0" in session()["raw"], 6))
    media("play", 1)
    # A screen that never stands still cannot be read, so the music rests while the script looks for things.
    media("pause", 1); open_from("Setup", "Visualizer+"); media("play", 2); shot("scene-flame")
    for scene in ("Snow", "Runner", "Circle", "Bars"):
        media("pause", 1); tap(scene); media("play", 2); shot("scene-" + scene.lower())
    media("pause", 1)
    open_from("Setup", "Playlists"); time.sleep(1); typing("Road trip", "Playlist folder name...", enter=True); time.sleep(1.5); shot("playlists")
    check("a new playlist is there by itself", there("Road trip (0)"), words())
    tap("Road trip (0)"); time.sleep(1); scroll_to("Add Current Track"); tap("Add Current Track"); time.sleep(4); shot("playlist-with-song")
    check("the song is in it", there("Road trip (1)"), words())
    scroll_to("Remove"); tap("Remove"); time.sleep(2); shot("android-asks-to-delete"); tap("Allow", need=False) or tap("ALLOW", need=False); time.sleep(3)
    check("and can be taken out of it", scroll_to("Road trip (0)"), words()); shot("playlist-without-song")
    scroll_to("Add Current Track"); tap("Add Current Track"); time.sleep(4)
    page("Folders"); check("the folder of the extension shows up with the others", there("Road trip")); shot("folders-with-new-one")
    open_from("Setup", "Neat Facts"); time.sleep(1); tap("Next Fact"); time.sleep(1); shot("neat-facts")
    open_from("Setup", "Extensions"); scroll_to("Better Themes"); tap("Better Themes"); time.sleep(1); shot("better-themes")
    if scroll_to("Nord"):
        tap("Nord"); time.sleep(1.5); shot("nord")
    page("Song"); shot("song-in-nord")
    open_from("Setup", "Colours"); time.sleep(0.5); check("the theme of the extension is chosen", there("Nord")); shot("colours-nord")
    front(); check("the app still runs", alive())


@part
def file():
    """An extension from a file: the Disc design, copied and given another name."""
    src = os.path.join(HERE, "../../extensions/design-disc")
    lua = open(src + "/main.lua").read().replace('slug = "disc"', 'slug = "mine"').replace('label = "Disc"', 'label = "My own"')
    man = open(src + "/manifest.json").read().replace("tntron.design-disc", "me.design-mine").replace("Disc Design", "My Own Design")
    with zipfile.ZipFile("mine.zip", "w") as z:
        z.writestr("design-mine/manifest.json", man); z.writestr("design-mine/main.lua", lua)
    json.dump({"tnt_format": "tntron-theme-v1", "name": "Walk", "config": {"label": "Walk Colours", "base": "#101a14", "text": "#fff4e0", "accent": "#ff7a50"}}, open("walk.tnt", "w"))
    for f in ("mine.zip", "walk.tnt"):
        adb("push", f, "/sdcard/Download/" + f)
    time.sleep(1); sh("content call --method scan_volume --uri content://media --arg external_primary")
    open_from("Setup", "Design"); swipe_up(); tap("Add a design"); choose("mine.zip"); shot("added")
    check("the new design is on the list", there("My own")); scroll_to("My own"); tap("My own"); time.sleep(1.5); shot("own-design")
    line = row("My own"); check("the list says which one is on", bool(line) and "true" in (line["checked"], line["selected"]), str(line))
    page("Settings"); check("the copied design draws", alive() and there("Folders"), words()); shot("own-settings"); wheel("Design"); tap("Pixel"); time.sleep(1.5); shot("pixel-again")
    # A theme that somebody made on the PC.
    open_from("Setup", "Colours"); scroll_to("Open a .tnt theme"); tap("Open a .tnt theme"); choose("walk.tnt"); shot("theme-opened")
    check("the colours of a .tnt file are on", there("Walk Colours"), words()); page("Song"); shot("song-in-walk-colours")


@part
def widget():
    media("play", 1)
    open_from("Setup", "Widget"); time.sleep(2); shot("widget-asks")
    for word in ("Add to home screen", "Add automatically", "Add to Home screen", "ADD AUTOMATICALLY"):
        if tap(word, need=False):
            break
    time.sleep(2); sh("input keyevent HOME"); time.sleep(3); shot("widget")
    s = session(); was = s["playing"]; title = s["what"].split(", ")[0]
    check("the widget shows the song that plays", bool(title) and there(title), f"{title}: {words()}")
    tap("Pause" if was else "Play", last=True); time.sleep(2); check("its key works", session()["playing"] != was); shot("widget-pressed")
    launch()


@part
def car():
    """The screen of a car, played by app/src/androidTest."""
    adb("install", "-r", "try/test.apk")
    said = sh(f"am instrument -w -e class com.arcioth.tntron.CarTest {PKG}.test/androidx.test.runner.AndroidJUnitRunner", timeout=150)
    check("a car can browse and play", "OK (1 test)" in said, "\n".join(l for l in said.splitlines() if "at org.junit" not in l and "at java" not in l)[:2500])
    launch()


def pc_says():
    return open("pc.log", errors="replace").read()


def pc_now():
    return (re.findall(r"^now: (.*)", pc_says(), re.M) or [""])[-1]


@part
def pc():
    """tntron on this computer: linked with a code, controlled, and handed songs."""
    host = subprocess.check_output(["hostname", "-I"]).decode().split()[0]
    open_from("Setup", "Linked PC"); time.sleep(2); swipe_up()
    typing(host, "192.168.1.20", enter=True); time.sleep(3); shot("asks-for-code")
    def code():
        return re.findall(r"Code: (\d{3} ?\d{3})", pc_says())
    if not check("the PC shows a code", bool(until(code, 10)), pc_says()[-600:]):
        return
    check("the phone asks for the code", there("Type the code from your PC"), words())
    typing("123456" if code()[-1] != "123 456" else "654321", "000000"); time.sleep(2); shot("wrong-code")
    check("a wrong code is refused", not find("Linked over Wi-Fi", part=True))
    sh("input keyevent 67 67 67 67 67 67"); time.sleep(0.5)
    typing(code()[-1].replace(" ", "")); time.sleep(3); shot("linked")
    if not check("the phone is linked", there("Linked over Wi-Fi"), words()):
        return
    page("Song"); tap("Where it plays: This phone"); time.sleep(1); shot("where-to-play")
    name = socket.gethostname()
    if not (tap(name, need=False) or tap(name.split(".")[0], part=True, need=False)):
        check("the PC is in the list", False, words()); return
    sh("input keyevent BACK"); time.sleep(2); shot("pc-song")
    page("Folders"); time.sleep(3); shot("pc-folders"); check("the PC's folders are listed", there("Night drive"), words())
    seen = {n: colour(n) for n in ("Gym", "Night drive", "Slow Sunday")}
    check("with their pictures", min(seen.values()) > .08, seen)
    tap("Night drive", part=True); time.sleep(2); shot("pc-folder"); tap("Low Orbit", part=True)
    check("a song plays on the PC", until(lambda: "Low Orbit Playing" in pc_now(), 8), pc_now())
    page("Song"); time.sleep(2); shot("pc-plays")
    check("the phone shows it", there("Low Orbit")); check("the phone itself is quiet", not session()["playing"])
    tap("Next song"); check("next works on the PC", until(lambda: "Low Orbit" not in pc_now() and "Playing" in pc_now(), 8), pc_now()); time.sleep(1.5); shot("pc-next")
    page("Sound"); time.sleep(1); shot("pc-sound")
    now = pc_now(); time.sleep(3)
    open_from("Setup", "Hand-off"); time.sleep(4); s = session(); shot("handed-to-phone")
    check("the song goes on here", s["playing"] and s["at"] > 2500 and s["what"].split(",")[0] in now, f"PC: {now}, phone: {s['what']} at {s['at']} ms")
    check("and stops on the PC", until(lambda: "Playing" not in pc_now(), 6), pc_now())
    time.sleep(3); open_from("Setup", "Hand-off"); time.sleep(4); shot("handed-to-pc")
    check("and back again", until(lambda: "Playing" in pc_now(), 8) and not session()["playing"], pc_now())
    page("Folders"); tap("Slow Sunday", part=True); time.sleep(2); tap("Salt Flats", part=True, hold=True); time.sleep(1); shot("pc-song-menu")
    tap("Play on this phone"); time.sleep(4); s = session(); shot("pc-song-on-phone")
    check("a song of the PC plays on the phone", s["playing"] and "Salt Flats" in s["what"], f"{s['what']} at {s['at']} ms")
    media("pause", 1)
    # The PC is switched off while the phone controls it, and comes back later.
    page("Song"); tap("Where it plays: This phone"); time.sleep(1); tap(name, need=False) or tap(name.split(".")[0], part=True); sh("input keyevent BACK"); time.sleep(1)
    subprocess.run(["pkill", "-f", "try/headless"]); time.sleep(6); shot("pc-gone"); print("the PC is gone:", words())
    open_from("Setup", "Linked PC"); check("the phone says that the PC is gone", until(lambda: not find("Linked over Wi-Fi", part=True), 20), words()); shot("pc-gone-link")
    env = dict(os.environ, XDG_CONFIG_HOME=os.path.abspath("conf"), XDG_RUNTIME_DIR=os.path.abspath("run"))
    subprocess.Popen(["try/headless", os.path.abspath("music")], env=env, stdout=open("pc.log", "a"), stderr=subprocess.STDOUT, start_new_session=True)
    check("the link comes back with the PC", until(lambda: find("Linked over Wi-Fi", part=True), 60), words()); shot("pc-back")
    sh(f"am force-stop {PKG}"); time.sleep(1); launch(); open_from("Setup", "Linked PC")
    check("the link is still there after a restart", until(lambda: find("Linked over Wi-Fi", part=True), 30), words()); shot("linked-again")
    print("--- what the PC said"); print(pc_says()[-2500:])


@part
def online():
    """YouTube, podcasts and lyrics. What a service answers to a data centre is not in our hands, so the pictures count."""
    # From a data centre YouTube only hands out what everybody knows; for the rest it asks whether we are a robot.
    open_from("Setup", "YouTube"); typing("rick astley never gonna give you up", "Search YouTube", enter=True); time.sleep(6); shot("youtube")
    hits = [n for n in nodes() if re.search(r", (\d+:)?\d+:\d\d$", n["text"])]
    if check("YouTube finds something", bool(hits), words()):
        x, y = middle(hits[0]); sh(f"input tap {x} {y}"); s = until(lambda: (lambda v: v["playing"] and v["at"] > 1500 and v)(session()), 20)
        shot("youtube-plays"); check("a video plays", bool(s), f"{session()['what']} {words()}"); media("pause", 1)
        save = [n for n in nodes() if n["content-desc"].startswith("Save ")]
        if check("a video can be saved", bool(save), words()):
            x, y = middle(save[0]); sh(f"input tap {x} {y}")
            got = until(lambda: sh("ls /sdcard/Music/tntron 2>/dev/null").strip(), 40); time.sleep(2); shot("youtube-saved")
            size = sh("ls -l /sdcard/Music/tntron 2>/dev/null").strip().replace("\n", " ")
            check("the saved song is on the phone", bool(got), size); print("saved:", size)
    open_from("Setup", "Podcasts"); typing("history", "Name of a show, or its feed address", enter=True); time.sleep(5); shot("podcasts")
    shows = rows_below("Found")
    if check("podcasts are found", bool(shows), words()):
        press(shows[0]); until(lambda: rows_below("Follow"), 20); time.sleep(1); shot("podcast"); episodes = rows_below("Follow")
        if check("a show has episodes", bool(episodes), words()):
            press(episodes[0]); s = until(lambda: (lambda v: v["playing"] and v["at"] > 1500 and v)(session()), 40)
            shot("podcast-plays"); check("an episode plays", bool(s), f"{session()['what']} {words()}"); media("pause", 1)
            tap("Follow"); time.sleep(1); sh("input keyevent BACK"); time.sleep(1.5); swipe_up(); swipe_up(); shot("podcasts-mine")
            check("the show is one of mine now", scroll_to("Your shows"), words())
    page("Folders"); tap("Slow Sunday", part=True); time.sleep(1); tap("Never Gonna Give You Up", part=True); page("Song"); tap("Lyrics"); time.sleep(8); shot("lyrics-online")
    print("lyrics:", words())
    page("Song"); open_from("Setup", "Lyrics"); tap("German"); time.sleep(1); page("Song"); time.sleep(8); shot("lyrics-german"); print("translated:", words())


@part
def stream():
    """The screen as a live stream to a server on this computer."""
    got = "got.flv"
    server = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-listen", "1", "-timeout", "90", "-i", "rtmp://0.0.0.0:1935/live/test", "-t", "10", "-c", "copy", got])
    media("play", 1)
    open_from("Setup", "Stream"); tap("Own server"); time.sleep(0.5)
    typing("rtmp://10.0.2.2:1935/live", "rtmp://server/live", enter=True); typing("test", "Key, if it needs one", enter=True); shot("stream-page")
    swipe_down(); tap("Go live"); time.sleep(2); shot("stream-asks")
    if tap("A single app", part=True, need=False) or tap("Share one app", part=True, need=False):
        time.sleep(1); tap("Entire screen", part=True, need=False) or tap("Share entire screen", part=True, need=False); time.sleep(1); shot("stream-entire-screen")
    for word in ("Share screen", "Start now", "Start", "Next", "Share"):
        if tap(word, need=False):
            break
    time.sleep(6); shot("stream-live"); print("stream:", words())
    try:
        server.wait(40)
    except subprocess.TimeoutExpired:
        server.kill()
    probe = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "stream=codec_name,width,height,nb_read_packets,sample_rate", "-count_packets", "-of", "csv=p=0", got], capture_output=True).stdout.decode().replace("\n", " ")
    check("the server got picture and sound", "h264" in probe and "aac" in probe, probe)
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", "6", "-i", got, "-frames:v", "1", f"{OUT}/99-stream-picture.jpg"])
    level = subprocess.run(["ffmpeg", "-i", got, "-af", "volumedetect", "-vn", "-f", "null", "-"], capture_output=True).stderr.decode()
    print("stream sound:", " ".join(re.findall(r"(?:mean|max)_volume: \S+ dB", level)))
    front(); page("Setup"); open_from("Setup", "Stream"); swipe_down(); tap("Stop the stream", need=False) or tap("Stop", need=False)


for p in PARTS:
    try:
        parts[p]()
    except Exception:
        check(f"the part '{p}' runs to its end", False); traceback.print_exc(file=sys.stdout); shot("broke-off")
        front()

keep = log()
# Only what tntron does counts; the system's own programs may have their troubles.
crash = [l for l in keep if "AndroidRuntime" in l and PKG in l or "ANR in " + PKG in l or "Fatal signal" in l and "tntron" in l]
check("no crash in the log", not crash, " ".join(crash)[:600])
print("--- log"); print("\n".join(l[:400] for l in keep[-140:]))
print(f"--- {len(bad)} wrong: " + "; ".join(bad) if bad else "--- all right")
