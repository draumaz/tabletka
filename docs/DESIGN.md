# draumaz m3e · design contract

Use this file when designing a screen or reviewing a diff. For implementation examples read [Recipes](RECIPES.md). All Kotlin paths below are relative to `app/src/main/java/xyz/draumaz/tabletka/`.

## What should survive a rebrand

1. **The floating navigation pill.** It stays centered above the gesture area, wraps its contents, and expands the selected icon into a labeled primary capsule. Preserve drag selection, weight, spring, space below, shadow or glass, and semantics.
2. **Wide, thick, round Google Sans Flex.** It carries through every hierarchy level, including buttons, switches' text, tab labels, sheets and empty states. A default Material headline in bold still loses the distinctive width and terminals.
3. **One job at a glance.** Give the main state one unmistakable silhouette and the most useful verb. Place supporting status and controls below. Keep a utility usable without an introductory tour.
4. **Related rows read as one object.** Broad outside radii, small inside radii, a sliver of page color between rows. Use tonal separation and spacing. Reserve elevation for surfaces visibly floating above others.
5. **Feedback follows intent.** Selection moves where the finger goes. Changing a value updates its visual immediately. A success state earns a small pop. Decorative movement can stop completely.

Product choices include the name, glyph, palette, hero contents, tab count and order, and which setup steps exist. The sample smile and the three pastels are replaceable. Keep the type and pill when changing them.

## Screen anatomy

| Element | Default | Source |
| --- | --- | --- |
| Canvas | Edge to edge, `surface` and `onSurface`, safe drawing insets once | `MainActivity.kt`, `design/Shell.kt` |
| Page | 560 dp maximum **including** 18 dp gutters each side, 16 dp above, 14 dp rhythm | `PageScope.Panels` |
| First line | Left/start aligned `displaySmallEmphasized`, 36 → 32 → 28 sp before wrapping, optional 48 dp round action | `PageTitle` |
| Hero | 40 dp radius, 20 dp inset, 144 dp art, 12 dp rhythm, 58 dp minimum action | `Hero` |
| Section | 10 dp start inset, 10 dp extra space above, emphasized title, heading semantics | `SectionTitle` |
| Row group | 30 dp outer, 8 dp inner, 3 dp gaps, no strokes | `Group`, `groupShape` |
| Row | 16 dp padding, 14 dp between parts, 46 dp badge, 24 dp glyph, weighted text. Large type moves text under the controls on narrow rows | `OptionRow`, `BadgeIcon` |
| General shape scale | 10 / 14 / 20 / 28 / 32 dp, from extra small through extra large | `design/Theme.kt` |
| End of scroll | 108 dp above the safe bottom for a lane with navigation, 24 dp elsewhere | `NavClearance` |
| Transient detail | Fully expanded sheet, scrollable body, 20 dp sides, 32 dp bottom | `DetailSheet` |

A page can start with a real chart, an active session, the current artwork, or a compact set of controls. Choose whichever lets someone answer “what is happening and what can I do?” in one look. A dense collection can go straight to the list. Avoid filling every section with another hero.

**Copy.** Use sentence case and a concrete verb. “Connect watch”, “Copy address”, “Try again”. Let the subtitle describe the consequence or current value. Omit it when it repeats the title. Give a failed step an action the user can take. A pending check stays pending until it resolves or times out. Collapse finished setup into a status row that can reopen.

## Type is part of the component API

Use `DraumazTheme` once. Get text styles from `MaterialTheme.typography`. `design/Typography.kt` maps all 15 regular and 15 emphasized roles to local variable instances of `res/font/google_sans_flex.ttf`. The font and OFL travel together.

| Roles | wdth | ROND | opsz | Nominal weight | Actual wght |
| --- | ---: | ---: | ---: | --- | --- |
| Display | 118 | 100 | 120 | 700 / 800 | 820 / 920 |
| Headline | 125 | 100 | 32 | 700 / 800 | 800 / 900 |
| Title large | 125 | 100 | 32 | 600 / 700 | 700 / 800 |
| Other titles and labels | 125 | 100 | 16 | 600 / 700 | 700 / 800 |
| Body | 125 | 100 | 16 | 400 / 500 | 500 / 600 |

The pair in each cell is normal / emphasized. Display tracking is −0.7 sp. Material supplies the size and line height. Each family exposes weights 100 through 900 at steps of 100. Its internal boost is applied once when constructing the variable instance. Editing `fontWeight` changes the lookup weight. Adding the boost again in a screen will overshoot.

- Use display for the page name and one primary number or status. Use headline for sheet titles. Use `titleMediumEmphasized` for row titles and `bodyMedium` with `onSurfaceVariant` for explanation.
- Preserve line height and allow wrap. Use `heightIn(min = …)` for controls. A growing status should push the next row down. Test a multi-word app name and translated text.
- Use `fontFeatureSettings = "tnum"` for ticking counters. Reserve width for the largest value. Monospace is for literal commands and similar data.
- Width comes from the font axis. Scaling a text layer horizontally breaks measurement. Loading a remote font introduces a fallback frame. Neither is needed here.
- Test names and prose in the target scripts. Fallback glyphs may have different widths. Keep text in resources and use bidirectional layout and locale-aware number formatting.

## The floating bar in detail

The host owns navigation state, insets and snackbars. Let lists scroll behind the gesture handle and apply bottom insets to the overlay and the end of the scroll range. `FloatingNav` owns the shape, selection, target measurement and feedback. Read both `design/Shell.kt` and `design/FloatingNav.kt` before changing either.

