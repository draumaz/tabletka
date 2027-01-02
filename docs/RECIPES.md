# Implementation recipes

Read [Design](DESIGN.md) for the visual constraints. Paths are relative to `app/src/main/java/xyz/draumaz/tabletka/`. Snippets assume Compose imports, `xyz.draumaz.tabletka.design.*`, your app's `R`, and the string IDs shown. Add those IDs to `res/values/strings.xml` before compiling examples.

## Where a change belongs

Open `Previews.kt` in Android Studio for phone, night, large text and two-pane previews. They use `App` with an in-memory preference state. Use a device or emulator for gestures, platform glass, system bars, Back and persistence.

| Intent | First edit | Keep intact |
| --- | --- | --- |
| Launch, edge to edge, system icon contrast | `MainActivity.kt` | One root theme and one preference owner |
| Add, rename or reorder a destination | `App.kt` | Stable key, both icons, localized label, matching content |
| Customize palette or type | `design/Theme.kt`, `design/Typography.kt` | Paired roles, all 30 styles, actual variable axes |
| Add a screen | A product feature package beside `settings/` | Stateless controls with callbacks, independent preview data |
| Page scrolling, fold or system insets | `design/Shell.kt`, `design/LayoutPolicy.kt` | Nav overlay, bottom clearance, no double insets |
| Navigation interaction | `design/FloatingNav.kt` | Tab roles, labels, same coordinate space for drags and placement |
| Press feedback | `design/Motion.kt` | Use the Spring button or chip wrappers, or `cardAction` for a row. Share the interaction source with the ripple and emit one key tap on click |
| Reusable rows, hero, sheet | `design/Components.kt` | Clip before ripple, count-aware corners, one target per row |
| Item entry | `design/ItemSearchField.kt`, `features/quicklog/` | Keep the cursor still, animate keyed results and dismiss the keyboard in the field’s own window |
| Entry timestamps | `design/EntryTimePicker.kt`, `domain/EntryTime.kt` | Resolve relative shortcuts once per batch at Save. Preserve the local calendar day and the selected minute for exact times |
| Decorative motion | `design/Emblem.kt` | Graphics-layer reads, zero frames on pause |
| Appearance setting | `settings/Settings.kt`, `settings/PreferenceStore.kt`, `Preferences` | Defaults, persistence, restore, Undo, semantics |
| App name, art, starting theme | `res/values/strings.xml`, `drawable/mark.xml`, `mipmap-anydpi/ic_launcher.xml`, `values*/` | Adaptive and monochrome icon, light and dark starting surfaces |

The dependency direction is activity → app → features → design. Reusable controls take data and callbacks. Keep repository, launcher, service and permission logic outside the design package.

## Add a tab

Choose a stable, untranslated key. Add the destination and matching branch in the same change. Use a rounded filled selected icon and a recognizable outline when available. Keep labels short enough for the floating bar at normal phone width.

```kotlin
// In App's listOf(...)
Destination("history", stringResource(R.string.history), Icons.Rounded.History),

// In App's RoutedShell content, inside when (key)
"history" -> HistoryPage(history, onOpen = openEntry)
```

The first destination is the root. Tabletka keeps the stable `journal` key for the Tabletka tab and its deep links. The pill selects peer sections, so leave one-off actions such as Create, Retry and Delete inside the current screen. Use `open` for a nested page and `navigateUp` to return to its parent. The shell previews that same parent during predictive Back. Use `rememberSaveable` for the small pieces of state that should survive a visit to a child page.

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

A long list needs lazy measurement. Use a full-screen composable directly in a shell branch, outside `Panels`. The shell applies side insets. Use `pageContentPadding()` for the gutters, safe top and `NavClearance` so content can scroll behind the status bar and gesture handle. For a list/detail product expose the same split policy from `PageScope` and place a list and detail in separate bounded panes so neither spans a hinge.

