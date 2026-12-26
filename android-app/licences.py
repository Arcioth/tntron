#!/usr/bin/env python3
"""Collects the licences of everything that is inside the APK, for the page "Licences" of the app.

Run it again when a font or a library is added:
    python3 android-app/licences.py OFL.txt APACHE.txt
with the text of the SIL Open Font License 1.1 and of the Apache License 2.0. Which libraries go into the app is said by
    android-app/gradlew -p android-app app:dependencies --configuration releaseRuntimeClasspath
"""
import glob
import json
import os
import re
import subprocess
import sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
OUT = os.path.join(ROOT, "android-app/app/src/main/assets/licences.json")

MIT = """Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE."""

NAMES = {"ofl": "SIL Open Font License 1.1", "apache": "Apache License 2.0", "mit": "MIT License"}


def unwrap(text):
    """Lines that were broken for a terminal become paragraphs, which a phone breaks itself."""
    out = []
    for block in re.split(r"\n\s*\n", text.replace("\r", "").strip()):
        lines = [re.sub(r"\s+", " ", line).strip() for line in block.splitlines() if set(line.strip()) != {"-"}]
        joined = ""
        for line in lines:
            new = not joined or re.match(r"(\(\w\)|\d+[.)]) ", line) or any(t.isupper() and len(t) < 60 for t in (line, joined.splitlines()[-1]))
            joined += ("\n" if joined and new else " " if joined else "") + line
        out.append(joined)
    return "\n\n".join(out)


def crates():
    """What the Lua engine is made of, with the copyright lines from the sources."""
    tree = subprocess.check_output(["cargo", "tree", "-p", "tntron-android", "--target", "aarch64-linux-android", "-e", "normal", "--prefix", "none",
                                    "--offline", "-f", "{p}|{l}"], cwd=ROOT, text=True)
    out = {}
    for line in sorted(set(tree.splitlines())):
        what, licence = line.replace(" (*)", "").split("|")
        name, version = what.split()[:2]
        if "(proc-macro)" in what or name.startswith("tntron"):
            continue
        assert "MIT" in licence, f"{name} is not under the MIT licence but {licence}"
        folder = glob.glob(os.path.expanduser(f"~/.cargo/registry/src/*/{name}-{version[1:]}"))[0]
        notes = []
        for f in sorted(glob.glob(folder + "/LICEN[SC]E*") + glob.glob(folder + "/COPYRIGHT*")):
            if os.path.isdir(f) or re.search("apache|unlicense|zlib|0bsd", os.path.basename(f), re.I):
                continue
            notes += [re.sub(r"\s+", " ", n).strip(" .") for n in re.findall(r"^\W*(Copyright (?:\(c\)|©|\d).*)$", open(f, errors="replace").read(), re.M | re.I)]
        out[name] = "; ".join(dict.fromkeys(notes)) or f"Copyright the {name} authors"
    return out


def main(ofl, apache):
    ofl = open(ofl).read()
    texts = {"ofl": unwrap(ofl[ofl.index("This Font Software is licensed"):]), "apache": unwrap(open(apache).read()), "mit": MIT}
    rust = crates()
    lua = rust.pop("mlua")
    rust.pop("mlua-sys", None)
    works = [
        ("Jersey 10", "ofl", "Copyright 2023 The Soft Type Project Authors", "https://github.com/scfried/soft-type-jersey"),
        ("Geist", "ofl", "Copyright 2024 The Geist Project Authors", "https://github.com/vercel/geist-font"),
        ("Google Sans Flex", "ofl", "Copyright 2015 The Google Sans Flex Authors", "https://github.com/googlefonts/googlesans-flex"),
        ("Sofia Sans Extra Condensed", "ofl", "Copyright 2019 The Sofia Sans Project Authors", "https://github.com/lettersoup/Sofia-Sans"),
        ("Archivo", "ofl", "Copyright 2020 The Archivo Project Authors", "https://github.com/Omnibus-Type/Archivo"),
        ("AndroidX, Compose and Media3", "apache", "Copyright The Android Open Source Project", "https://github.com/androidx"),
        ("Kotlin and its libraries", "apache", "Copyright JetBrains s.r.o. and Kotlin Programming Language contributors", "https://github.com/JetBrains/kotlin"),
        ("Ktor", "apache", "Copyright JetBrains s.r.o. and contributors", "https://github.com/ktorio/ktor"),
        ("Guava", "apache", "Copyright The Guava Authors", "https://github.com/google/guava"),
        ("JSpecify", "apache", "Copyright The JSpecify Authors", "https://github.com/jspecify/jspecify"),
        ("RootEncoder", "apache", "Copyright pedroSG94", "https://github.com/pedroSG94/RootEncoder"),
        ("Bouncy Castle", "mit", "Copyright (c) 2000-2023 The Legion of the Bouncy Castle Inc. (https://www.bouncycastle.org)", "https://www.bouncycastle.org"),
        ("SLF4J", "mit", "Copyright (c) 2004-2022 QOS.ch Sarl (Switzerland)", "https://www.slf4j.org"),
        ("Lua", "mit", "Copyright (C) 1994-2025 Lua.org, PUC-Rio", "https://www.lua.org"),
        ("mlua", "mit", lua, "https://github.com/mlua-rs/mlua"),
        (f"{len(rust)} Rust libraries", "mit", "\n".join(f"{n}: {c}" for n, c in rust.items()), "https://crates.io"),
    ]
    data = {"works": [{"name": n, "licence": NAMES[k], "text": k, "copyright": c, "url": u} for n, k, c, u in works], "texts": texts}
    json.dump(data, open(OUT, "w"), ensure_ascii=False, indent=1)
    print(f"{len(works)} works, {os.path.getsize(OUT) // 1024} KB")


if __name__ == "__main__":
    main(*sys.argv[1:])
