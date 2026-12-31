# Implementation recipes

Read [Design](DESIGN.md) for the visual constraints. Paths are relative to `app/src/main/java/xyz/draumaz/tabletka/`. Snippets assume Compose imports, `xyz.draumaz.tabletka.design.*`, your app's `R`, and the string IDs shown. Add those IDs to `res/values/strings.xml` before compiling examples.

## Where a change belongs

Open `Previews.kt` in Android Studio for phone, night, large text and two-pane previews. They use `App` with an in-memory preference state. Use an emulator for gestures, platform glass, system bars, Back and persistence.

| Intent | First edit | Keep intact |
| --- | --- | --- |
| Launch, edge to edge, system icon contrast | `MainActivity.kt` | One root theme and one preference owner |
| Add, rename or reorder a destination | `App.kt` | Stable key, both icons, localized label, matching content |
| Customize palette or type | `design/Theme.kt`, `design/Typography.kt` | Paired roles, all 30 styles, actual variable axes |
| Add a screen | A product feature package beside `settings/` | Stateless controls with callbacks, independent preview data |
| Page scrolling, fold or system insets | `design/Shell.kt`, `design/LayoutPolicy.kt` | Nav overlay, bottom clearance, no double insets |
| Navigation interaction | `design/FloatingNav.kt` | Tab roles, labels, same coordinate space for drags and placement |
| Reusable rows, hero, sheet | `design/Components.kt` | Clip before ripple, count-aware corners, one target per row |
| Decorative motion | `design/Emblem.kt` | Graphics-layer reads, zero frames on pause |
| Appearance setting | `settings/Settings.kt`, `settings/PreferenceStore.kt`, `Preferences` | Defaults, persistence, restore, Undo, semantics |
| App name, art, starting theme | `res/values/strings.xml`, `drawable/mark.xml`, `mipmap-anydpi/ic_launcher.xml`, `values*/` | Adaptive and monochrome icon, light and dark starting surfaces |

The dependency direction is activity → app → features → design. Reusable controls take data and callbacks. Keep repository, launcher, service and permission logic outside the design package.

## Add a tab

Choose a stable, untranslated key. Add the destination and matching branch in the same change. Use a rounded filled selected icon and a recognizable outline when available. Keep labels short enough for the floating bar at normal phone width.

```kotlin
// In App's listOf(...)
Destination("history", stringResource(R.string.history), Icons.Rounded.History),

// In DraumazShell's when (key)
"history" -> HistoryPage(history, onOpen = openEntry)
```

The first destination is the root. A detail page belongs under its owning tab. The pill selects peer sections, so leave one-off actions such as Create, Retry and Delete inside the current screen. Nest a detail Back handler after the shell handler, enabled only while the detail is showing. For an app that already owns a navigation stack, drive `FloatingNav` directly from its active top-level route and apply the shell's insets, overlay and list clearance. Keep one source of selection.

## Build a compact screen

Model what the person can see and what they can do. A screen with a status hero and two secondary controls can be this small.

```kotlin
@Composable
fun PageScope.SessionPage(
    running: Boolean,
    reminders: Boolean,
    toggle: () -> Unit,
    setReminders: (Boolean) -> Unit,
    showHistory: () -> Unit,
) {
    Panels(first = {
        PageTitle(stringResource(R.string.session))
        Hero(
            title = stringResource(if (running) R.string.running else R.string.paused),
            action = stringResource(if (running) R.string.pause else R.string.start),
            icon = if (running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            onClick = toggle,
        ) {
            Emblem(running, Modifier.size(140.dp), running = running) {
                Icon(Icons.Rounded.Timer, null, Modifier.size(68.dp),
                    tint = MaterialTheme.colorScheme.primaryContainer)
            }
        }
    }, second = {
        SectionTitle(stringResource(R.string.options))
        Group({
            SwitchRow(stringResource(R.string.reminders), null,
                Icons.Rounded.Notifications, reminders, Tone.Secondary, setReminders)
        }, {
            ActionRow(stringResource(R.string.history), null,
                Icons.Rounded.History, Tone.Tertiary, showHistory)
        })
    })
}
```

`Panels` stacks both slots in one scroll on a phone. The same slots become independent columns on a tablet. Put the primary task first. Make the second panel useful even if the first is visible across a hinge. Do not add another `Scaffold` with system padding or a scroll modifier to either slot.

## Design a grouped section

