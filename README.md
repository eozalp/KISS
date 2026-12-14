# KISS Extended

**A fast, keyboard-first Android command center — built on top of [KISS Launcher](https://github.com/Neamar/KISS).**

KISS Extended preserves everything that makes KISS Launcher legendary (instant startup, minimal footprint, zero clutter, single search bar) while unlocking deep access to your Android device through one consistent, thumb-friendly **`.` (dot-command)** syntax, a **Proactive Context Bar**, and the auto-discovered **Action Garden**.

> **Install side-by-side:** KISS Extended uses its own package ID (`fr.neamar.kiss.extended`), so you can test and run it alongside official KISS Launcher without overwriting anything.

---

## Highlights

### 1. Proactive Context Bar (Zero-Tap Home Intelligence)
A quiet, auto-hiding pill above your favorites bar surfaces *only* when something live and actionable happens:
- **Auto-extracted 2FA / OTP codes** from incoming notifications (English & Turkish) → **1-tap Copy**
- **Imminent calendar events** (starting in < 20 min) → **1-tap Open**
- **Active playing media** → **1-tap Pause**
- **Freshly downloaded files & screenshots** (< 3 min) → **1-tap Open**
- **Clipboard URLs** → **1-tap Open link**
- **Learned `A → B` chain predictions** → **1-tap next action**

### 2. Consistent Main-Layer `.` Command Syntax (Zero `?123` Taps)
Designed specifically for one-thumb mobile typing—every trigger lives on the main QWERTY layer:

| Command | What It Does |
| :--- | :--- |
| **`.`** | Smart predictive command list (ranked by live context & your learned `A → B` chains) |
| **`.. <query>`** | **Search Everything** — apps, contacts, shortcuts, settings, files, notifications & calendar at once |
| **`.h`** / `.help` | **Interactive Help** — tap any example row to try it live |
| **`.f`** / `.file` | **Local Files** — 20 recent files, order-independent multi-word search (`.f pdf 2026`), folder browsing (`.f Downloads/`), and dot-chained filters (`.f.t` today, `.f.w` week, `.f.l` large, `.f.i` images, `.f.d` docs) |
| **`.n`** / `.notif` | **Active Notifications** — search, open, copy text/OTPs, or dismiss without pulling down the shade |
| **`.c`** / `.cal` | **Calendar Events** — upcoming 14 days, multi-word search, quick event creation, copy details / open in Maps |
| **`.v`** / `.clip` | **Clipboard Actions** — paste into search, open URL, call/SMS/email, web search, share, or clear |
| **`.m`** / `.media` | **Media Control** — now playing info, Play/Pause, Next, Previous across any active media session |
| **`.i`** / `.note` | **Plain-Text Quick Capture** — `.i buy milk` + Enter appends a timestamped bullet to `Documents/kiss-notes.md` (compatible with Obsidian, Syncthing, any text editor) |
| **`.p`** / `.pkg` | **Deep App Control** — jump straight to App Info (Force Stop / Clear Cache), Notification settings, Store page, copy package name, or Uninstall |

Press **Enter** on any command to execute the top result immediately without moving your thumb off the keyboard. Full command guide: [docs/COMMANDS.md](docs/COMMANDS.md).

### 3. Action Garden (Auto-Discovered Device Nerves)
Open **Settings → Action Garden** to explore a full-screen, searchable, jargon-free catalog automatically discovered from your installed apps and Android system:
- **System Nerves:** Flashlight (`.torch`), Silent/Vibrate/Normal ringer, Lock screen, Screenshot, Notification shade, Quick Settings, Android 10+ Floating Quick Panels (Internet/Wi-Fi, Volume, NFC), Quick Camera/Video, Alarms, and Deep Settings screens.
- **App Deep Shortcuts:** Automatically discovers internal shortcuts inside every installed app (e.g., *Keep: New list*, *Chrome: New incognito tab*, *WhatsApp direct chats*, *Camera modes*) so any deep action can become a 2-letter `.word` command.
- **Smart Macros:** Multi-step 1-tap workflows (*Save clipboard to notes*, *Clean desk*, *Focus mode*, *Night / Bedtime*).
- **Send to App, Text Tools, & In-App Search:** Auto-discovers compatible apps on your device with real app icons, smart trigger suggestions, and 1-tap *"Try it now"*.

### 4. Fixed Widgets & Material 3 Expressive Settings
- **Widget Engine Fixes:** Smooth 1-finger vertical scrolling (while letting internal scrollable widgets scroll first), live **Size & Position** dialog (height slider 1–12 lines, width 50%/80%/100%, Left/Center/Right alignment), and proper padding-aware `updateAppWidgetSize` so widgets never collapse when searching.
- **Material 3 Expressive Settings:** Low-glare Light & Obsidian Dark tonal palettes, surface-toned Expressive top bar, rounded preference cards, and circular tinted icon badges.

---

## Download & Install

Grab the latest APK from **[GitHub Releases](https://github.com/eozalp/KISS/releases)** (or build directly via GitHub Actions).

> **Note on sideloading:** Because KISS Extended is self-signed/community-built and requests optional launcher permissions (Notification Access, Accessibility, All Files Access), Google Play Protect or Android 13+ *"Restricted settings"* may prompt on first install. You can enable restricted settings under **Android Settings → Apps → KISS Extended → ⋮ → Allow restricted settings**.

---

## Building from Source

```bash
git clone https://github.com/eozalp/KISS.git
cd KISS
./gradlew assembleDebug testDebugUnitTest lint
```

---

## Credits & Attribution

KISS Extended is a fork of the original **[KISS Launcher](https://github.com/Neamar/KISS)** created by **[Neamar](https://github.com/Neamar)** and the [KISS contributors](https://github.com/Neamar/KISS/graphs/contributors). All core launcher foundations, fuzzy matching, icon packs, history, favorites, and upstream architecture belong to the original KISS project.

## License

Licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see [LICENSE](LICENSE) for details.
