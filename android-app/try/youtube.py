#!/usr/bin/env python3
"""Asks YouTube for the sound of a few videos in every way that core/Youtube.kt knows, and says what comes back.

YouTube changes its mind about this now and then. When YouTube stops working in the app, this shows which way still does.
"""
import json
import re
import time
import urllib.error
import urllib.request

API = "https://youtubei.googleapis.com/youtubei/v1/"
KT = open("android-app/app/src/main/kotlin/com/arcioth/tntron/core/Youtube.kt").read()
APPS = [(n, a, {k: int(v) if v.isdigit() else v.strip('"') for k, v in re.findall(r'"(\w+)" to ("[^"]*"|\d+)', rest)})
        for n, a, rest in re.findall(r'App\("([A-Z_]+)", "([^"]+)",\s*((?:"\w+" to (?:"[^"]*"|\d+),?\s*)+)\)', KT)]
visitor = ""


def ask(what, app, **extra):
    name, agent, about = app
    client = {"clientName": name, "hl": "en", "gl": "US", **about}
    head = {"User-Agent": agent, "Content-Type": "application/json"}
    if visitor:
        client["visitorData"] = head["X-Goog-Visitor-Id"] = visitor
    body = json.dumps({"context": {"client": client}, **extra}).encode()
    return json.load(urllib.request.urlopen(urllib.request.Request(f"{API}{what}?prettyPrint=false", body, head), timeout=20))


def fetch(url, agent, head, want):
    """How a download goes: its answer, or the speed at which up to [want] bytes come."""
    t = time.time()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": agent, **head}), timeout=15) as r:
            n = 0
            while n < want and time.time() - t < 6 and (b := r.read(16384)):
                n += len(b)
            return f"{r.status} {n / 1024 / max(time.time() - t, .001):.0f} kB/s"
    except urllib.error.HTTPError as e:
        return str(e.code)
    except OSError as e:
        return type(e).__name__


web = ("WEB", "Mozilla/5.0 (X11; Linux x86_64)", {"clientVersion": "2.20250925.01.00"})
visitor = ask("visitor_id", web)["responseContext"]["visitorData"]
for video in ("dQw4w9WgXcQ", "BCxTQq0UiFs", "inmtIsvuLQ0", "rFZHOHl-L8A"):
    print("video", video)
    for app in APPS:
        try:
            d = ask("player", app, videoId=video, contentCheckOk=True, racyCheckOk=True)
        except urllib.error.HTTPError as e:
            print(f"  {app[0]:<11} HTTP {e.code}")
            continue
        p, s = d.get("playabilityStatus", {}), d.get("streamingData", {})
        sound = [f for f in s.get("adaptiveFormats", []) if f.get("mimeType", "").startswith("audio/") and f.get("url")]
        line = f"  {app[0]:<11} {p.get('status')} {p.get('reason', '')} sounds={len(sound)} hls={'hlsManifestUrl' in s}"
        if sound:
            f = max(sound, key=lambda f: f.get("bitrate", 0))
            u = f["url"]
            line += f" itag={f.get('itag')} whole={fetch(u, app[1], {}, 3 << 20)} open={fetch(u, app[1], {'Range': 'bytes=0-'}, 3 << 20)}"
            line += f" part={fetch(u, app[1], {'Range': 'bytes=0-3145727'}, 3 << 20)} two={fetch(u, app[1], {'Range': 'bytes=0-1'}, 2)}"
            line += f" middle={fetch(u, app[1], {'Range': 'bytes=1500000-'}, 1 << 20)}"
        if "hlsManifestUrl" in s:
            line += f" list={fetch(s['hlsManifestUrl'], app[1], {}, 1 << 20)}"
        print(line, flush=True)
