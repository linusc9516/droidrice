# DroidRice

DroidRice is a native Android live wallpaper that places a compact dashboard on the leftmost Home page: media controls, a rolling calendar agenda, and a read-only Obsidian task card. It also draws a custom background behind the other Home pages, with an optional gallery-album slideshow when nothing is playing. Two optional home-screen widgets add a mixed inbox and current weather.

Package: `local.mocha.offset`  
App label: DroidRice  
Minimum Android: 11 (API 30)  
Built for stock launchers that expose Home-page scroll offsets; tested on HyperOS 4 (Android 17) and HyperOS 3 (Android 15).

## Requirements

- Android 11 or newer with live-wallpaper support.
- A stock launcher that reports Home-page scroll offsets. Tested on a POCO X8 Pro Max (HyperOS 4 / Android 17) and a POCO F5 (HyperOS 3 / Android 15).
- No root, no launcher replacement, and no Kustom/KLWP/KWGT installation is required.
- Optional integrations: notification access for media metadata, calendar permission for Google calendars, Obsidian for opening `TODO.md`, and Spotify/Last.fm credentials for the heart actions.

## Features

- **Media card** — reads the active Android media session for Spotify, SoundCloud and Auxio. Shows artwork, title, artist, playback controls, seek bar, output label and an audio visualizer. The heart uses the Last.fm API and/or Spotify Liked Songs, depending on what is connected.
- **Calendar card** — reads Google calendars from Android's synced `CalendarContract` provider, read-only and offline. Rolling 7-day strip starting today, all-day bar, up to three timed agenda rows, overflow count, ongoing-event progress and location.
- **Focus card** — reads `TODO.md` from a user-selected Obsidian vault folder through Android's document picker, read-only. Cycles Main, Dates, Overdue and All views. Tapping the card opens `TODO.md` in Obsidian using the selected vault name.
- **Gallery slideshow** — select one device gallery album for the idle media-card slideshow. Built-in scenes remain the fallback when no album is selected.
- **App-pages wallpaper** — choose one image from the document picker for the non-widget Home pages. The Home dashboard page keeps its dark background. If no image is selected, the app uses its bundled default background or a dark fallback.
- **Inbox widget** (4×3) — five recent Gmail mails (Promotions, Social and Forums excluded) with forwarded mail tagged separately, and high-importance Outlook mail, toggled from the top-right label. Each mail shows sender, time and subject on two lines. Tapping a row opens Gmail or Outlook.
- **Weather widget** (4×1) — current conditions, today's high and low and a condition icon from Open-Meteo using the device location.
- **Settings** — open DroidRice from the app drawer. All integration setup lives in the app.

## Setup

1. Install the APK, open DroidRice from the app drawer, and use the **Get started** cards to set DroidRice as the **Home screen** live wallpaper and enable the requested access. Do not replace the lock-screen wallpaper.
2. Grant notification access to DroidRice so the media card can read the active media session. On Android 13+, if the toggle is blocked by restricted settings, allow restricted settings for DroidRice in system app settings first.
3. Grant calendar read access in DroidRice → Calendar, then tick the Google calendars to show.
4. In DroidRice → Obsidian Focus, choose the folder containing `TODO.md`. The folder name is used as the Obsidian vault name when opening the note.
5. In DroidRice → Gallery, choose a gallery album for the idle slideshow.
6. In DroidRice → Wallpaper, optionally choose an image for the app pages.
7. For the media heart, connect either:
   - **Last.fm** — enter your own Last.fm API key and shared secret in DroidRice → Last.fm.
   - **Spotify** — create a Spotify developer app that lists `http://127.0.0.1:5173/callback` as a redirect URI, then enter its client ID in DroidRice → Spotify. The app listens on `127.0.0.1` only while you log in. No client secret is used.
