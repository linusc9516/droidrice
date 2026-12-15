# Mocha Home — project specification
## Objective
A clean minimal live wallpaper for an Android phone with a stock launcher, portrait approximately 20:9. No root or launcher replacement. The design originated as a KLWP concept and is now implemented as a native Android live wallpaper (`local.mocha.offset`). Prefer minimal extra apps.

## Design
Catppuccin Mocha, see config.json. Solid Crust background or a user-selected wallpaper image. Three vertically centered equal-width cards: media, calendar, TODO. Reference 720x1600 units (not physical pixels or dp); verify scaling, insets, and actual corner-radius semantics. 656-wide cards, 28 gap, 32 inner padding, 48 nominal radius, 2 nominal stroke. Media 440, calendar 448, Focus 300 as initial targets. Total 1244 including gaps, reference top 178. Validate dock/status insets and compact rows on actual device; shrink or paginate rather than overlap. Character direction: optional user-supplied art. Do not assume an asset is supplied; use a neutral placeholder until chosen. Catppuccin Mocha with Mauve primary, Lavender secondary, Sapphire (#74C7EC) as selective accent. Red reserved for confirmed loved state. Keep text contrast and avoid busy decoration. Use clean sans-serif, single-line ellipsized titles, restrained accents, sufficient touch areas. No animations except audio and useful state transitions. Keep dock clear.

## Layer hierarchy (logical; adapt to actual Kustom schema)
```
ROOT (Crust background)
  MainStack (vertical, centered)
    MediaCard (overlap)
      CardBackground
      CharacterFrame (overlap: backdrop, mask, PNG)
      AlbumArt (rounded bitmap shape)
      Metadata (player, title, artist)
      Controls (previous, play/pause, next, heart)
      IdleVisualizer (14 static bars)
      CardBorder (draw last; avoid intercepting touches)
    CalendarCard (overlap)
      CardBackground
      MonthYear
      WeekStrip (horizontal stack: Mon–Sun)
        Each day: fixed-size highlight, weekday, date
      UpcomingEvent (track background, accent line, label, title, time)
      CardBorder
    TodoCard (overlap)
      CardBackground
      Header (title, count)
      ProgressBar (track, fill)
      TaskList (three fixed rows: checkbox, text)
      MoreTasks / open-note affordance
      CardBorder
  VizBar01 ... VizBar14 (root animated modules if required)
```
## Media
Relative top-left coordinates in reference units: album (32,32) 124x124 radius 20; metadata (176,32) 216x124; controls (32,168) 344x80; visualizer (32,270) 336x128; character region (408,0) 248x440. Clip all art and backdrop to outer rounded card; validate mask/layer order, use pre-masked assets if necessary. Controls local centers x=36,122,208,304, y=40; visual icon sizes 36,42,36,38, play circle 80. Increase invisible hitboxes where possible. Metadata sizes player 18, title 26, artist 20. Native media controls; Spotify, SoundCloud, Auxio preferred players. Probe package IDs; candidates com.spotify.music, com.soundcloud.android, org.oxycblt.auxio (verify). Active player should reflect active media session, not last opened app. Test no-player fallback. Candidate Kustom formulas (validate in installed editor):
```
$mi(cover)$
$if(mi(title)="", "Nothing playing", mi(title))$
$if(mi(artist)="", "Select a music player", mi(artist))$
$if(mi(package)="com.spotify.music", "SPOTIFY", mi(package)="com.soundcloud.android", "SOUNDCLOUD", mi(package)="org.oxycblt.auxio", "AUXIO", "MEDIA")$
$if(mi(state)=PLAYING, ALWAYS, REMOVE)$
$if(mi(state)=PLAYING, REMOVE, ALWAYS)$
```
Use separate overlapping play/pause icons if dynamic icon property unsupported. Both trigger native play/pause; previous/next use native media actions. Album may open active player if supported.

### Visualizer
Do NOT use `$mu(v,x)$`: mu is math, not spectrum. Native Music Visualizer animation, bottom anchored scale-Y, 14 bars width 14 height max 128 spacing 10, radius 7, Mauve. Candidate indices 0,2,...26 in a 64-band spectrum if supported. Confirm actual animation properties and spectrum options via editor/export. Root-level bars must be aligned to media after adding third card: derive first center from card left 32 + internal left 32 + half bar width 7 = 71, relative to screen center x=-289; add optional 5-unit centering inset for x=-284; increment 24; center y=-246 (derive from media top 220 + 270 + 64 - 800). Static idle bars height 6 at same baseline (y=618 reference); visibility inverse of active state. Audio capture is device/player dependent. Do not fake actual spectrum with random bars. If unsupported, offer explicitly labeled static fallback. Start default refresh and tune battery impact.

### Last.fm heart
Like tracks across supported players through the Last.fm API. Outline Lavender, filled Red. Use confirmed track-specific status; unknown should be distinct from confirmed unliked (e.g. muted outline), no optimistic success. Avoid embedding Last.fm secrets; the user enters their own API key and shared secret in the app. Match current player track identity and corrected scrobble identity; guard track changes during requests. Avoid repeated love/unlove toggles from double taps; report errors.

## Calendar — v3 canonical agenda
Google Calendar is the scheduling source of truth; use Android's synced calendar provider, selected calendars and calendar read permission. No Google API credentials required for the native route. Recurring lectures, tutorials, labs, meetings and personal time blocks must appear as actual occurrences, respecting exceptions/cancellations, timezone, all-day events and cross-midnight intervals. Verify installed Kustom ci() selectors and date semantics before implementation; the previous next-event-only layout is superseded.

Default card: Mauve month/year, Mon–Sun week strip with current day pill and small capped event-count dots; selected-day browsing if practical, with return-to-today action. Below, a compact agenda for today, up to three event rows including ongoing events, with overflow count. Current event shows start/end, location if present, remaining time and progress (clamped 0–100%, guard zero duration). Future rows show start/end and title. During gaps show next event and optionally time until it starts / next free block. Free day or after final event shows next future event with date; permission/read failure is distinct from empty schedule. Use 24h time initially. Long titles truncate visually. Separate all-day items from timed events. Display busy duration as union of overlapping timed intervals, not double counted; free blocks are gaps between commitments, not a claim that user has no obligations. Use local timezone and date boundaries.

Optional alternate daily timeline: tap header or explicit toggle to replace Focus area temporarily with proportional time blocks, current-time line for today only, overlap lanes if feasible, return control; never add a launcher page. Keep default agenda compact; timeline is secondary and not a blocker. Colors: Sapphire for ongoing/primary event accents, Lavender and Mauve for other categories; use calendar identity or configurable title mapping, not guessed classification. Tap event/card to open Calendar via verified supported action. Verify event counts and selectors with actual sync, including whether ongoing events are returned; use a minimal read-only bridge if native formulas cannot retrieve needed data reliably. Candidate functions to validate: ci(title,...), ci(start,...), ci(end,...), ci(loc,...), ci(ecount,...), df(MMMM yyyy), df(f). Prioritize correct output over formula-only implementation.

## Obsidian Focus — v3 canonical task model
Read `TODO.md` from a user-selected Obsidian vault folder through Android's document picker, read-only. The note is a hierarchical personal dashboard, not a finite project; headings are user-defined. Default Focus shows three pending actionable tasks, priority markers first then original order within Main; category toggle for Main, Dates, Overdue and other discovered sections; optional All. No overall completion bar by default. Show pending/overflow count if useful and overdue count in Peach. Dated items are distinguishable as due vs scheduled vs start; scheduled date passing is not a missed deadline. Surface upcoming nonduplicate dated tasks in agenda only if space permits, labeled Obsidian; otherwise in Dates view. Keep focus and agenda rows distinct. Preserve source order for equal priorities; do not rewrite or reschedule tasks.

Parse standard Markdown checkboxes (including indentation and uppercase X), heading hierarchy, Obsidian links/display aliases, external links, Unicode, line endings, fenced code, continuation lines, Tasks priority markers (including ⏫ 🔼), due 📅, scheduled ⏳, start 🛫, recurrence 🔁. Validate actual syntax and plugin usage; do not assume recurrence expansion in local text. Strip metadata only for display; retain full source identity, dates and text. Handle missing/empty/permission-denied separately. Never bypass storage permissions. Parse the synthetic fixture first; no real vault writes. Open the note through an Obsidian URI using the selected vault name and `TODO.md`. Optional completion/quick add later only by explicit approval, with exact source identity, revision checks, backup and safe conflict handling. No automatic edits to Calendar either.

## Cross-source display deduplication
Google Calendar authoritative for time commitments; Obsidian authoritative for actionable tasks/deadlines. Deduplicate only a confidently matching event (normalized title plus local occurrence date; time if present, explicit link or mapping preferred). Restrict automatic suppression to event-like entries, e.g. Event section or explicit classification. Never suppress a separate preparation task, assignment deadline or study block merely because titles are similar. Ambiguous matches stay visible or are flagged for review; avoid fuzzy destructive matches. Matching is display-only, read-only, preserves underlying note and calendar. If a matching calendar event is deleted or fails sync, do not silently hide the Obsidian entry. No two-way sync requested.

## Android and launcher compatibility
Verify app version, Android permissions and touch behavior before building. Grant notification access for media metadata, calendar permission, audio capture permission if prompted, and file access through the document picker. Test stock launcher touches, dock, screen off/on, reboot, player switching. Menus vary by device/region. Avoid unnecessary accessibility privileges and broad storage grants. No guarantee audio capture works for all players.

## Scope and sequencing
The three cards are drawn by the native live wallpaper, not separate KLWP/KWGT widgets. Build and test the Home screen first; no lockscreen or system-theme changes are required. Keep the palette and art reusable, and do not block Home delivery on lockscreen compatibility. Use a clean Catppuccin Mocha aesthetic; character art is optional.
