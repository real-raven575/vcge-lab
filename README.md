# vCGE Lab

The test lab for **vCGE** (vCard Generator Engine), the app that turns a photo of a business card into a phone
contact, entirely on the device. *Scan a card once. Keep the person for good.*

Created by raven575 and the Herd of Helpers: Team vCGE (Claude) and Gemini.

The lab is a small web server on a machine you control. Every build of the app is published there, one folder per
commit, and a few tools sit beside the builds to test them:

| Tool | Folder | What it does |
|---|---|---|
| 🦉 The Reading Room (OCR bench) | `bench/` | Runs one build's own edge finder, OCR reader and field mapper over a library of card photos in your browser, lets you correct the result, and scores it. |
| 🦝 Wipe Trials | `wipe-trials/` | A step-by-step manual test guide (first trial: cross-browser wipe) that files a Markdown report on the lab. |
| 🐘 Versions page | `versions-page/` | The lab's front page: every published build, newest first, with UTC and local times and a version number. |
| ✍️ The Scriptorium (handwriting bench) | `bench/` (`handwriting.html`) | Reads a set of handwritten samples with one build's own reader and scores characters and words. |
| 📬 The Card Inbox | `card-inbox/` | Drop a zip, photos or a short clip of one card; every bench runs on every angle and each angle is scored. |
| 🦎 The Paint Shop (logo bench) | `logo-bench/` | Finds the likely logo on each card photo, lets you confirm or correct it, and redraws it as a small flat SVG. |
| 📚 The Card Shelf | `card-shelf/` | One shared store of bench photos (Holding, Active, Archive) that every bench reads from. |
| 🧪 The Test Bench | `testbench/` | Every open test in one list, one bench per team (vCGE, Auto-Fixer): hands-on steps with Pass/Fail/Skip, notes and pictures saved on the lab, and the real CI results. |
| 📬 The Desk | `flight-deck/www/desk/` | raven575's Rules, Welcome and Copy-paste Inbox, read from one private Google Sheet after you sign in. |
| ✈ Flight Deck | `flight-deck/` | A front page above the lab when one server holds several teams: one tile per team, each team in its own folder, address and port block. |
| 🏠 Helper Launcher (prototype) | `helper-launcher/` | An offline Android home screen with an Easy mode of a few big buttons and a Full mode with every app; the base Herd helper apps will plug into. |

Two more benches run on the lab, 🐈 the Darkroom (edge bench) and 🎪 the Funhouse (tricky-photo maker); their source
stays with Iris (Camera) for now and comes to this repository later.

## Status (November 2026)

