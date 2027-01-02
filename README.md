# pronige

**Liquid-glass privacy gate for Android.** Apps keep their permissions only
while they are running or sitting in your recents window — the moment they
are closed, pronige gates (revokes) their permissions; the moment you open
them again, pronige restores exactly what they had.

Black & white. iOS-style liquid glass — frosted cards, monochrome switches,
and a bottom dock whose glass pill slides behind the active tab like iOS.
**Zero network access — the app has
no INTERNET permission, so nothing can ever leave your device.**

by **himank.J** (MIT license)

```
app running / in recents   →  permissions live (restore is instant via wake)
app closed                 →  permissions gated
app excluded               →  permissions live even in the background
sentinel paused            →  nothing new gets gated (restores still work)
```

## How it works

1. **Sentinel service** — a foreground service checks every few seconds
   which guarded apps are running or were used recently.
2. **Instant wake** — the accessibility service watches window events; the
   moment a guarded app comes to the front, the Sentinel re-checks at once
   (no waiting for the next tick), restores the app's snapshotted
   permissions, then drops you back inside the app you opened.
3. **Detection** — with *Usage access* pronige sees the foreground app and
   which apps were used within the recents window. (Android hides the real
   recents list, so "in recents" means "used within the last N minutes" —
   configurable in Setup.)
4. **Gating** — a closed app loses its dangerous permissions (camera,
   microphone, location, contacts, SMS, storage, ...). Before revoking,
   pronige snapshots exactly which permissions were granted. Two
   consecutive "closed" sightings are required, so a brief task-switch
   never triggers a gate.
5. **Restore** — when you open the app again, the snapshotted permissions
   are granted back automatically, one by one. Then the snapshot is cleared
   so pronige never fights you when you revoke something manually.
6. **Excluded apps** — some apps must keep working while you are not
   looking (messaging apps waiting for calls, alarm clocks, wearables
   companions, launchers). Toggle **Exclude** on a guarded app and the
   Sentinel leaves its permissions alone even when it is closed. Anything
   gated before the exclusion is healed back automatically on the next
   check — and the same heal runs when you remove a guard, so an app is
   never left stranded without its permissions.
7. **Pause & manual gate** — need the gate out of the way for half an hour?
   **Pause 30 min** (Home tab or the Sentinel notification) suspends gating
   while restores and heals keep working. And **Gate now** in an app's
   detail sheet force-gates it immediately, skipping the recents window;
   the override lifts itself the moment you open the app again. The Quick
   Settings tile arms/disarms the whole Sentinel from the shade.
8. **OS-safety layer** — pronige can never brick your phone. The default
   home app, dialer, SMS app, the active keyboard and core system
   components (SystemUI, Settings, the telephony stack) are not gateable:
   they carry a **SYSTEM** badge with the guard switch disabled. If a
   guarded app *becomes* critical later (you make it your default SMS app,
   say), the Sentinel auto-releases it, restores whatever was gated, and
   logs why — and the permission layer still refuses any revoke for
   critical packages as a final backstop. The activity log on the Home
   tab (with a clear button, also in **Setup → Activity log**) records
   every gate, restore and safety refusal; it lives only on your device
   and clears instantly.

### Gate engines

| Engine | Needs | How |
| --- | --- | --- |
| **Root mode** | rooted device | instant `su -c pm grant/revoke` |
| **Accessibility gate** | no root | pronige opens the app's permission page in Android Settings and flips the switches for you |

The accessibility gate is locale-aware (matches localized permission group
labels + view IDs) but Settings layouts differ per ROM; if a switch isn't
found it logs the miss in the Activity feed instead of guessing.

## Setup

1. Open **Setup** → grant **Usage access**.
2. Enable **pronige permission gate** in **Accessibility settings**.
3. (Rooted? Toggle **Root mode** instead.)
4. Go to **Apps**, toggle **Guard** for the apps you want gated. An app
   that should keep its permissions in the background? Leave it guarded and
   tap **EXCLUDE** (or flip the switch in its detail sheet).
5. Flip the **Sentinel** switch on the home screen. Done.
6. Optional: open the Quick Settings shade → edit tiles → drag in
   **pronige sentinel** to arm/disarm without opening the app.

## Build the APK

JDK 17 + Gradle 8.9:

```bash
git clone https://github.com/starbroker/pronige
cd pronige
gradle assembleDebug        # → app/build/outputs/apk/debug/app-debug.apk
```

CI (`.github/workflows/android-build.yml`) builds debug + signed release
APKs on every push and uploads them as artifacts; pushing a tag like
`v1.0.0` publishes them as a GitHub release. No wrapper? The
`gradle-wrapper.yml` workflow commits it for you automatically.

Optional signing for local release builds via environment variables:
`PRONIGE_KEYSTORE`, `PRONIGE_KEYSTORE_PASSWORD`, `PRONIGE_KEY_ALIAS`,
`PRONIGE_KEY_PASSWORD` (see `app/build.gradle.kts`).

## F-Droid

pronige is built for F-Droid inclusion: FOSS (MIT), no proprietary
dependencies, reproducible Gradle build, no network permission.

- Ready-to-use metadata: [`metadata/com.pronige.app.yml`](metadata/com.pronige.app.yml)
- Step-by-step submission guide: [`docs/fdroid-submission.md`](docs/fdroid-submission.md)
- What the CI workflow does and does NOT publish, plus the full device
  compatibility / crash-safety matrix: [`docs/publishing.md`](docs/publishing.md)

Short version: fork `fdroid/fdroiddata` on GitLab, drop the metadata file
into `metadata/`, open a merge request — F-Droid builds and signs; you never
upload binaries.

## Limitations (honest)

- Android never exposes the real recents list; "in recents" is approximated
  by a usage window (default 15 min, configurable).
- Accessibility gating takes a few seconds per permission (Settings has to
  open); root mode is instant.
- Settings layouts vary per ROM and language; the gate matches many locales
  and falls back gracefully.
- The restore on app-open needs a few seconds — that is the price of doing
  this without root. Verify behavior on your device.
- Use at your own risk.

## Privacy

- No `INTERNET` permission — pronige is physically incapable of sending
  data anywhere.
- No analytics, no ads, no tracking, no dependencies beyond AndroidX/Compose.
- `QUERY_ALL_PACKAGES` is required to list apps and read their permission
  state (it's a permission manager, after all).
- The accessibility service subscribes only to window-state events from
  the system and inspects only the Settings pages pronige itself opens.
- The activity log is device-local and user-clearable (Setup → Activity log
  → Clear log, or the Clear button on the Home tab).

## License

MIT — see [LICENSE](LICENSE).
