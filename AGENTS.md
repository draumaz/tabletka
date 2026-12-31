# Agent guide for Tabletka

Native Android clean-room app built with Jetpack Compose, Material 3 Expressive, and Kotlin on a single `:app` module. Follows the **draumaz m3e** design contract ([docs/DESIGN.md](docs/DESIGN.md), [docs/RECIPES.md](docs/RECIPES.md)).

## Architecture & Guardrails

- **Application ID**: `xyz.draumaz.tabletka` (debug: `xyz.draumaz.tabletka.debug`).
- **Zero extra dependencies**: Stay on the pinned stack (Gradle 9.9.4, AGP 9.5.3, Compose 2.5.0, Compose BOM 2026.12.00, compileSdk 37.2, minSdk 30, targetSdk 37). Use built-in `SQLiteOpenHelper`, `JsonCodec`, `javax.crypto`, `AlarmManager`, `PdfDocument`, and SAF contracts.
- **Clean-room & data licensing**: `tools/build_catalog.py` ingests only open-licensed public datasets (PsychonautWiki CC BY-SA 4.0, TripSit, openFDA/FDA GSRS, PubChem, Wikidata CC0) plus authored published reference tables in `tools/reference_data/`. Never add proprietary/restricted datasets. Keep `DATA-LICENSES.txt`, `MIT-Kestrel.txt`, and `OFL-GoogleSans.txt` packaged in `app/src/main/assets/`.
- **Voice**: Anti-guilt, non-preachy personal-record tone. Never use the phrase "harm reduction" in consumer UI copy. Keep the "Not medical advice" estimate notice prominent. No shaming adherence streaks.
- **Pure Kotlin core**: Keep `domain/`, `engine/`, `data/json/`, `data/backup/`, `data/deeplink/`, and `data/io/ImportExportEngine.kt` free of Android framework imports so they stay fast and JVM unit-testable.
- **Design signatures**: Preserve `FloatingNav` (expanding selected pill, drag selection, SDK 37.2+ `Glass` fallback, `NavClearance`), wide rounded `google_sans_flex.ttf` across all 30 roles, `Group`/`groupShape`, `Hero`, `PageTitle`, `DetailSheet`, `ChoiceStrip`, `fontFeatureSettings = "tnum"` for numeric counters/PK readouts, and 48 dp minimum targets.

## Key Files

| Area | Files |
| --- | --- |
| Entry & routing | `MainActivity.kt`, `App.kt`, `Previews.kt` |
| Design & charts | `design/Theme.kt`, `Typography.kt`, `FloatingNav.kt`, `Glass.kt`, `Shell.kt`, `Components.kt`, `Emblem.kt`, `Charts.kt` |
| Domain & engines | `domain/*.kt`, `engine/*.kt` |
| Storage & IO | `data/catalog/CatalogDatabase.kt`, `data/store/{JournalDatabase,ProfileManager,TabletkaRepository}.kt`, `data/backup/BackupCrypto.kt`, `data/io/{ImportExportEngine,PdfReportWriter}.kt`, `data/deeplink/DeepLinkCodec.kt`, `data/notifications/ReminderScheduler.kt` |
| Screens | `features/journal/`, `features/quicklog/`, `features/library/`, `features/tools/`, `features/insights/`, `features/lock/`, `settings/` |
| Catalog pipeline | `tools/build_catalog.py`, `tools/reference_data/*.json` |

## Verification

```sh
python3 tools/build_catalog.py --verify
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

The owner's live Android devices and emulators are both approved for ADB installs and testing. Use `adb devices -l` to identify the intended target and `adb -s <serial>` for device commands. Prefer in-place updates to preserve local data. Confirm before uninstalling or clearing app data unless the owner has already authorized that step.