8. For the inbox widget, open DroidRice → Manage mail:
   - **Gmail** — enable the Gmail API in a Google Cloud project, create an OAuth client of type **Desktop app**, then enter its client ID and client secret. The OAuth consent screen must be in **Testing** with your Google account as a test user (refresh tokens expire after 7 days) or use a **Personal** mode app (single account, no expiry). Loopback redirect `http://127.0.0.1:<port>` is used, no redirect URI to register.
   - **Outlook** — create an Entra app registration, add the **Mobile and desktop applications** platform with redirect URI `http://localhost`, add delegated `Mail.Read`, then enter the application (client) ID. Only `importance eq 'high'` inbox mail is shown.
   - Optionally set the forwarded address so forwarded mail is tagged separately.
9. For the weather widget, open DroidRice → Manage weather and allow location. Background updates reuse the last location captured on that screen unless background location is also allowed.
10. Add the widgets from the launcher: long-press Home → Widgets → DroidRice.
11. Optional: grant `WRITE_SECURE_SETTINGS` over ADB if your launcher resets Home-page scrolling on reboot. DroidRice only restores the launcher's `pref_key_wallpaper_screen_scrolled_span` value after unlock:

```sh
adb shell pm grant local.mocha.offset android.permission.WRITE_SECURE_SETTINGS
```

## Build

Requirements:

- JDK 21
- Android SDK platform 37 and build-tools 37
- `jq`, `zip`, `unzip`
- An Android signing keystore

The build script uses `ANDROID_HOME` (or `ANDROID_SDK_ROOT`) and `JAVA_HOME` when set. For local development it also falls back to `private/toolchain` and `private/signing`, both ignored by Git.

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk"
export JAVA_HOME="/path/to/jdk-21"
sh automation/offset/build.sh
```

The output APK is written to `output/DroidRice-<version>.apk` (currently `0.15.9`).

### Signing

By default the script looks for `private/signing/pages.p12` and `private/signing/pass`, or you can point it at your own files:

```sh
export DROIDRICE_KEYSTORE=/path/to/keystore.p12
export DROIDRICE_KEYSTORE_PASS_FILE=/path/to/pass
```

To create a local signing key:

```sh
mkdir -p private/signing
openssl rand -hex 32 > private/signing/pass
chmod 600 private/signing/pass
keytool -genkeypair -keystore private/signing/pages.p12 -storepass:file private/signing/pass \
  -alias pages -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=DroidRice"
