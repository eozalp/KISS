# KISS Dot Commands (`.`) — User Guide

Access your Android device at CLI speed from KISS's single search bar—without adding tabs, drawers, or clutter.

---

## Core Syntax

Everything starts with a **dot (`.`)**—right on the main mobile keyboard layer:

| Input | What it does |
| :--- | :--- |
| **`.`** | Smart predictive command list — floats live context & your next predicted action |
| **`.. <query>`** | **Search Everything** — apps, contacts, files, notifications & calendar at once |
| **`.h`** (or `.help`) | Opens the **interactive help guide**—tap any example to try it live |
| **`.<cmd>`** | Shows the default view for that command (recent files, live notifications, upcoming events, etc.) |
| **`.<cmd> <word1> <word2>`** | Order-independent multi-word AND search strictly inside that scope |
| **`.f.`** | Dot-chained file filters (`.f.t` today, `.f.w` week, `.f.l` large, `.f.i` images, `.f.d` docs) |
| **Enter** | Executes the top result immediately—your thumb never needs to leave the keyboard |

> **Note:** Decimals like `.5 * 2` still go straight to the calculator—dot commands only trigger on `.` alone or `.` followed by a letter.

---

## Built-In Commands

### `.f` / `.file` — Local Files
- **`.f`** → Shows your 20 most recently modified files.
- **`.f invoice`** or **`.f pdf`** → Fuzzy-searches filenames, extensions, and parent folders.
- **`.f Downloads/`** → Add a `/` to browse folders directly; tap any folder to navigate inside.
- **Tap** a file to open it with its default Android app.
- **Long-press** to *Open with…*, *Share*, *Copy path*, or *Add to favorites*.
- First use prompts for **All Files Access** (toggleable in *KISS Settings → Search → Local files*).

### `.n` / `.notif` — Active Notifications
- **`.n`** → Lists all active notifications, newest first.
- **`.n otp`** or **`.n whatsapp`** → Fuzzy-searches by app, sender/title, or message text.
- **Tap** to jump straight into the notification.
- **Long-press** to *Dismiss*, *Copy text* (great for 2FA codes), or *Open app*.
- Reuses KISS's existing Notification Access permission.

### `.c` / `.cal` — Calendar Events
- **`.c`** → Shows upcoming events over the next 14 days.
- **`.c dentist`** → Fuzzy-searches titles, locations, and descriptions.
- **Quick create:** Any non-empty `.c <title>` query adds a **"+ New event: `<title>`"** row at the bottom that opens your calendar app pre-filled.
- **Long-press** to *Copy details* or *Open location in Maps*.

### `.v` / `.clip` — Clipboard Quick Actions
- **`.v`** → Inspects your current clipboard and offers smart 1-tap actions:
  - *Paste into search*, *Web search*, *Share*, *Clear clipboard*
  - Automatically adds *Open link* (URLs), *Call* / *Send SMS* (phone numbers), or *Send email* (emails).
- **`.v clear`** or **`.v share`** → Filter actions directly.

### `.m` / `.media` — Media Playback Control
- **`.m`** → Shows what's currently playing (Spotify, YouTube, Podcasts, VLC, etc.) with 1-tap rows for **Play / Pause**, **Next track**, **Previous track**, and opening the player app.
- Reuses KISS's existing Notification Access permission.

### `.i` / `.note` — Plain-Text Quick Capture
- **`.i buy milk` + Enter** → Appends a timestamped Markdown bullet to `Documents/kiss-notes.md` with zero app launch.
- **`.i`** → Lists recent notes; `.i <words>` searches existing notes (multi-word AND) while keeping `+ Save note` at the top.
- Tap copies a note; long-press shares, opens `kiss-notes.md`, or deletes.

### `.p` / `.pkg` — Deep App Control
- **`.p whatsapp`** → Fuzzy-matches app names and package IDs.
- **Tap** opens Android App Info (Force Stop / Clear Cache / Storage / Permissions).
- **Long-press** opens Notification Settings, Store page, Copies package name, or Uninstalls.

### Proactive Context Bar (Zero-Tap Home Intelligence)
- Appears quietly above the favorites bar *only* when something live is happening:
  1. **2FA / OTP codes** auto-extracted from recent notifications → 1-tap Copy
  2. **Imminent calendar events** (< 20 min) → 1-tap Open
  3. **Active media** → 1-tap Pause
  4. **Fresh files/screenshots** (< 3 min) → 1-tap Open
  5. **Clipboard URL** → 1-tap Open link
  6. **Learned `A → B` chain prediction** → 1-tap next command

### `.h` / `.help` — Interactive Help
- **`.h`** → Lists live, tappable examples for every command and your custom verbs.
- **`.h files`**, **`.h verb`**, etc. → Focused tips for a specific topic.

---

## Building Your Own Vocabulary (Custom Verbs)

KISS never hardcodes third-party apps. Instead, you can wire any **`.word`** verb to any app or URI on your phone:

1. Open **KISS Settings → Search → Custom verbs (vocabulary)** (or type `.h` and tap *Build Custom Verbs*).
2. Tap **Add custom verb**.
3. Pick a short trigger word (e.g., `map`, `note`, `tr`, `sms`).
4. Choose an **Action type**—KISS queries your phone's installed apps live so you can just tap:
   - **Share / Send text (`ACTION_SEND`)** — send text to any notes app, messenger, or tool.
   - **Process text (`ACTION_PROCESS_TEXT`)** — send text to Translate, Dictionary, etc.
   - **In-app search (`ACTION_SEARCH`)** — search directly inside apps that support it.
   - **Open URI / Deep link (`ACTION_VIEW`)** — use 1-tap presets (`geo:`, `smsto:`, `mailto:`, `tel:`, `https://`) or any custom scheme (`obsidian://new?content={q}`), with tap-to-insert placeholders:
     - `{q}` — URL-encoded full query
     - `{raw}` — raw unencoded query
     - `{1}` — first word (URL-encoded)
     - `{2}` — remaining text (URL-encoded)
5. Check the live **Handled by** badge, tap **Test with sample text**, and save!

Your custom verbs appear automatically when you type `.` or `.h`, and are backed up with KISS's standard Settings Export/Import.
