# 🏠 Helper Launcher (prototype)

*One easy home screen that every Herd helper app plugs into. Never goes online.*

An Android home-screen app from the Herd of Helpers, owned by Team vCGE. This folder holds the **prototype**
(plan step 2): real enough to install and use as your home screen, not yet the store app.
Plan: <https://claude.ai/artifact/HkJenbn5ZN5s77dY5YGbDq>

## What works in this prototype

| Area | Status |
|---|---|
| 👋 First run: choose **Easy** (a few big buttons) or **Full** (all your apps, your way) | ✅ |
| 🟢 Easy: "What do you want on your home screen?" with up to 8 big buttons (Phone, Messages, People, Email, Calendar, Camera, Photos, Maps, Music, Web, Alarm, Phone settings), live preview, uses the apps already on the phone | ✅ |
| 🔷 Full: pinned apps grid (3 to 6 across), hold an app to move it, remove it or see App info | ✅ |
| ▦ All apps: A to Z with letter headings, forgiving search (ignores case and accents; the first letters of each word are enough) | ✅ |
| 🕐 Big clock, greeting and date at the top | ✅ |
| 🔒 Settings locked until you hold the lock 2 seconds; locks again after a minute idle or when you leave; touch or mouse note at the top | ✅ |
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

- `core/`: the home rules in plain Kotlin (search, pinned layout, Easy choices, settings lock), with tests that run anywhere.
- `app/`: the Android home screen. No third-party libraries; it lists apps through Android's own launcher service.
- `ci/emulator-smoke.sh`: the emulator walk-through CI runs on every change.

Run the rules tests: `cd helper-launcher && gradle :core:test`