```

`private/` is gitignored. Never commit your keystore or pass file.

### Optional default wallpaper

If `reference/app-pages.jpg` exists locally, the build bundles it as the default app-pages background. That file is gitignored and not required; without it the app falls back to the dark Catppuccin Crust background. Do not publish artwork you do not have rights to redistribute.

## Install and update

Prebuilt signed APKs are published on the [Releases](https://github.com/linusc9516/droidrice/releases) page. Release APKs are built from the public source without `reference/app-pages.jpg`, so app pages use the dark Crust fallback unless you build locally with your own image.

```sh
adb install -r output/DroidRice-0.15.9.apk
```

Verify the installed version and checksum:

```sh
adb shell dumpsys package local.mocha.offset | grep -E "versionCode|versionName"
adb shell pm path local.mocha.offset
adb shell sha256sum <installed-apk-path>
```

Prefer an in-place `adb install -r` update. Avoid `adb shell am force-stop local.mocha.offset` while testing: on some launchers this clears the active live-wallpaper binding and reverts Home to the system image wallpaper. Reapply DroidRice through the system Live wallpapers picker if that happens.

### Play Protect on browser/file-manager installs

DroidRice declares a notification-listener service so the media card can read the active Android media session. Google Play Protect's enhanced fraud protection can therefore block installing the APK from a browser or file manager with:

> App blocked to protect your device. This app can request access to sensitive data.

There is no “Install anyway” button for this warning. Install with ADB instead, which is not subject to the browser-sideloading check:

```sh
adb install -r DroidRice-0.15.9.apk
```

Alternatively, temporarily turn off **Play Store → profile → Play Protect → gear → Scan apps with Play Protect**, install the APK, then turn scanning back on. The block is permission-based; re-signing the APK does not avoid it while the notification listener is declared.

## Permissions and privacy

- `READ_CALENDAR` — reads selected Google calendars from Android's synced calendar store. DroidRice never writes to calendars.
- `READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE` (API 32 and below) — lists gallery albums and reads images in the selected album.
- Notification access (`NowPlaying`) — reads active media-session metadata and controls. Notification content is filtered out.
- `RECORD_AUDIO` and `MODIFY_AUDIO_SETTINGS` — optional audio visualizer; no audio is recorded or stored.
- `INTERNET` — Last.fm, Spotify, Gmail, Microsoft Graph and Open-Meteo API requests only. No telemetry or analytics.
- Location (optional) — used only to request current weather from Open-Meteo. No location history is stored.
- `WRITE_SECURE_SETTINGS` — optional; used only to restore the launcher's Home-page scroll setting after unlock.
- Calendar, Focus and wallpaper/gallery selections stay on-device. Chosen images are referenced through persisted Android URI permissions; the app does not copy them into its storage.
- Last.fm, Spotify, Gmail and Outlook credentials are entered in the app and encrypted with AndroidKeyStore-backed AES-GCM preferences. No API keys, tokens, signing keys or personal data belong in this repository.
- `android:allowBackup="false"` keeps app preferences out of Android cloud backup.

## Updates

- **0.15.9** — Added DroidRice Inbox and Weather home-screen widgets. Inbox reads Gmail (read-only) and high-importance Outlook mail through OAuth PKCE, tags forwarded mail by address, shows six rows and toggles between Gmail and Outlook from the top right. Weather uses Open-Meteo with the device location. Widget refreshes run through JobScheduler and keep the previous cache on transient failures.
- **0.15.8** — Status bar band in Catppuccin Mocha mauve behind the Home dashboard's status bar, readable with the dark icons HyperOS shows on a dark wallpaper. App-opening taps (player, calendar, Obsidian) now need a double tap so taps on the Recents screen cannot launch apps.
- **0.15.7** — Fixed dark status bar icons on dark wallpapers by reporting dark `WallpaperColors` from the live wallpaper, with a dark thumbnail. If the launcher has cached the old icon colour, restart the launcher or reboot once after updating.
- **0.15.6** — Fixed the Android 15 / HyperOS 3 live-wallpaper preview crash on fresh installs without calendar permission. Preview and `Set wallpaper` now work on the POCO F5.
- **0.15.5** — Added the Setup onboarding cards (live wallpaper, notification access, calendar, microphone, optional ADB command) and made the Home dashboard render on fresh installs without the optional ADB grant.
- **0.15.4** — First public release with media controls, calendar agenda, Obsidian Focus, gallery slideshow, app-pages wallpaper and performance cleanup.

## Limitations

- Live-tested on a POCO X8 Pro Max (HyperOS 4 / Android 17) and a POCO F5 (HyperOS 3 / Android 15). Other devices, Android versions and launchers are untested.
- The Home dashboard depends on launcher Home-page scroll offsets. Launchers that do not report offsets may keep the dashboard on the first page or fail to switch modes.
- The visualizer only reacts to eligible local playback and requires microphone permission. It does not generate synthetic bars.
- Calendar support is limited to synced Google accounts (`com.google`); local-only calendars are ignored.
- Obsidian Focus reads only `TODO.md` in the selected folder. It does not write to the vault.
- The app is a live wallpaper, not a KLWP preset or HyperOS theme. It does not modify lock-screen wallpapers, themes, icons or system UI.

## Project layout

- `automation/offset/` — native Android live wallpaper source, resources, manifest and build script.
- `automation/companion/` — historical page-detection companion; not required by the current live wallpaper.
- `config.json` — palette and geometry source used by the build.
- `tests/` — synthetic fixtures and a small Last.fm API test.
- `SPEC.md` — design notes and history.

## License

MIT — see `LICENSE`.