```kotlin
@Composable
fun Entries(entries: List<Entry>, open: (Entry) -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
            contentPadding = pageContentPadding(),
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

`SheetFrame` reserves the top safe area outside the sheet’s drag anchors. Material subtracts the sheet’s current offset from any top inset supplied through `contentWindowInsets`. That can repeatedly change an animated editor’s target height as it moves. Let an expanded editor fill the available height inside the frame.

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

## Check motion on a device or emulator

1. Drag across the pill, reverse direction mid-spring, then hold still. Selection should follow the targets from touch-down. Repeat with five tabs, large text and RTL. Each icon should retain its spoken name when labels disappear.
2. Scroll the Tabletka tab, open a session, open an entry, then go Back twice. The session and journal should each return to their previous position. Repeat with a rapid Back during entry. The outgoing page should ignore taps and disappear from accessibility traversal.
3. Fling the journal with the emblem visible. Its rotation should pause and resume from the same angle. Open Quick Log or filters to check that it pauses behind the sheet. Disable ambient motion and then try a system animator duration scale of zero.
4. Compare cold and repeat opens of a substance, the pharmacology table and receptor search. Use a system trace to check the main thread for database reads and long frames. JVM tests cover direction and width limits. Frame timing needs a running app.
5. Under **Tools → Substance library**, choose a class, scroll and open a substance. Swipe inward from either edge, hold halfway, reverse and release. The substance should stay open. Complete a swipe to reveal the same class at the same position. Back should then reveal the library, Tools and finally Tabletka. On the first tab Android owns Back.
6. In both themes, scroll the Tabletka title and a bright card behind the status icons. The icons should stay legible and the content should fade smoothly, with the title at full contrast when you return to the top. Repeat on Settings. Scroll a long list and a sheet behind the system gesture handle. Check that the same fade keeps the handle legible without a solid strip and that the final item can settle above the controls. Open the keyboard and check that no fade appears above it.
7. Tap a button, a chip, a switch and a row. Each completed action should give a single short key tap. A cancelled press or a disabled control should stay quiet. Repeat with app haptics off.
8. In Quick Log, type and delete characters rapidly. The field should stay in place as matches change. Select a result or combination. The keyboard should close and the editor should appear. Clear the amount and type `0.050`. The draft should retain those digits. Dismiss the sheet without saving.
9. Try **When → Exact date and time** with the clock and keyboard. Change the date, then cancel the outer dialog. The previous choice should remain selected. In a test profile, save a batch with an exact time and check that every entry has the same timestamp. Edit the time on one entry and check its amount and duration.
10. Open Quick Log with an empty journal. Only **Log dose** and the search field should appear, even with favorites or saved routines. In a test journal with repeat entries, check that **Recently logged** lists up to five distinct items, newest first. Type a routine name, clear it, then tap a recent item. The keyboard should close and the editor should show the last amount, unit and route with a fresh time and empty note. Check that the sheet stays still and that dismissing it leaves the journal unchanged.
11. In **Interaction checker**, select a match outside the default list, then toggle a second chip. The keyboard should close, the first choice should remain removable and the results should expand below the chips. In **Adherence calendar**, tap a few dates in succession, then change months. Check the outline and detail card agree and that outgoing buttons ignore taps.
12. In a disposable journal, create two sessions less than 24 hours apart. Give each a summary. Open the newer one, cancel **Combine with previous session**, then confirm it. Restart and check that all entries, both texts and the original times remain. Repeat with a span of exactly 24 hours and check that Combine is absent.
13. Long-press a dose, toggle another and cancel the delete confirmation. Back should clear selection and leave the session open. Delete the earliest dose and a middle dose, then delete one from its entry page. Check that both paths keep you in the session while doses remain. Delete the rest with **Select all doses** and confirm the return to the journal.
14. With a session active, check the **Active now** preview and tap its graph. Check that the same session and projected end appear in detail. Try a longer first dose, a later short one and an intake with a duration. Switch between **Effect** and **Amount in body**. Check an overnight note, tap each marker to reveal its time, then swipe vertically over the graph. Back should restore the journal view. **Log dose** inside the card should still open Quick Log.
15. Drag across a session graph and reverse direction without lifting. The guide, curve dots and estimates should move together. Check for one light tick per marker, silence between markers and silence with haptics off. Ordinary clock guides should stay quiet. Drag past each edge, release, switch modes and check that the same time stays selected. Repeat with larger text and use TalkBack to move between markers.
16. Scrub an overnight session with a second dose between half-hour marks. Check that the chart and **Modeled effect estimates** show the same time, including the day offset. Mood, focus, body and HR shift should follow the cursor before lifting. At session start look for **0 bpm**. Return to the same time from both directions and switch modes to verify the four readings match. Tap **×** to restore **Peaks**.
17. Open an **Effect** graph for two doses of one substance. Select each dose by time. Tap a phase symbol and its matching button, then drag near it from both directions. Check that the cursor snaps to its exact time with a single tick, the phase and estimates agree, and dragging away resumes free scrubbing. Check that **Amount in body** scrubs freely. Short phases show seconds. Look for **Aftereffects** only when the profile includes it within the projected range. Repeat at 200% text with the first icon on the left edge.
18. With overlapping sessions, check that only the row opened by **Active now** has the badge, dotted time guide and symbols for the latest active dose. Filter that row out and check that another row does not inherit them. Leave the journal open through an active session change, then repeat after returning from the background.
19. With at least five substances active, compare each home phase against the latest contributing dose in its own session. Check a transition within a minute and verify **Amount only** after the last phase ends while the amount remains active. Check the running row still has a time guide.
20. Add the **Active now** widget to a test launcher. Check the current phase and dotted time guide against the card in both chart modes. Tap the graph, refresh arrow and **+**. Resize, add an entry, switch profiles, then enable a passcode. The graph and names should disappear with the passcode and return only when it is disabled. Check the empty journal too.
21. On a fresh install, open **Settings → App updates** and verify **Automatic checks** is on. Turn it off and reopen the app to confirm the choice persists. **Restore defaults** should turn it back on, and **Undo** should turn it off again.
22. Test an offline check, a stable release with no APK, a canceled download and a retry. In an isolated test app, try a newer build signed with a different key. It should be rejected before the Android installer opens. Repeat with the matching key, grant permission, return and confirm the update, then verify the journal is intact.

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
