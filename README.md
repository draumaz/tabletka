# Tabletka

A clean-room Android dose journal, offline pharmacology reference, and pharmacokinetic timeline built with **Jetpack Compose**, **Material 3 Expressive**, and **Kotlin**, following the **draumaz m3e** design contract.

> Not medical advice. Pharmacokinetic, tolerance, and interaction models are population estimates for personal record-keeping and educational reference.

## Highlights

- **Floating M3E navigation & wide rounded Google Sans Flex** — preserves the expanding floating pill with drag selection, SDK 37.2+ backdrop blur fallback, grouped tonal rows, and high-contrast Lilac / Mint / Peach / Wallpaper themes.
- **Offline pharmacology catalog (1,213 substances)** — built by [tools/build_catalog.py](tools/build_catalog.py) exclusively from open-licensed datasets (PsychonautWiki CC BY-SA 4.0, TripSit, openFDA / FDA GSRS, NCBI PubChem, Wikidata CC0) plus published clinical reference tables (Ashton Manual 2002, CDC 2022 MME, FDA ICH M12 CYP DDI, depot ester PK, ER release profiles). No proprietary or restricted data.
- **Multi-dose Quick Log composer** — stages individual substances, routines, and combination products; smart steppers, unit family conversions (`µg`/`mg`/`g`/`mL`/counts/custom units), alcohol ABV × mL calculator, approximate/unknown flags, meal state, and live interaction alerts against both staged and active doses.
- **Pharmacokinetic & pharmacodynamic engines (pure Kotlin, JVM-tested)** — one-compartment Bateman & L'Hôpital limit, Newton-Raphson `ka`, RK4 Michaelis-Menten, exact zero-order alcohol `ZeroOrderCourse` (with sipping + 80% clearance band), 3-compartment depot ester PK, multi-input ER `DoseKinetics`, split flat-top generalized Gaussian timeline curves with Hill redose superposition, 3-axis `EffectEngine` with 27-point quadrature uncertainty bands, Borbély `SleepHorizon`, 4-layer interaction engine (overrides, PD class rules, CYP PK bridges, Alcohol+Benzo escalation), 365-day multi-layer tolerance replay, pure-ledger inventory replay, and journal-day adherence calendar (without shaming streaks).
- **Local-first privacy** — isolated per-profile SQLite databases, optional App Lock passcode + separate Decoy Journal PIN (PBKDF2-HMAC-SHA256 salted hashes), notification privacy disclosure modes (hide names / hide details), zero cloud/account requirements, and `android:allowBackup="false"`.
- **Import, export & encrypted backups** — auto-detects Encrypted Backup (AES-256-GCM + PBKDF2-HMAC-SHA256 600k rounds + authenticated AAD), Tabletka/Piru JSON v2, PsychonautWiki Journal JSON, Legacy Piru JSON, DrugsPRO JSON, psylogs.substance.wiki JSON, and RFC-4180 CSV/TSV/SSV (with formula-injection neutralization). Exports paginated clinical PDF (`PdfDocument`), Markdown, CSV, JSON v2, and encrypted `.tabletkaenc`. Includes local recovery snapshots and batch cleanup tools (remove duplicates, rename/move substance, convert units, shift timestamps).

## Architecture

Zero extra Gradle dependencies beyond the pinned draumaz m3e stack (Gradle 9.9.4, AGP 9.5.3, Compose compiler 2.5.0, Compose BOM 2026.12.00, compileSdk 37.2, minSdk 30, targetSdk 37):

| Package | Responsibility |
| --- | --- |
| `design/` | `DraumazTheme`, `Typography`, `FloatingNav`, `Glass`, `Shell`, `Components`, `Emblem`, `Charts` |
| `domain/` | Pure Kotlin models: `RouteOfAdministration`, `DoseQuantity`, `Psid`, `Substance`, `JournalModels`, `PhaseGlyph` |
| `engine/` | Pure Kotlin math & rules: `PkModel`, `PdModel`, `TimelineCurveEngine`, `EffectEngine`, `SessionClustering`, `InteractionEngine`, `ToleranceEngine`, `BodyLevelsEngine`, `EquivalenceEngine`, `InventoryEngine`, `AdherenceEngine`, `SearchAndColorEngines` |
| `data/` | `JsonCodec`, `BackupCrypto`, `DeepLinkCodec`, `ImportExportEngine`, `PdfReportWriter`, `CatalogDatabase`, `JournalDatabase`, `ProfileManager`, `TabletkaRepository`, `ReminderScheduler` |
| `features/` | `journal/`, `quicklog/`, `library/`, `tools/`, `insights/`, `lock/` |
| `settings/` | `PreferenceStore`, `SettingsPage`, `DataStorageScreen`, `PaletteSheet`, `CreditsSheet` |

## Build & Verify

```sh
python3 tools/build_catalog.py --verify
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

To rebuild `app/src/main/assets/tabletka_catalog.db` from open-licensed source JSONs:

```sh
python3 tools/build_catalog.py --sources /path/to/data/sources
```

Debug builds use `xyz.draumaz.tabletka.debug`. Release builds are unsigned until a downstream signing config is supplied. Bundled notices are in [app/src/main/assets](app/src/main/assets) (`DATA-LICENSES.txt`, `MIT-Kestrel.txt`, `OFL-GoogleSans.txt`).