| Token | Value |
| --- | --- |
| Outer stadium | 64 dp high, 32 dp ends, 8 dp horizontal insets |
| Lift | 20 dp from the safe bottom. Allow 12 dp each side |
| Tab | 48 dp high, 24 dp icon, 12 dp horizontal padding when collapsed |
| Selected | 18 dp each side, icon, 8 dp gap, one `labelLargeEmphasized`, primary / onPrimary |
| Neighbors | 6 dp apart, `onSurfaceVariant` glyph on transparent fill |
| Solid | `surfaceContainer` by day, `surfaceContainerHigh` at night, 14 dp shadow at 25% black |
| Frosted | SDK 37.2+ recording canvas, 24 dp backdrop blur, 50% tonal tint, no shadow |
| Feedback | 0.88 pressed scale, spring release, tap on click, segment tick on drag crossing |

**Layout budget.** For N destinations the collapsed bar needs 16 + 48N + 6(N − 1) dp. Add 20 dp plus the widest measured label. If the complete label cannot fit, keep every icon and its spoken name. In the rare case where even those cannot fit, allow horizontal scrolling. Prefer three or four short destinations. Two work for a utility. Five is the ceiling here. Do not shrink touch targets to gain a fifth label.

**Behavior.** Use stable, unique keys independent of label translation. The first key is Home. Taps select, a horizontal drag uses the tab positions at touch-down so the spring cannot move the targets under your finger, and Back from another top-level tab returns to Home. Back at Home belongs to the system. A modal or deeper route gets first refusal. Never put the bar inside the tab transition or scrolling container. Keep content visible behind it while scrolling, then give the last item room to settle above it.

**Glass.** `design/Glass.kt` guards the full platform version before calling the backdrop API. A software canvas receives solid fill. A foreground blur would blur the glyphs. A translucent overlay without a blurred background would let text show through. Use an opaque sheet in its own window. Keep the Kestrel MIT notice in the APK.

## Color and surface roles

| Fill | Content | Use |
| --- | --- | --- |
| surface | onSurface | Canvas, reading |
| surfaceContainer | onSurface / onSurfaceVariant | Grouped controls, secondary copy |
| primary | onPrimary | Selected tab, decisive button |
| primaryContainer | onPrimaryContainer | Hero and its art. Reverse these for the hero button |
| secondaryContainer, tertiaryContainer | Matching on…Container | Supporting badges, differentiated values |
| errorContainer | onErrorContainer | Actionable failures |

The built-in palettes rotate three complete accents. Each has a strong day color, pastel and dark ink. `Lilac` uses #6840AD / #CEB7FF / #281447. `Mint` uses #006B58 / #80EBD3 / #003C32. `Peach` uses #994221 / #FFC59E / #4C1D0C. At night the bright container is intentional and reading surfaces go dark. Wallpaper uses Android dynamic roles on API 31+, with Lilac as the older-device fallback. These are template choices. A product may choose its own default.

When changing accents, update their foregrounds, pressed and selected states, launcher background and launch surfaces as appropriate. Check body text at ≥4.5∶1, meaningful graphical boundaries at ≥3∶1, and distinguish state with words or icons as well as color. `ThemeTest` covers core fixed pairs. Check actual wallpaper colors on device. Body text over photos needs a stable backing.

## Motion, semantics and adaptive layout

- Keep `MaterialExpressiveTheme` and `MotionScheme.expressive()`. For a moving edge use a spatial spec. For opacity or color use an effects spec. Direction follows tab order and mirrors in RTL. The shell moves by a tenth of the width.
- The tab press uses a 0.6 / 800 spring, width uses 0.65 / 400 and color uses 1 / 1600 (damping ratio / stiffness). The hero pops from 0.84 to 1 at 0.38 / 320. Leave big overshoot to small objects.
- Spin the silhouette, keep the glyph readable. Read the angle in `graphicsLayer`. Stop requesting frames while scrolling, when ambient motion is off or when the system duration scale is zero. Pass `running = false` when the hero is obscured.
- One row, one action, one announcement. A switch row owns `toggleable` and `Role.Switch`. The child switch has a null callback. Give an icon-only action a name and decorative icons a null description. Provide a visible equivalent for gestures.
- Keep a minimum 48 dp target. Test 200% text, a small window, both themes, keyboard and TalkBack traversal. Check the label, value, enabled state and selected state, especially after rotation.
- At 840 × 480 dp of usable space, the two panels sit side by side. A reported fold can split earlier. Reserve at least 32 dp or the hinge width. Horizontal folds stack. If space is insufficient, fall back to one scroll. The bar sits in the start pane on wide layouts and the lower pane when stacked. A product with an asymmetric hinge should test both orientations.
- Keep state above `Panels`. A size change can move a section between parents. For a long collection use a lazy layout with `pageContentPadding()` so the vertical system insets scroll with the content. Never place an unbounded vertical lazy list inside a vertically scrolling panel.

## Review a screenshot in this order

1. Cover the page name. Is the main task still obvious?
2. Check the silhouette. Is there a clear hero or focused list, generous outside curves and tight group seams?
3. Check the lettering inside quiet elements as well as the title. Have any labels fallen back to default type?
4. Check the bottom. Is the capsule floating, compact and centered, with the selected name visible at ordinary size? Can the last action clear it?
5. Change font scale and switch to dark mode. Check every row and state again. Then test movement, Back, persistence, contrast and accessibility on the running app.
