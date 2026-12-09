#!/usr/bin/env python3
"""Every-2-weeks check of Helper Board's outside pieces (raven575 12-09, Herd rule HQ-0475).

Looks up the newest version of each pinned piece and any known security notes, and prints a Markdown report.
It never changes a pin: every update stays a yes/no (or "postpone 2 weeks") for raven575.
Network only, standard library only. GITHUB_TOKEN (optional) raises GitHub's rate limit.
"""
import hashlib, json, os, re, sys, urllib.parse, urllib.request, xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WF = os.path.join(ROOT, "..", ".github", "workflows", "helper-board.yml")

def get(url, data=None, headers=None):
    h = {"User-Agent": "helper-board-outside-check"}
    h.update(headers or {})
    # The token only ever goes to GitHub's own API host (exact host match, not a substring).
    if urllib.parse.urlsplit(url).hostname == "api.github.com" and os.environ.get("GITHUB_TOKEN"):
        h["Authorization"] = "Bearer " + os.environ["GITHUB_TOKEN"]
    req = urllib.request.Request(url, data=data, headers=h)
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()

def stable(v):
    return re.fullmatch(r"\d+(\.\d+)*", v) is not None

def newest(versions):
    vs = [v for v in versions if stable(v)]
    return max(vs, key=lambda v: [int(x) for x in v.split(".")]) if vs else "?"

def maven(base, group, artifact):
    xml = get(f"{base}/{group.replace('.', '/')}/{artifact}/maven-metadata.xml")
    return newest([v.text for v in ET.fromstring(xml).iter("version")])

def osv(ecosystem, name, version):
    body = json.dumps({"package": {"name": name, "ecosystem": ecosystem}, "version": version}).encode()
    vulns = json.loads(get("https://api.osv.dev/v1/query", body, {"Content-Type": "application/json"})).get("vulns", [])
    return [v.get("id") for v in vulns]

def sha_of_url(url):
    return hashlib.sha256(get(url)).hexdigest()

def pinned():
    wf = open(WF).read()
    app = open(os.path.join(ROOT, "app", "build.gradle.kts")).read()
    root = app + open(os.path.join(ROOT, "core", "build.gradle.kts")).read()
    find = lambda pat, text: (re.search(pat, text) or [None, "?"])[1]
    return {
        "whisper.cpp": find(r"whisper\.cpp/archive/refs/tags/v(\d+(?:\.\d+)*)", wf),
        "whisper-model-sha": find(r"([0-9a-f]{64})\s+app/src/main/assets/whisper", wf),
        "yamnet-sha": find(r"([0-9a-f]{64})\s+app/src/main/assets/yamnet", wf),
        "tflite": find(r"tensorflow-lite:([\d.]+)", app),
        "agp": find(r'com\.android\.application"\)\s*version\s*"([\d.]+)"', root),
        "kotlin": find(r'kotlin\("(?:jvm|android)"\)\s*version\s*"([\d.]+)"', root),
        "wordfreq": "3.1.1",  # word lists made once from wordfreq 3.1.1 (assets/WORDS-NOTICE.txt)
    }

def main():
    p = pinned()
    rows = []
    def row(name, have, latest, notes=""):
        mark = "❔" if str(latest).startswith("?") else "✅" if have == latest else "🆕"
        rows.append((mark, name, have, latest, notes + (" (couldn't look it up this time)" if mark == "❔" else "")))
    def notes(ecosystem, name, version):
        try:
            ids = osv(ecosystem, name, version)
            return "security notes: " + (", ".join(ids) if ids else "none listed")
        except Exception as e:
            return f"security notes: ? ({type(e).__name__})"
    def safe(fn, *a):
        try: return fn(*a)
        except Exception as e: return f"? ({type(e).__name__})"

    gh = safe(lambda: json.loads(get("https://api.github.com/repos/ggml-org/whisper.cpp/releases/latest"))["tag_name"].lstrip("v"))
    adv = safe(lambda: [a["ghsa_id"] + " " + a.get("severity", "") for a in json.loads(get("https://api.github.com/repos/ggml-org/whisper.cpp/security-advisories?state=published"))])
    row("🎙 whisper.cpp (Whisper engine)", p["whisper.cpp"], gh, "security notes: " + (", ".join(adv) if isinstance(adv, list) and adv else "none listed" if isinstance(adv, list) else adv))

    def hf_sha():
        tree = json.loads(get("https://huggingface.co/api/models/ggerganov/whisper.cpp/tree/main"))
        f = next(t for t in tree if t.get("path") == "ggml-base.en-q5_1.bin")
        return (f.get("lfs") or {}).get("oid", "?")
    m = safe(hf_sha)
    rows.append(("✅" if m == p["whisper-model-sha"] else "⚠️", "🧠 Whisper base.en model file", p["whisper-model-sha"][:12], str(m)[:12],
                 "same file" if m == p["whisper-model-sha"] else "the file online changed: the build will fail its fingerprint check until we look"))
    y = safe(sha_of_url, "https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/1/yamnet.tflite")
    rows.append(("✅" if y == p["yamnet-sha"] else "⚠️", "😂 YAMNet laughter model", p["yamnet-sha"][:12], str(y)[:12],
                 "same file" if y == p["yamnet-sha"] else "the file online changed"))

    t = safe(maven, "https://repo1.maven.org/maven2", "org.tensorflow", "tensorflow-lite")
    row("🧮 TensorFlow Lite", p["tflite"], t, notes("Maven", "org.tensorflow:tensorflow-lite", p["tflite"]))
    a = safe(maven, "https://dl.google.com/dl/android/maven2", "com.android.tools.build", "gradle")
    row("🏗 Android build plugin", p["agp"], a)
    k = safe(maven, "https://repo1.maven.org/maven2", "org.jetbrains.kotlin", "kotlin-stdlib")
    row("🔤 Kotlin", p["kotlin"], k, notes("Maven", "org.jetbrains.kotlin:kotlin-stdlib", p["kotlin"]))
    w = safe(lambda: json.loads(get("https://pypi.org/pypi/wordfreq/json"))["info"]["version"])
    row("📖 wordfreq word lists", p["wordfreq"], w, "lists were made once; a new version only matters if we remake them")

    new = sum(1 for r in rows if r[0] != "✅")
    print(f"## Helper Board outside pieces: {new} of {len(rows)} need a look\n")
    print("| | Piece | We use | Newest | Notes |\n|---|---|---|---|---|")
    for r in rows: print("| " + " | ".join(str(x) for x in r) + " |")
    print("\nNothing was changed. ❔ = the lookup failed, try again. For each 🆕 or ⚠️ line, raven575 picks: **Update now** or **Postpone 2 weeks**.")
    with open(os.environ.get("GITHUB_OUTPUT", os.devnull), "a") as o: o.write(f"needs_look={new}\n")

if __name__ == "__main__":
    sys.exit(main())
