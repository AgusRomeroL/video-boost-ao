# Video Boost AO (Always-On)

[![Latest release](https://img.shields.io/github/v/release/AgusRomeroL/video-boost-ao)](https://github.com/AgusRomeroL/video-boost-ao/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/agusromero)

**Keep Video Boost always on for your Pixel Pro. No root.**

Pixel Camera deliberately turns Video Boost off every time you close the app
(Google briefly made it persistent in Feb 2025 and then reverted it). There is
no flag, intent or preference that can pin it without root, so this app
re-enables it for you, automatically, every time you open the camera in video
mode.

An `AccessibilityService` detects Pixel Camera in the foreground, opens the
**Video Settings** panel, reads the actual state of the **Video Boost** toggle
and turns it on only if it is off (it never taps blindly; if it is already on
it does nothing). Then it closes the panel to leave the viewfinder exactly as
it found it. The whole sequence takes about half a second.

**Fully open source (MIT), no ads, no analytics, no accounts.** Everything the
app does is documented below in
[Transparency](#transparency-what-it-does-and-what-it-never-does) and
[Permissions, explained](#permissions-explained), and inside the app itself
under **About, privacy & source code**, so nobody has to take anyone's word
for it.

## Install

New here, or sharing the app with someone? See the
**[visual install & setup tutorial](docs/TUTORIAL.md)**. It covers the two
normal warnings (Play Protect and "restricted setting") with screenshots, and
includes a short blurb you can forward to whoever you send the app to.

### Recommended: Obtainium (automatic updates)

1. Install [Obtainium](https://github.com/ImranR98/Obtainium/releases).
2. Add this app: **[one-tap link](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/AgusRomeroL/video-boost-ao)**
   (or in Obtainium: *Add App* → paste `https://github.com/AgusRomeroL/video-boost-ao`).
3. Obtainium installs the latest release and updates it automatically from now on.

### Manual

1. Download the APK from the [latest release](https://github.com/AgusRomeroL/video-boost-ao/releases/latest)
   and install it (allow "install unknown apps").

### "App blocked by Play Protect" when installing the APK

Google Play Protect warns about **any** sideloaded app that declares an
accessibility service (the same warning Tasker, MacroDroid, etc. get). It does
not mean the app is unsafe. To proceed:

- Tap the APK again; on the "App blocked" dialog choose **More details** →
  **Install anyway**.
- If that option isn't offered: Play Store → profile → **Play Protect** →
  settings (⚙️) → turn off **Scan apps with Play Protect**, install, then turn
  it back on.
- **Installing via Obtainium avoids most of this friction** (session-based
  install), which is why it's the recommended method above.

The warning eases over time with reputation and by being listed on trusted
sources; it can't be fully removed without Play Store distribution, which this
app avoids on purpose (see *Distribution notes*).

### Then, one-time setup (both methods)

2. Open *Video Boost AO* → the app guides you: tap **Open Accessibility
   settings** (your service entry comes up highlighted) and enable
   *Video Boost Always-On*.
3. If Android shows **"Restricted setting"** (normal for sideloaded apps on
   Android 13+): tap **Open App info** in the app → ⋮ menu (top right) →
   **"Allow restricted settings"** (confirm with fingerprint/PIN) → retry
   step 2.
4. Open Pixel Camera in video mode: within ~0.5 s Video Boost turns on by
   itself (sparkle icon at the top left of the viewfinder). The app also has a
   **Try it now** button.

The app includes a **master switch** to pause/resume the automation without
touching accessibility settings, and checks GitHub for **updates** on launch
(a card appears when a new version is available).

## Screenshots

| Guided setup | Accessibility, highlighted | Active |
|:---:|:---:|:---:|
| ![Guided setup](docs/tutorial-1-setup.png) | ![Accessibility highlighted](docs/tutorial-2-accessibility.png) | ![Active](docs/tutorial-6-active.png) |
| Before setup, the app shows **only** the guide, with nothing to get lost in. | "Open Accessibility settings" jumps straight to your entry, **highlighted**. | Status, master switch and a short settings list; everything else lives one tap deeper. |

| Activation modes | Sensitive apps | About & privacy |
|:---:|:---:|:---:|
| ![Activation modes](docs/tutorial-8-mode.png) | ![Sensitive apps](docs/tutorial-9-sensitive.png) | ![About & privacy](docs/tutorial-12-about.png) |
| Always-on or only while the Camera is open. | Auto-off around banks, reminders, full-auto. | What it does exactly, every permission explained. |

Full walkthrough (install, both Android warnings, and every screen):
**[install & setup tutorial](docs/TUTORIAL.md)**.

## Enabling the accessibility service (step by step)

Android does not let apps grant themselves this permission; you enable it once,
by hand. The app guides you the whole way:

1. In the app, open the **Setup guide** card and tap **Open Accessibility
   settings**. Android's Accessibility screen opens with **Video Boost
   Always-On highlighted** (see the middle screenshot above).
2. Tap it, turn the switch **on**, and confirm.
3. **If you see "Restricted setting"** (Android 13+ shows this for any app
   installed outside the Play Store): go back to the app, tap **Open App info**,
   then the **⋮** menu (top right) → **Allow restricted settings** → confirm
   with your fingerprint/PIN. Now repeat step 1.
   - If the **⋮** menu is missing: open the app once, swipe it away from
     Recents, then long-press its icon → **App info**; the menu appears there.
4. Back in the app, the hero turns to **"Always-on"** and the master switch is
   enabled. You're done.

You can pause the feature anytime with the **master switch** inside the app;
no need to disable accessibility.

## Features

- Re-enables Video Boost on every camera session, the thing Pixel Camera
  refuses to remember.
- **Magic Capture** (Pixel 11 Pro series): that mode has its own Video Boost
  switch, which Pixel Camera also turns off between camera sessions, so the
  app turns it on the first time you enter Magic Capture in each session.
  Under **How it turns on** you can choose Video, Magic Capture or both. That
  choice shows up once the app has seen the Magic Capture tab in Pixel Camera,
  so open the Camera once first; on phones without the mode it never appears.
- **Mode confirmation**, under **How it turns on**: the service waits until it
  has read the same camera mode three times in a row before it acts, so a
  camera that flashes video for an instant while it opens does not get Video
  Boost turned on. The slider goes from one reading (act on the first look, as
  older versions did) to five, and each extra reading costs about 150 ms.
- **Two activation modes**: always on (works on any Pixel Pro, no special
  permissions) or **only when the Camera opens**, which keeps the accessibility
  service switched off the rest of the time. See
  [Activation modes](#activation-modes).
- **Camera app selector**, for a patched Pixel Camera (a GCam mod): the service
  can work on another camera app instead of Google's. It comes with a warning
  and not a promise, plus a test that opens the chosen app and tells you
  whether it really exposes the Video Boost row. See
  [Patched camera apps](#patched-camera-apps-gcam-mods).
- **Notification controls**: a switch per notice, a silence-everything master,
  and shortcuts to the Android channel settings.
- **74 languages**: the UI labels it looks for are not guessed; they are
  extracted directly from the real Pixel Camera APK
  ([`CameraLabels.kt`](app/src/main/java/com/agustin/videoboostao/CameraLabels.kt)).
- **RTL-aware**: in Arabic/Hebrew/Farsi/Urdu the on/off segmented buttons are
  mirrored; the service picks the correct one (verified against the live UI).
- Idempotent and safe: reads the toggle state before acting; never turns
  Video Boost off; gives up quietly after a few attempts if the UI changed.
- **Grace period for sensitive apps**: after you leave your banking app it waits
  a configurable 0–10 minutes (3 by default) before turning itself back on, so
  stepping out for five seconds and going back doesn't trip the bank's
  anti-fraud check. The countdown notification lets you wait longer or turn it
  on now, and opening the Camera turns it on immediately.
- Material 3 Expressive UI (Compose) with dynamic color and a layout built for
  first-time users: the main screen shows only status, the master switch and a
  short settings list; mode, sensitive apps, notifications, wireless ADB and
  the About screen each live one tap deeper. Before setup, the app shows only
  the guided steps.
- **About, privacy & source code screen** in the app: what it does exactly,
  what it never does, every permission explained, why it isn't on the Play
  Store, and a link to this repo, readable *before* you grant anything.
- No root and no analytics. Full-auto is optional and off by default; when you
  want it, you can use either Shizuku **or** a built-in wireless-ADB mode (no
  second app). `INTERNET` permission is used for the GitHub release check and,
  if you enable it, the local ADB connection to your own device.

## Transparency: what it does, and what it never does

Granting an accessibility service is a big ask: Android's own dialog says
"full control of your device", and it should make you pause. So here is the
complete, auditable answer, which the app also shows in **About, privacy &
source code**:

**What it does, exactly.** It watches for Pixel Camera in video mode. When it
appears, it opens the Video Settings panel, reads the real state of the Video
Boost toggle, turns it on only if it is off, and closes the panel, all in
about half a second. That is all. It only reads and taps controls inside Pixel Camera;
accessibility events from other apps are used solely to notice that the Camera
left the screen or that a sensitive app opened, and are discarded on the spot
([`VideoBoostService.kt`](app/src/main/java/com/agustin/videoboostao/VideoBoostService.kt)).

**What it never does.** It never reads or stores what is on your screen, never
collects data, and has no analytics, no ads and no accounts. Nothing leaves
your phone: the only network use is checking GitHub for new versions
([`UpdateChecker.kt`](app/src/main/java/com/agustin/videoboostao/UpdateChecker.kt),
plain `HttpURLConnection`, fails silently offline) and, only if you enable it,
the wireless-ADB connection **to your own phone over localhost**.

**Don't take our word for it.** The complete source is in this repository under
the MIT license; anyone can read it, audit it, or build the APK themselves with
`./gradlew assembleRelease`.

## Permissions, explained

Everything the app declares or can be granted, and why:

| Permission | Required? | What it is for |
|---|---|---|
| **Accessibility service** | Yes | The only way to flip a switch inside another app without root. Only touches Pixel Camera; see [Transparency](#transparency-what-it-does-and-what-it-never-does). |
| **`INTERNET`** | Yes | One thing only: asking GitHub whether there is a newer release. No other traffic, ever. |
| **Notifications** (`POST_NOTIFICATIONS`) | Yes | The reminders and confirmations you control in the Notifications screen; every optional one can be switched off. |
| **Foreground service** | Yes | What Android requires while the app waits for a sensitive app to close, or for the Camera to open in on-demand mode. Its notification is system-required and can be silenced. |
| **Usage access** | Optional | Only for full-auto / on-demand mode: lets the app see which app is in the foreground, locally, so it knows when the Camera opens or a sensitive app closes. Nothing is recorded. |
| **`WRITE_SECURE_SETTINGS`** | Optional | Granted only by you, through wireless ADB or Shizuku: lets the app switch its own accessibility service on and off, the same `settings` command you would type over ADB, nothing else. |

**About the Play Store.** Play's policy forbids using accessibility to automate
another app, which is this app's whole purpose, so it is not, and will not
be, on the Play Store. That is also why **Play Protect warns** when you install
the APK: it flags every sideloaded accessibility app (Tasker and MacroDroid
users know the drill), and it does not mean something is wrong. See the
[install section](#app-blocked-by-play-protect-when-installing-the-apk) for how
to get past the warning, and *Distribution notes* below.

## Activation modes

There are two ways to run it. You pick one in **How it turns on**, on the main
screen, and you can switch back and forth at any time.

### Always on (default)

The accessibility service stays enabled and filters events in code. It works on
any Pixel Pro with no special permissions, and it is the mode everything below
about **sensitive apps** exists for: banks refuse to run while an accessibility
service is active, so the app turns itself off for them and back on afterwards.

### Only when the Camera opens (needs the ADB permissions)

The accessibility service stays **off**. A small foreground watcher notices that
Pixel Camera came to the front, switches the service on for that session, and
switches it off again when you leave. A bank never sees it running, so there is
nothing to turn off and nothing to re-enable.

It needs the two special permissions the app can already grant itself once
through wireless ADB or Shizuku (see the full-auto sections below):

- **Usage access**: to know which app is in the foreground.
- **`WRITE_SECURE_SETTINGS`**: to switch its own accessibility service on and
  off locally, with no ADB connection open at runtime.

To grant them, open **How it turns on**, pick this mode and tap **Grant the
permissions now**. If Shizuku is running, the app asks for Shizuku's permission
(no prompt if you already allowed it) and grants both through it. Otherwise it
uses wireless ADB, which has to be paired first.

If either one is missing, the app says so and keeps running in always-on mode
until you grant them; it never silently does nothing.

How it detects the camera, since that part has to be both instant and cheap: the
system's `CameraManager` availability callback fires the moment **any** app
takes a camera (no polling), and the app then confirms with usage stats that the
foreground app really is Pixel Camera. Instagram or WhatsApp opening their own
camera switches nothing on. A slow backup poll runs only while the screen is on,
in case the callback does not arrive.

**Grace period on exit** (0–60 s, 15 by default): stepping out to the gallery
and coming back does not switch the service off and on again. A sensitive app in
the foreground cuts the grace short and switches off at once.

## Patched camera apps (GCam mods)

**Camera app** in the settings list picks which camera app the service works
on. It defaults to Google's Pixel Camera
(`com.google.android.GoogleCamera`), the only app this project is tested
against: leave it alone and nothing about the app changes.

The selector exists because a patched Pixel Camera is a different package, so
the service never even looked at it. What cannot be promised is that a given
mod works: it can carry a different interface, or one no accessibility service
can read. So the screen says so, and then lets you find out:

**Test this camera app** opens the chosen app in video mode, looks for the
Video Boost row exactly the way the service does, and reports back. It never
taps the toggle. Come back to the app to read the answer, which is one of:

| Answer | What it means |
|---|---|
| Video Boost found | The service can turn it on in this app. |
| Panel opened, no Video Boost row | The app cannot be used for this: either the phone lacks the feature or this build does not expose it. |
| Panel-entry button not found | The app's interface is not the one the service knows. |
| Video mode could not be confirmed | Nothing to conclude. Open the camera in video mode and test again. |
| Ran out of time | The service never got a look at the camera. Try again. |

The test needs the accessibility service, since that is the only thing that can
read another app's screen. In on-demand mode it does not have to be on
beforehand: opening the camera is what turns it on, which is exactly what the
test does.

Two details worth knowing if you maintain a mod:

- The three `resource-id` selectors are built from the chosen package. Many mods
  are repackaged by renaming the manifest package without touching the resource
  table, so they run as `com.something.mod` while their nodes still say
  `com.google.android.GoogleCamera:id/...`. For a non-default app the service
  also matches those ids by name without the package in front, and the test
  says when it had to.
- Localized labels come from the real APK and a mod can carry different
  strings. `tools/gen-labels.ps1 -Dump <path>` merges a new dump into
  `CameraLabels.kt` instead of overwriting it, so a mod's strings can be added
  without breaking users of Google's camera. See *maintenance* below.

## Notification controls

**Notifications**, on the main screen, has a switch for every optional notice
(service turned off, sensitive app closed, Video Boost is back on) plus an
optional silent **"Video Boost activated"** confirmation, off by default, that
tells you the toggle really was flipped in the Camera.

There is also a **Silence everything** master switch, and a shortcut to each
notification channel in Android settings for sound and importance.

Notifications that belong to a running foreground service (paused for a
sensitive app, the re-enable countdown, the on-demand watcher) can be silenced
but not hidden: Android requires them while the service runs, and the app does
not pretend otherwise with a switch that would do nothing.

## Requirements

- A Pixel Pro model with Video Boost (Pixel 8 Pro and newer Pro models).
- Recent Pixel Camera (10.x line, Android 16).

### Which devices this is actually verified on

Every release is tested end to end on a **Pixel 10 Pro XL**, which is the only
device I own. The app is built to survive Pixel Camera changes (it looks for
the Video Boost control by resource id and by localized label rather than by
screen position), and there is no reason to expect it to behave differently on
a Pixel 8 Pro or 9 Pro, but I cannot claim to have watched it happen there.

**The Pixel 11 series is not verified.** It shipped in August 2026 with a newer
Pixel Camera and Video Boost up to 8K, and I have no access to one. It may work
unchanged, or a Feature Drop may have moved the control. If you have a Pixel 11
Pro, telling me either way is genuinely the most useful thing you can do for
this project: open an issue with your model, your Pixel Camera version
(*Settings, Apps, Pixel Camera*), your system language, and whether Video Boost
turned on by itself. That is what lets me fix it, and it is worth more to me
than a donation.

## Heads-up: data & storage

Video Boost processes video in the cloud through Google Photos: each boosted
video is uploaded and stored twice, using data and storage. Always-on means
more of both.

## Troubleshooting

| Symptom | Cause / Fix |
|---|---|
| **"App blocked to protect your device" (Play Protect)** | Expected for any sideloaded accessibility app; not a defect. Tap **More details → Install anyway**, or temporarily disable Play Protect scanning. Obtainium avoids most of this. See the install section. |
| **Can't enable the service ("Restricted setting")** | Normal for sideloaded apps on Android 13+. App info → ⋮ → **Allow restricted settings** → confirm, then enable it (see steps above). Installing via a session-based installer (SAI, or Obtainium) avoids this. |
| **Service enabled, but Video Boost doesn't turn on** | Make sure the camera is in **Video** mode (Video Boost only exists there) and your device actually **has** Video Boost (Pixel Pro, 8 Pro+). Confirm the sparkle icon appears top-left. Check logs: `adb logcat -s VideoBoostAO`. |
| **I use a patched Pixel Camera (GCam mod) and nothing happens** | The service only works on the camera app you picked under **Camera app**, Google's Pixel Camera by default. Pick the mod there and run **Test this camera app**: it will tell you whether that app exposes Video Boost at all. See [Patched camera apps](#patched-camera-apps-gcam-mods). |
| **My camera is set to open in photo mode, but sometimes it lands in video with Video Boost on** | Raise **Confirm the mode before acting** under **How it turns on**: the service then needs more consecutive readings of the same mode before it touches anything. Note that two buttons in the app do ask the camera for video mode, **Try it now** and **Test this camera app**, so a camera resumed from recents after either can come back in video. If it keeps happening, send `adb logcat -s VideoBoostAO`: the line *Modo al abrir la cámara* says which mode the service saw. |
| **It worked, then stopped after a Pixel Camera update** | A Feature Drop changed the UI. See *maintenance* below: re-anchor the resource-id and regenerate the localized labels. Open an issue and I'll push a fix. |
| **Nothing happens right after enabling** | Android sometimes needs a moment to bind a freshly enabled service. Close the camera fully and reopen it once. |
| **Says it's on, but nothing happens, and all your other accessibility apps died too** | Some other app on your phone is holding Android's **UI automation** (`uiautomator`, Appium, an instrumented-test runner, or a desktop tool that leaves an agent running over ADB). While that agent lives, Android switches off **every** accessibility service on the device and wipes the enabled list. The app detects this, says *Blocked by another app*, posts a notification, and turns itself back on as soon as the agent goes away. To confirm and fix it now: `adb shell "ps -A \| grep app_process"` and kill the stray process. |
| **Boots but toggle looks off in my language** | The labels cover 74 languages extracted from the camera APK. If yours regressed after an update, open an issue with your system language. |
| **Turned it off by accident** | Use the master switch in the app, or if you disabled the accessibility service, just re-enable it; your settings are kept. |
| **Battery/data concern** | Video Boost uploads every video to Google Photos and keeps two copies. Pause with the master switch when you don't need it. |

Found a bug or a language/Feature-Drop regression? Please
[open an issue](https://github.com/AgusRomeroL/video-boost-ao/issues) with
your Pixel model, Android version, Pixel Camera version, and `adb logcat -s
VideoBoostAO` output if you can.

## Sensitive apps (banking, etc.)

> This section is about **always-on** mode. In **on-demand** mode the service
> only exists while the Camera is open, so none of this machinery is needed and
> the app hides it.

Banks and other sensitive apps refuse to run when any non-allowlisted
accessibility service is **enabled** (an anti-fraud measure, since that API can
read the screen). They can't tell that this app is harmless, so they show an
"uninstall this app" block.

To avoid it, the app **turns its own accessibility service off when it detects a
sensitive app in the foreground** (`disableSelf()`), so you're never blocked.

**By default** (no extra setup) it posts a **reminder notification** the moment
the app opens: tap it (once you're done) to turn Video Boost back on in one step.

The built-in list
([`SensitiveApps.kt`](app/src/main/java/com/agustin/videoboostao/SensitiveApps.kt))
covers ~330 apps: the major banks of every country where the Pixel is officially
sold, plus global fintech, crypto wallets, authenticators, and password managers.
Every package is verified against its Google Play listing. In the app you can:

- Toggle the auto-off behavior on/off.
- **Add your own apps** ("Choose sensitive apps") if something isn't covered.
- Turn the service off on demand.
- Enable **Full-auto** or **smart reminders** (below).

### Smarter reminders and full-auto

A disabled accessibility service is blind: on its own it can't tell when you
*leave* the sensitive app. Give the app a way to watch the foreground and it gets
much nicer:

| Setup | While the app is open | When you close it |
|---|---|---|
| **Default** (nothing) | reminder fires immediately | nothing (you re-enable manually) |
| **Usage access** granted | **silent** "paused" notice | **alerting** reminder to re-enable |
| **Shizuku** (full-auto) | **silent** "paused" notice | **re-enables itself** + a "back on" notice |
| **Wireless ADB** (full-auto, no extra app) | **silent** "paused" notice | **re-enables itself** + a "back on" notice |

So the notification is only *silent* while you're actually in the bank app, and
only *alerts* you once you're out, and with full-auto you don't even have to tap.

**The grace period.** With full-auto, turning the service back on the instant you
leave is a problem of its own: step out of your bank for five seconds to check
something, come back, and the bank now sees an active accessibility service and
blocks you. So the re-enable waits: **3 minutes by default, adjustable from 0 to
10** under *Sensitive apps → Wait before turning back on*. During the wait:

- Going back into any sensitive app **cancels** it and returns to the silent
  paused state.
- Opening **Pixel Camera** re-enables **immediately**, so the delay never costs
  you Video Boost.
- The countdown notification (the one that alerts) carries **"Wait +N min"** and
  **"Turn on now"**; when it finally re-enables, that same notification becomes
  "Video Boost is back on" without making a second sound.

- **Usage access** is a standard Android permission (Settings → Special access →
  Usage access). It only lets the app see which app is in the foreground; nothing
  leaves the device.
- **Shizuku** lets the app re-enable its own accessibility service without root,
  by running the same `settings` command ADB would. Setup below.
- **Wireless ADB** does the same thing without any second app: Video Boost pairs
  with your phone's own "Wireless debugging" and runs those `settings` commands
  itself. Setup below.

### Full-auto with Shizuku (optional)

[Shizuku](https://shizuku.rikka.app/) runs a small helper with shell (ADB-level)
privileges that ordinary apps can talk to, with no root required. Video Boost uses it
only to flip its own accessibility service back on after a sensitive app closes.

1. **Install Shizuku** from the Play Store or <https://shizuku.rikka.app/>.
2. **Start Shizuku.** Open it and start the service via **wireless debugging**
   (Android 11+), a **computer with ADB**, or **root**. Follow Shizuku's built-in
   instructions. Note it must be started again after each reboot (its own docs
   cover automating this).
3. In Video Boost open **Sensitive apps → Full-auto & reminders**, turn on
   **Full-auto (Shizuku)**, and **allow** the permission Shizuku prompts for.

<p align="center"><img src="docs/shizuku-fullauto.png" width="300" alt="Full-auto & reminders section with Shizuku connected"></p>

That's it. From then on, opening a sensitive app pauses Video Boost silently and
closing it turns Video Boost back on automatically. If Shizuku ever isn't running,
the app quietly falls back to the reminder notification.

### Full-auto without Shizuku: wireless ADB (optional)

If you'd rather not install a second app, Video Boost can talk to your phone's
own **Wireless debugging** directly. It pairs once, over localhost, and from then
on it can turn its accessibility service on and re-enable it after a sensitive
app closes: the exact same `settings` commands, no root, no Shizuku.

Pairing works like Shizuku's: **you never leave the pairing screen**. Video
Boost watches for the pairing dialog over mDNS and, the moment it appears, sends
a notification with an inline reply where you type the code.

1. **Enable Wireless debugging.** Settings → System → Developer options →
   **Wireless debugging** (unlock Developer options first by tapping the build
   number 7 times).
2. **Start pairing.** In Video Boost open **"No Shizuku? Use wireless ADB"** and
   tap **Start pairing**.
3. **Open the pairing dialog.** In Wireless debugging, tap **"Pair device with a
   pairing code"**. A Video Boost notification pops up asking for the code. Type
   the 6-digit code into it **right there, without leaving the screen** (the IP
   and port are found automatically over mDNS). It pairs and turns full-auto on.
4. Use **Turn on Video Boost now** to enable the accessibility service the first
   time (skips the sideload "Restricted setting" wall).

> A manual entry (type the code, IP and port yourself) is also available under
> **"Enter the code here instead (advanced)"**, but on most phones leaving the
> pairing screen ends the session; the notification flow above avoids that.

**It only uses the connection once.** When you turn full-auto on, the app spends
that one connection granting itself two permissions: *Usage access* (so it can
see which app is in the foreground locally) and `WRITE_SECURE_SETTINGS` (so it
can re-enable its own accessibility service with a local write). Both are granted
with the same `pm`/`appops` commands you'd type over ADB. From then on a
sensitive-app session opens **no ADB connection at all**, which is also why
Android's own "Wireless debugging" notification stops reappearing every few
seconds while your bank is open.

`WRITE_SECURE_SETTINGS` is a `development`-level permission: it can't be granted
by tapping something in Settings, only by a shell (`pm grant`), and it only lets
the app write settings it was already writing over ADB. It is not revoked when
you turn full-auto off (revoking needs another ADB connection, and the permission
grants no access to your data); uninstalling the app removes it.

After a reboot you have to re-enable the "Wireless debugging" toggle once (an
Android limitation; Shizuku has the same one) and tap **Reconnect**, but only
if the local permission above isn't granted yet. Once it is, full-auto keeps
working after a reboot with wireless debugging switched off. No new pairing code
is ever needed, because the paired key is kept.

This mode is built on the open-source
[libadb-android](https://github.com/MuntashirAkon/libadb-android) (Apache-2.0),
which bundles [spake2-android](https://github.com/MuntashirAkon/spake2-java)
(**LGPL-3.0**) for the pairing handshake and BouncyCastle (MIT). Note that it is
a community library that has not been independently security-audited, and it
exercises the same shell-level privilege ADB has, so enable it only if you're
comfortable with that. Nothing leaves the device: the connection is to your own
phone over localhost.

## If it stops working (maintenance)

Pixel Camera Feature Drops can change texts, ids or view hierarchy.

- The panel-entry `resource-id` lives in
  [`Selectors.kt`](app/src/main/java/com/agustin/videoboostao/Selectors.kt);
  localized labels live in `CameraLabels.kt`. The ids there are suffixes: the
  full id is built with the camera app in use, which is Google's Pixel Camera
  unless you changed it (see
  [Patched camera apps](#patched-camera-apps-gcam-mods)). The two Compose test
  tags of the supermode switcher carry no package prefix and are literals.
- Re-anchor resource-ids with a live dump (camera in video mode, panel open):

  ```
  adb exec-out uiautomator dump /dev/tty
  ```

- Regenerate localized labels from the real camera APK with
  [`tools/gen-labels.ps1`](tools/gen-labels.ps1):

  ```
  adb shell pm path com.google.android.GoogleCamera   # locate base.apk
  adb pull <base.apk> tools/gcam-base.apk
  aapt2 dump resources tools/gcam-base.apk > tools/gcam-resources.txt
  powershell tools/gen-labels.ps1
  ```

  For another camera app, point the dump at its APK: `gen-labels.ps1` merges
  what it finds into the existing lists rather than replacing them, so adding a
  mod's strings cannot break users of Google's camera.

  Relevant resources: `string/sapphire_label` (row label), `string/mode_video`
  (mode chip), `string/sapphire_on_desc` (on-button content description),
  `string/comice` and `string/comice_name` (Magic Capture's name, a fallback
  for spotting its tab in the Photo / Video / Magic Capture switcher).
  "Sapphire" is Video Boost's internal codename and "Comice" is Magic
  Capture's.

Debug logs: `adb logcat -s VideoBoostAO`

## Build

Android SDK (platform 36) + JDK 17 (Android Studio's JBR works):

```
./gradlew assembleDebug     # debug build
./gradlew assembleRelease   # signed release (needs keystore.properties)
```

Release signing reads `keystore.properties` (repo root, gitignored) pointing
to a keystore **outside** the repo:

```properties
storeFile=PATH\\TO\\your-release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

Release builds differ from debug in two ways worth knowing:

- **They are shrunk with R8**, so `app/proguard-rules.pro` is load-bearing.
  The embedded ADB client and the Shizuku user service are reached by
  reflection, by JNI, or from another process, so a missing keep rule breaks
  full-auto at runtime instead of failing at compile time.
- **They ship arm64-v8a only**, since every Pixel with Video Boost is arm64.
  Debug builds still package all four ABIs, so the x86_64 emulator keeps
  working there.

## Distribution notes

**Not on Google Play, on purpose.** This app uses an `AccessibilityService`
for a non-accessibility purpose, automating another app's UI. Play's current
policy does not forbid that outright: it permits the API "for a wide range of
applications" and explicitly allows deterministic, rule-based automation that
follows a static, human-defined script, which is exactly what this app does.
What it does require is a permission declaration, a prominent in-app
disclosure, and giving up the `isAccessibilityTool` flag, since automation
tools do not qualify as accessibility tools. The reason to stay off Play is
therefore not the written rule but the discretionary one: this app exists to
undo a product decision in Google's own camera, and review outcomes there come
with account-level enforcement risk and no advance warning.

Distribution is via GitHub Releases (this repo), Obtainium, and
F-Droid-compatible repos that ship the developer-signed APK. The friction this
causes at install time (Play Protect, restricted settings) is covered in
[Permissions, explained](#permissions-explained) and the
[tutorial](docs/TUTORIAL.md).

Note that giving up `isAccessibilityTool` has a consequence beyond Play: on
Android 17, turning on **Advanced Protection** revokes accessibility access
from every app that does not declare that flag, and the permission cannot be
granted again by hand. That affects this app the same way it affects Tasker
and MacroDroid. Advanced Protection is opt-in, so it only applies if you turn
it on.

## Support

The app is free, open source, and has no ads or tracking, and will stay that
way. If it saves you a daily tap, you can support development (it helps keep
the app working after every Pixel Camera Feature Drop):

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/agusromero)

## Also searched as

People run into this problem long before they know an app exists for it, and
they describe it in their own words. If you got here from a search, one of
these was probably it:

*Video Boost won't stay turned on · Video Boost turns off every time I open
the camera · Video Boost keeps turning off · Video Boost automatically
disables itself · Video Boost not staying on · Video Boost resets after
closing the app · keep Video Boost enabled · always-on Video Boost ·
persistent Video Boost · Video Boost has to be turned on for every recording*

In Spanish, Google calls the feature **Video mejorado**, so: *el Video mejorado
se desactiva al salir de la cámara · hay que activar el Video mejorado cada vez
· dejar el Video mejorado siempre activado · el Video Boost se apaga solo.*

## License

[MIT](LICENSE) © 2026 Agustín Romero López