- The app it tests, vCGE, is in **public beta at 0.8.1** ([live page](https://real-raven575.github.io/vCGE-Master/)) and goes to Google Play next at $0.99, starting with a closed test. The lab follows the app's `main` builds.
- Working now: the Reading Room with a field-by-field Scoreboard (accuracy round 1), the Scriptorium, the Card Inbox, the Card Shelf, Wipe Trials, the Paint Shop and the Flight Deck with a page per Herd team.
- Still to come: the Darkroom and the Funhouse move into this repository from Iris's bench.

The lab never becomes part of the app. Nothing here is built into vCGE, and the app's own rules (no internet,
nothing stored) are not loosened to make testing easier.

## Two editions

- **`main`** is the personalized edition: Glyph the owl hosts the Reading Room, Ghost the raccoon hosts Wipe Trials,
  Cornerstone the elephant keeps the versions page (The Elephant's Memory) and a control tower runs the Flight Deck.
- **`plain`** has every feature of `main`, with the characters, themed wording and accent styling taken out: plain
  text and a basic light/dark theme.

Every update lands on both branches, unless it only changes branding or personality.

## Rules the lab keeps

- **Offline.** The pages load only files from the lab itself. No CDN, no web fonts, no analytics, no update checks.
  The OCR runs in your browser with the build's own bundled engine.
- **No tracking, no ads.** Nothing reports usage anywhere. There are no ad networks, banners, pop-ups or tracking scripts, now or later.
- **Calm.** Motion is soft, stops under "reduce motion", and nothing flashes or plays sound.
- **Local services only.** The two small file services (Python standard library, no packages) listen on 127.0.0.1
  and are reached through the web server. They log counts and file names, never what a card says.

## How the lab is laid out

The tools only assume this layout under one folder, `LAB_ROOT` (default `/srv/vcge-lab`):

```
LAB_ROOT/
  www/                      served by Caddy as the lab site
    index.html              the versions page (versions-page/vcge-lab-index.py writes it)
    v/<commit>/             one published build: the app's built files plus version.json and build.log
    latest -> v/<commit>    the newest build
    b/<branch> -> ../v/<commit>
    bench/                  the OCR bench (bench/vcge-lab-bench-install.sh)
    testing/                Wipe Trials (wipe-trials/, built installer)
  bin/                      the lab's scripts and services
  repo/                     a git checkout of the app (for version numbers and the bench's source copies)
  milestones.txt            optional, see versions-page/
```

`version.json` holds `{"short": "<commit>", "subject": "<commit message>", "date": "<ISO date>", "tests": "passed|FAILED"}`.
Whatever builds and publishes the app (a git hook, a timer, CI) only has to write that folder and the `latest`
link. That builder is specific to each lab and is not in this repository.

With a Flight Deck in front, the whole tree above is served under `/vcge/` and the old top-level addresses redirect
there (see `flight-deck/`).

## Setting it up

1. Put a web server in front of `LAB_ROOT/www`. The installers expect [Caddy](https://caddyserver.com/) and add
   their routes to its Caddyfile (they back it up first and put it back if `caddy validate` fails).
2. Create the lab user (default `vcge`) that owns `LAB_ROOT/www` and runs the services.
3. Copy `lab.conf.example` to `lab.conf` and change what differs on your machine. `lab.conf` stays out of git.
4. Install the tools you want; each folder's README has the details:
   ```
   sudo bash bench/vcge-lab-bench-install.sh
   sudo bash bench/vcge-lab-bench-publish-src.sh
   python3 wipe-trials/make-installer.py && sudo bash wipe-trials/vcge-lab-testing-install.sh
   ```
   Every installer is safe to run again, prints `OK` lines, and prints how to undo it.

Keep the lab on your own network or behind a private VPN. It has no login.

## How the bench loads a vCGE build

The bench does not copy or re-implement the app. For the build you pick, it imports that build's own modules by URL
from `v/<commit>/src/...` (the camera's `cardFinder.js` and `perspective.js`, the OCR's `ocrWorker.js` with the
bundled Tesseract.js, and the field mapper's `formMapper.js`). Vite bundles most modules into `assets/`, so
`bench/vcge-lab-bench-publish-src.sh` copies each commit's `src/` from the lab's git checkout into `v/<commit>/`
beside the bundle, every 5 minutes. A build without its source shows "source not published yet" in the bench.

The only vCGE-specific part of the bench is `loadModules` and `runSample` in `bench/www/bench.js`. The file
service, the page and the scoring are generic, so the lab can be reused for other projects.

## Credits

Created by **raven575** and the **Herd of Helpers**: **Team vCGE (Claude)** and **Gemini**. The crew who keep the lab lights on:

| | Call sign | Post |
|---|---|---|
| 🐘 | Cornerstone | PM. Holds the formation and guards the rules. |
| 🐢 | Shutout | Shell. Nothing gets out without saying so. |
| 🦝 | Ghost | Vault. Host of Wipe Trials; leaves no trace, on purpose. |
| 🐈 | Iris | Camera. Finds the card's edges before you do. |
| 🦉 | Glyph | OCR. Night shift in the Reading Room; can tell an I from an l (usually). |
| 🐙 | Pidge | Field mapping. Eight arms, every line in the right pigeonhole. |
| 🦎 | Flipside | 3D Card. Changes colour to match your logo. |
| 🦓 | Checkers | QR. Black and white and read all over. |
| 🦅 | Airlock | Export. The one way out, and only when you press the button. |

**Made with AI.** Most of the code and text here was written by AI models (Claude by Anthropic, and Gemini by Google)
working for raven575, who reviews and approves every change. Test it before you rely on it.

Herd of Helpers is raven575's small app studio: vCGE comes first (Google Play, $0.99), then Auto-Fixer. Contact: admin@herdofhelpers.com.

## Feedback

Found a bug or have an idea? [Open an issue on GitHub](https://github.com/real-raven575/vcge-lab/issues/new/choose).
Please never attach a real business card photo or anyone's real contact details: describe the problem or use made-up data.

## Licence

MIT, see [LICENSE](LICENSE). Keep the credit "raven575 and Team vCGE" with any copy. © 2026 raven575, Herd of Helpers (Claude) & Gemini.
