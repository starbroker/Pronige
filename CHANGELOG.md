# Changelog

## 1.0.2 - 2027-01-02

- Quick Settings tile: arm or disarm the Sentinel straight from the
  notification shade — no need to open the app. Add it via the shade's
  edit mode ("pronige sentinel").
- Pause: tap **Pause 30 min** (Home tab or the Sentinel notification) to
  suspend gating for half an hour — restores and heals keep working while
  paused, so nothing is ever stranded. Resume early with one tap.
- Gate now: force-gate a guarded app immediately from its detail sheet,
  skipping the recents window and the two-sighting confirmation. The
  override lifts itself the moment you actually open the app (or
  unguard/exclude it).
- The Sentinel notification now opens the app when tapped, shows the pause
  countdown, and carries the Pause/Resume action.
- Setup → About now shows the real installed version (it was stuck at
  "1.0.0").

## 1.0.1 - 2026-12-30

- New brand icon: the launcher icon is now the new Pronige brand mark — a
  plain glossy shield on black, matching the store listing icon and banner.
- Fastlane brand assets (icon, feature graphic) added for store listings.
- No functional changes.

## 1.0.0 - 2026-12-27

- Initial release by himank.J.
- Liquid Glass monochrome (black & white, iOS-style) Compose UI, with an
  iOS-style bottom dock: a glass pill slides behind the active tab with a
  spring animation and the icon pops on selection.
- Sentinel foreground service: watches guarded apps and gates their
  permissions the moment they are closed (not running and not in recents).
- Restores permissions automatically when you open the app again.
- Two gate engines: root mode (instant `pm grant/revoke`) and accessibility
  mode (drives the Settings permission switches for you, no root needed).
- Permission snapshots: exactly the permissions the app had before gating are
  restored, no more, no less.
- Excluded apps: guard an app but keep its permissions alive in the
  background (messaging, alarms, wearable companions). Anything gated before
  the exclusion heals back automatically; removing a guard also restores
  what was gated, so apps are never stranded.
- Instant restore: the accessibility service watches window events and wakes
  the Sentinel the moment a guarded app is opened — permissions go live
  right away, then you land back inside your app (no full-tick wait).
  Gating still needs two consecutive closed sightings, so quick task
  switches never lose permissions.
- Fully offline: no INTERNET permission, no analytics, no tracking.
- Setup screen with usage-access / accessibility / battery-optimization
  status, tuning (check interval, recents window), an activity log preview
  with a clear-log button, and About.
- OS-safety layer: the default home app, dialer, SMS app, active keyboard
  and core system components (SystemUI, Settings, telephony) are never
  gateable — they show a SYSTEM badge with the guard switch disabled, the
  ViewModel refuses guarding them, the Sentinel auto-releases and heals
  them if defaults change mid-run, and the PermissionActor blocks any
  revoke for them as a final backstop. pronige cannot make the phone
  unusable.
- Lean accessibility footprint: the service subscribes only to window
  state changes (no content-changed flood, no gesture capability, no
  interactive-window retrieval).
- Crash-safety hardening for Android 8-15: guarded foreground-service starts,
  bounded root probes, per-package scan guards, LruCache app icons,
  background-thread polling, process-wide uncaught-exception logging.
