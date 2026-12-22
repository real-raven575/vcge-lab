# 🏠 Helper Launcher (prototype)

*One easy home screen that every Herd helper app plugs into. Never goes online.*

An Android home-screen app from the Herd of Helpers, owned by Team vCGE. This folder holds the **prototype**
(plan step 2, plus project tree phase 1): real enough to install and use as your home screen, not yet the store app.
Plan: <https://claude.ai/artifact/HkJenbn5ZN5s77dY5YGbDq> · Project tree: <https://claude.ai/artifact/Na2D2ZXZpoFJGDJQXdrLTe>

## What works in this prototype

| Area | Status |
|---|---|
| 👋 First run: choose **Easy** (a few big buttons) or **Full** (all your apps, your way) | ✅ |
| 🟢 Easy: "What do you want on your home screen?" with up to 8 big buttons (Phone, Messages, People, Email, Calendar, Camera, Photos, Maps, Music, Web, Alarm, Phone settings), live preview, uses the apps already on the phone | ✅ |
| 🔷 Full: pinned apps grid (3 to 6 across), hold an app to move it, remove it or see App info | ✅ |
| ▦ All apps: A to Z with letter headings, forgiving search (ignores case and accents; the first letters of each word are enough) | ✅ |
| 🕐 Big clock, greeting and date at the top | ✅ |
| 🔒 Settings locked until you press and hold the lock (0.25 s, gold ring fills, same as Helper Board's dial; hold again to lock); locks again when you leave; touch or mouse note at the top | ✅ |
| 🔍 **What this app can see**: every permission in plain words, a ✅ No internet badge, and a button to the phone's own switches (project tree step 1.1) | ✅ |
| ↩️ **Recent changes** with one-tap **Undo** for style, apps across, Easy buttons and home-screen apps; the log only grows, an undo is a new line (step 1.2) | ✅ |
| 📋 **Tester log**: a short diary of what the launcher did plus crashes and freezes, kept on the phone; Settings > Tester log > Save log file / Share log (never locked); no typed text, contacts or app list (raven575 12-15) | ✅ |
| 📲 **Which app each button opens**: first tap of an Easy button asks once (System default at the top, then only apps that fit the button A to Z, then All apps… at the bottom); change any time in Settings > Which app each button opens, undo-able (raven575 12-16) | ✅ |
| 🔌 **Connect a computer**: Settings > Connect a computer (locked) walks a helper through Developer options and debugging (Wi-Fi pairing code on Android 11+, USB cable below), says plainly what a connected computer can do, and how to turn it all off; the app only opens Android's own screens (raven575 12-22) | ✅ |
| 🎨 **Button pictures**: Team Creative's drawn icons on the Easy buttons in 5 sets (Crayon mix default, Crayon everyday things, Crayon keycaps, Plain, Plain colour), Settings > Button pictures with a live preview, undo-able; app icon = Buddy house (12-15) | ✅ |
| 🚪 **Go back to my old home screen**: a button and plain steps in Settings that never lock (step 1.3) | ✅ |
| 🚫 No internet permission and no "see all apps" permission (CI fails the build if either appears) | ✅ |
| 📞 Helper Phone, 🪪 Scan a card, ⌨️ Helper Board link, widgets, folders, gestures, Herd art icon | ⏭ later steps |

## Try it on an Android phone (Android 8 or newer)

1. Open the latest **Helper Launcher** run under the repository's **Actions** tab and download
   `helper-launcher-proto-N` (a zip holding the `.apk`).
2. Open the `.apk` on the phone and allow installing from this source when asked.
3. Press **Home**. Android asks which home app to use: pick **Helper Launcher**. (Or open it and tap
   **Choose my home app**.)
4. To go back to your old home screen: **Settings › Apps › Default apps › Home app**.

## Folders

- `core/`: the home rules in plain Kotlin (search, pinned layout, Easy choices, settings lock, permission lines, change log), with tests that run anywhere.
- `app/`: the Android home screen. No third-party libraries; it lists apps through Android's own launcher service.
- `ci/emulator-smoke.sh`: the emulator walk-through CI runs on every change.

Run the rules tests: `cd helper-launcher && gradle :core:test`
