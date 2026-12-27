# Submitting pronige to F-Droid — step by step

F-Droid does **not** accept uploaded APKs. Instead, you give them the recipe
(this repository + the metadata file below) and their build server compiles
and signs the APK. That guarantees users get a reproducible,
binary-from-source build.

## 0. Prerequisites

- The pronige source must be in a **public** git repository
  (`https://github.com/starbroker/pronige`).
- The repo must build from a clean checkout:
  `gradle assembleRelease` (JDK 17, Gradle 8.9) — the CI workflow in
  `.github/workflows/android-build.yml` proves this works on every push.
- A free account on https://gitlab.com (F-Droid's merge requests live there).

## 1. Prepare the metadata file

`metadata/com.pronige.app.yml` in this repo is the ready-to-use recipe
(author `himank.J`, categories `App Manager` + `Security`, build pinned to
the `v1.0.0` tag). It passes `fdroid lint` (fdroidserver 2.4.6). If you build
a different commit, replace `v1.0.0` under `Builds:` with that tag or SHA.

## 2. Fork fdroiddata and open a merge request

1. Log in to GitLab, then open https://gitlab.com/fdroid/fdroiddata
2. Click **Fork** (choose your personal namespace).
3. In your fork, create a new branch, e.g. `pronige-1.0.0`.
4. Add the file at `metadata/com.pronige.app.yml`.
5. Commit, then **Create merge request** against `fdroid/fdroiddata`.
6. Title convention: e.g. `New app: pronige (com.pronige.app)`.
   Mention that the app is new, include a short description and note that
   it has no binaries, proprietary deps, or trackers.

## 3. Review

The F-Droid team will review, usually within days. Common requests:

- Fix metadata formatting (their CI bot `fdroid checkupdates` /
  `fdroid lint` validates your YAML — you can run these locally:
  `git clone https://gitlab.com/fdroid/fdroiddata && cd fdroiddata &&
  pip3 install fdroidserver && fdroid lint com.pronige.app`).
- Clarify the `QUERY_ALL_PACKAGES` and accessibility usage (permission
  manager; the app is offline and has no INTERNET permission — say so).
- Sometimes they ask you to include the Gradle wrapper — the
  `gradle-wrapper.yml` workflow commits it automatically to the repo.

## 4. Merged = published

Once merged, F-Droid builds and signs `pronige`. It then appears at:

- The F-Droid client catalog (categories *App Manager*, *Security*)
- https://f-droid.org/packages/com.pronige.app/
- Browsing mirrors automatically pick it up.

Updates work the same way: bump `versionCode`/`versionName` in
`app/build.gradle.kts`, push a tag like `v1.0.1`, and send another small
merge request adding the new `Builds:` entry (or rely on
`AutoUpdateMode: Version` + tags once accepted).

## Useful links

- fdroiddata: https://gitlab.com/fdroid/fdroiddata
- Inclusion policy: https://f-droid.org/docs/Inclusion_Policy/
- Metadata syntax: https://f-droid.org/docs/Build_Metadata_Reference/
- Quickstart (new apps): https://f-droid.org/docs/Submitting_to_F-Droid_Repository/