- Use `Group({ … }, { … })` for small fixed lists. The shape is computed from the **visible** count. Build a filtered list before assigning first and last corners. A single item gets four large corners.
- Use `ActionRow` for a destination, `SwitchRow` for an immediate boolean change and `OptionRow` for a custom trailing value, radio button or status. Attach click semantics to the whole row.
- Use `ChoiceStrip` for a small finite choice. Keep labels localized and short. The control becomes vertical when a complete label would overflow. For detailed choices use a sheet with radio rows like `PaletteSheet`.
- For a slider, keep the drag value local in a remembered `SliderState`. Assign the new value in `onValueChange`, expose label and current value to accessibility, commit expensive work in `onValueChangeFinished`. Distinguish ticks from a strong endpoint cue. A changing numerical label belongs above the track so it cannot alter the drag distance.

## Long collections

A long list needs lazy measurement. Use a full-screen composable directly in a shell branch, outside `Panels`. The shell has already applied the safe drawing insets. This simple example is a single centered column. For a list/detail product expose the same split policy from `PageScope` and place a list and detail in separate bounded panes so neither spans a hinge.

```kotlin
@Composable
fun Entries(entries: List<Entry>, open: (Entry) -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp,
                top = 16.dp, bottom = NavClearance),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            item { PageTitle(stringResource(R.string.history)) }
            itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
                Surface(shape = groupShape(index, entries.size),
                    color = MaterialTheme.colorScheme.surfaceContainer) {
                    ActionRow(entry.title, entry.subtitle, Icons.Rounded.History) { open(entry) }
                }
            }
        }
    }
}
```

Here `Entry` is your model with stable `id`, `title` and nullable `subtitle`. Provide a useful empty screen when there are no entries. Keep data loading out of list item composition. If the list uses `Emblem`, supply `LocalScrolling` from its lazy list state to suspend idle animation during flings.

## Sheets, confirmation and failure

Use `DetailSheet` for a bounded secondary task. Keep the open flag and draft in the caller. Restore small draft values with `rememberSaveable` when appropriate. The sheet opens expanded and can scroll. For a long editor build a bounded body with a pinned action row and IME padding. Check keyboard visibility, navigation mode and 200% text.

```kotlin
var showPicker by rememberSaveable { mutableStateOf(false) }
// In the page
ActionRow(stringResource(R.string.choose), currentName, Icons.Rounded.Palette) {
    showPicker = true
}
// Beside the page
if (showPicker) {
    DetailSheet(stringResource(R.string.choose), dismiss = { showPicker = false }) {
        // Render choices here. Commit the stable ID, then close.
    }
}
```

Use a snackbar for a reversible operation. The host is already above the pill. Pass an immutable snapshot to Undo, dismiss an outdated action when a more recent change supersedes it, and choose a scope that lasts as long as the operation. Use an explicit confirmation for a permanent destructive action. Show persistent failures next to the affected control with a recovery path.

## State and ownership

| Lifetime | Store | Example |
| --- | --- | --- |
| Frame or gesture | `remember`, interaction source, draw state | Current thumb, angle, held state |
| Recreation and saved tab | `rememberSaveable` above panel slots | Selected key, open picker, short draft |
| App restart | `PreferenceStore` for the four UI fields | Palette, mode, idle motion, haptics |
| Business state | Feature ViewModel + repository when needed | History, permissions, device state, sync |
| Durable or sensitive data | Product-specific storage with explicit backup and access decisions | Records, credentials |

The reference has no backend or dependency injection framework. Its tiny preference snapshot is read synchronously once per activity creation. For a larger store move disk access off the UI thread. For streams use lifecycle-aware collection. Avoid initiating IO from rendering code. Rethrow coroutine cancellation before catching a broad exception. Do not treat the sample's saved tab state as a database.

For asynchronous work, model initial, checking, ready, empty and failed explicitly. While reconnecting keep the last trustworthy content visible with a status cue. Guard against late results replacing a newer request. A permission row should open the related system action only when tapped and recheck status on resume. Distinguish an unsupported capability from one that needs setup.

## Rebrand without losing the family resemblance

1. Set namespace and application ID together. Verify the debug ID adds `.debug` and the launcher activity still resolves to the code namespace.
2. Change the app name in resources, then replace the launcher mark, icon background, in-app footer mark and hero glyph. Review the starting window in both system themes.
3. Replace the default task and content. Remove every sample action that no longer applies. Keep a descriptive primary verb, one recognizable silhouette, and the grouped row hierarchy.
4. Keep the Flex file, axis mapping, notices and navigation. Set the default accent in one place and extend the contrast tests. If adding a persisted option, update default, reading, writing, restoration, UI and migration together.
5. Review the merged manifest before adding permissions, services or exported components. Release signing belongs to the downstream app. Keep local properties and key material out of version control.
6. Run `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. Exercise both tap and drag, state restoration, compact and expanded layouts, large text and Back. Report any device-only cases you could not verify.
