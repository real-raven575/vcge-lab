# Where Helper Launcher comes from

This file records how Helper Launcher was made, so anyone can check that we built it ourselves.
Every claim here can be checked in this repository's git history, which dates each change.

| Part | Source | Licence |
|---|---|---|
| All app and home-screen code (`core/`, `app/`) | Written for Helper Launcher by Team vCGE (Claude) for raven575, first commit 2026-12-11 | Ours (repository licence) |
| App list, launching, App info | Public Android SDK APIs (`LauncherApps`, `PackageManager`, standard app categories) | Android SDK terms |
| Fonts, in-app icons | Android system fonts and Unicode emoji only | Part of the phone |
| App icon (`res/drawable/ic_launcher_*.xml`) | Placeholder drawn by us (house with four tiles); Team Creative will replace it | Ours |

No third-party libraries. It uses no code from any other launcher app. The look is our own (Herd colours, big
tiles, clock and greeting), not a copy of another launcher's design.
