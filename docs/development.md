# Building Tabletka

Tabletka is a single Android app module. It uses Kotlin, Jetpack Compose and Material 3
Expressive. The Gradle wrapper and build scripts pin the tool versions.

## Build an APK

The project has been tested with JDK 21 and Android SDK Platform 37.2. Point `ANDROID_HOME` at your SDK or set
`sdk.dir` in a local `local.properties`. From the root of this repository, run

```sh
./gradlew :app:assembleDebug
```

Copy `app/build/outputs/apk/debug/app-debug.apk` to a device running Android 11 or later
and open it to install. The debug app has its own journal under `xyz.draumaz.tabletka.debug`.
The release app uses `xyz.draumaz.tabletka`. To move entries between them, use Tabletka’s
encrypted backup and import controls.

## Check a change

```sh
python3 tools/build_catalog.py --verify
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

The release task produces a minified, unsigned APK. Sign it with your own Android release key
and use that same key for future updates. Keep signing files and passwords out of Git.

## GitHub updates

Tabletka checks the latest stable release of `draumaz/tabletka`. Increment both `versionCode`
and the numeric `versionName` in `app/build.gradle.kts`. Use a matching release tag such as
`v1.1.0` for version `1.1.0` and attach one signed, universal APK such as
`Tabletka-1.1.0-release.apk`. Include user-facing changes in the release notes. Drafts and
prereleases are excluded. Pushing a commit or tag alone does not trigger an update.

The app checks the file length and GitHub's SHA-256 digest when provided. It verifies that
the package name and signer match the installed app, the APK's version matches the release,
the version code increases, and the device meets the minimum Android version. Debug APKs and
builds signed with a different key cannot update the official installation.

## Catalog

The [catalog](../app/src/main/assets/tabletka_catalog.db) ships in the APK. Building the app
doesn’t require downloading the source datasets. To regenerate it from a local source directory,
check the [data notices](../app/src/main/assets/DATA-LICENSES.txt) and the input layout in
[the catalog builder](../tools/build_catalog.py), then run

```sh
python3 tools/build_catalog.py --sources /path/to/data/sources
python3 tools/build_catalog.py --verify
```

## Code map

Paths below are relative to [the app package](../app/src/main/java/xyz/draumaz/tabletka).

| Area | Files |
| --- | --- |
| Activity and navigation | `MainActivity.kt`, `App.kt`, `design/Shell.kt`, `design/FloatingNav.kt` |
| Shared UI, motion and charts | `design/` |
| Journal, Quick Log, library, tools, insights and lock | `features/` |
| Preferences, backups and import controls | `settings/` |
| Home screen widget and shared Active now graph | `widget/`, `features/journal/ActiveChart.kt` |
| GitHub release checks, downloads and installer handoff | `updates/` |
| Entries, schedules and substance types | `domain/` |
| Search, timelines, interaction rules, inventory and calendar calculations | `engine/` |
| Catalog and journal databases, profiles, notifications and file formats | `data/` |

See the [design guide](DESIGN.md) and [device walkthrough](RECIPES.md#check-motion-on-a-device-or-emulator).
