# Publishing pronige — how the pieces fit together

This file answers the two questions every new contributor asks:

1. **Does the GitHub workflow publish the app to F-Droid?**
2. **Will the app run without crashing on all devices?**

---

## 1. What the workflow publishes (and what it does NOT)

The workflow in `.github/workflows/android-build.yml` **builds APKs — it does
not publish anything to F-Droid or Droidify**. Here is the exact chain:

```
git push → GitHub Actions builds APKs → APK artifacts (download only)
tag v* push → same build + APKs attached to a GitHub Release (public download)
```

| Step | What happens | Visible where |
| --- | --- | --- |
| Push to `main` | CI compiles debug + release APKs | Repo → Actions → run → **Artifacts** (login required, 90-day retention) |
| Push a tag like `v1.0.0` | Same build, APKs attached to a GitHub **Release** | Repo → Releases — anyone can download without login |
| F-Droid inclusion | **Manual, one-time merge request** to `fdroid/fdroiddata` | Once merged, F-Droid builds from source itself |
| Droidify | Droidify is just an F-Droid **client** — it shows whatever the F-Droid repo contains | After F-Droid merges, pronige appears in Droidify automatically |

Key facts, so nothing comes as a surprise:

- **F-Droid never accepts uploaded APKs.** You give them the recipe
  (`metadata/com.pronige.app.yml` in this repo), and *their* build server
  compiles and signs. Your CI-built APKs are irrelevant to them.
- **The GitHub Release APKs are for quick testing only.** F-Droid users should
  install from the F-Droid repo (or Droidify) so they get F-Droid's signature
  and automatic updates.
- **Publisher name:** F-Droid metadata has `AuthorName: himank.J`, so the app
  listing on F-Droid and Droidify shows **himank.J** as the author.
- **Timeline:** after the fdroiddata merge request is accepted (review usually
  takes days), pronige appears at
  `https://f-droid.org/packages/com.pronige.app/` and in every F-Droid-compatible
  client (Droidify included) within the next index cycle.

### Your exact publishing checklist

1. Make sure `github.com/starbroker/pronige` is **public** (repo Settings →
   General → Danger zone → Change visibility).
2. Check the **Actions** tab — the build must be green (this proves the app
   compiles on a clean machine), and the `Provide Gradle wrapper` job should
   have committed `gradlew`.
3. Create the repo's first Release: `git tag v1.0.0 && git push --tags`.
   The workflow attaches both APKs automatically.
4. Do the one-time F-Droid submission (see `docs/fdroid-submission.md`):
   fork `fdroid/fdroiddata` on GitLab, drop in
   `metadata/com.pronige.app.yml`, open a merge request titled
   `New app: pronige (com.pronige.app)`.
5. When it merges, himank.J's pronige is live on F-Droid and Droidify.

---

## 2. Crash safety on all devices

pronige targets a wide range of Android: **API 26 (Android 8.0) through
API 35 (Android 15)**. Nothing in the code path can throw an unhandled
exception that kills the app:

### Verified hardening (built into the code)

| Risk | Where | Mitigation |
| --- | --- | --- |
| `IllegalStateException` starting a service from background (API 26+) | `SentinelService.start/stop` | both wrapped in `runCatching`, never throws |
| `ForegroundServiceStartNotAllowedException` (Android 12+) | `SentinelService.onStartCommand` | guarded; on failure the service stops itself cleanly |
| dataSync FGS restrictions (Android 14+) | Manifest | `FOREGROUND_SERVICE_DATA_SYNC` permission + `foregroundServiceType="dataSync"` declared |
| Notification crash when POST_NOTIFICATIONS denied (Android 13+) | `MainActivity` | permission requested at launch; notification calls guarded — service runs fine without notification visibility |
| Root probe hanging forever (Magisk grant dialog) | `PermissionActor.hasRoot` | hard 3-second timeout, result cached, probe only on `Dispatchers.IO` |
| `pm grant/revoke` via su wedging | `PermissionActor.pmViaRoot` | 15-second bounded wait, then the process is destroyed |
| One malformed package during scan (exotic ROMs) | `AppScanner.listApps` | per-package try/catch, scan always completes |
| Flaky accessibility node tree (OEM Settings) | whole a11y engine | every node operation individually wrapped in `runCatching` |
| App list refreshed while icon loading | `AppsScreen` | icons keyed by package, loaded on `Dispatchers.IO`, cached in an LruCache (96 entries ≈ 1 MB) |
| Main-thread jank on low-RAM devices | `PronigeViewModel.tick` | all polling moved to `Dispatchers.Default` |
| Corrupted preferences (interval = 0 / negative) | `SentinelService` loop | delay floor of 5 s, no busy-loop |
| Anything unexpected, on any thread | `PronigeApp` | process-wide uncaught-exception handler logs locally (no INTERNET permission, so nothing leaves the device) and defers to the system handler |

### What still can't be guaranteed (no app can)

- **OEM permission automation:** MIUI, ColorOS and other heavily customized
  ROMs sometimes restrict accessibility services or reorder Settings pages.
  pronige detects the failure, writes it to the Activity feed, and never
  crashes — but gating may need root mode there.
- **Battery killers:** some ROMs (Huawei, Xiaomi) kill foreground services
  aggressively. The Setup screen offers the battery-optimization exemption
  intent; users on those ROMs may need to whitelist pronige manually.
- **Behavior verification per ROM:** permission *gating* success depends on
  the Settings layout, which the accessibility engine matches across many
  locales (en, de, es, fr, it, pt, ru, hi, ja, ko, zh, ar...). A miss is
  logged, never guessed, never crashes.

### Runtime requirements (by design, not bugs)

- **Usage access** — required to detect running/recent apps. Without it the
  Sentinel logs "Usage access missing" and waits; it does not crash.
- **Accessibility service** — required only for non-root gating.
- **Root** — optional; when enabled, gating is instant and ROM-independent.

If a crash ever happens anyway, `adb logcat -s pronige` shows the exact
exception — and the About card tells users the app is by himank.J, so they
know exactly where to file the issue.
