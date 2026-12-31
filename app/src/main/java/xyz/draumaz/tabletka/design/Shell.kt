package xyz.draumaz.tabletka.design

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

/** Supply stable keys, in visual order. The first item is the Back destination. */
@Composable
fun DraumazShell(
    destinations: List<Destination<String>>,
    messages: SnackbarHostState,
    content: @Composable PageScope.(String) -> Unit,
) {
    val home = destinations.first().key
    var tab by rememberSaveable { mutableStateOf(home) }
    val active = tab.takeIf { key -> destinations.any { it.key == key } } ?: home
    DraumazShell(
        destinations = destinations,
        selectedTab = active,
        onSelectTab = { tab = it },
        messages = messages,
        showNav = true,
        content = content,
    )
}

/** Hoisted overload allowing deep navigation, Back routing, and lock overlays outside the pill. */
@Composable
fun DraumazShell(
    destinations: List<Destination<String>>,
    selectedTab: String,
    onSelectTab: (String) -> Unit,
    messages: SnackbarHostState,
    showNav: Boolean = true,
    handleBackToHome: Boolean = true,
    content: @Composable PageScope.(String) -> Unit,
) {
    val home = destinations.first().key
    val active = selectedTab.takeIf { key -> destinations.any { it.key == key } } ?: home
    BackHandler(handleBackToHome && active != home) { onSelectTab(home) }
    val states = rememberSaveableStateHolder()
    val motion = MaterialTheme.motionScheme
    val surface = MaterialTheme.colorScheme.surface
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Surface(Modifier.fillMaxSize(), color = surface) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val fold = currentFold(maxWidth.value, rtl)
            val split = splitFor(maxWidth.value, maxHeight.value, fold)
            val pages = remember(split) { PageScope(split) }
            AnimatedContent(
                active, Modifier.fillMaxSize(),
                transitionSpec = {
                    val forward = destinations.indexOfFirst { it.key == targetState } >
                        destinations.indexOfFirst { it.key == initialState }
                    val sign = if (forward != rtl) 1 else -1
                    (slideInHorizontally(motion.defaultSpatialSpec()) { sign * it / 10 } +
                        fadeIn(motion.defaultEffectsSpec())) togetherWith
                        (slideOutHorizontally(motion.defaultSpatialSpec()) { -sign * it / 10 } +
                            fadeOut(motion.fastEffectsSpec()))
                },
                label = "tab",
            ) { key ->
                states.SaveableStateProvider(key) { pages.content(key) }
            }

            // The overlay never enters AnimatedContent. Keep the bar and feedback in one pane.
            val lane = if (split != null && !split.stacked) split.first.dp else maxWidth
            Box(Modifier.align(Alignment.BottomStart).width(lane), contentAlignment = Alignment.BottomCenter) {
                if (showNav) {
                    Box(Modifier.fillMaxWidth().height(124.dp).background(Brush.verticalGradient(
                        listOf(surface.copy(alpha = 0f), surface.copy(alpha = 0.94f)))))
                    FloatingNav(destinations, active, onSelectTab,
                        Modifier.padding(horizontal = 12.dp).padding(bottom = NavLift))
                }
                SnackbarHost(
                    messages,
                    Modifier.padding(bottom = if (showNav) NavHeight + NavLift + 8.dp else 16.dp),
                )
            }
        }
    }
}

@Composable
private fun currentFold(width: Float, rtl: Boolean): Fold? {
    val activity = LocalActivity.current ?: return null
    val flow = remember(activity) { WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity) }
    val layout by flow.collectAsStateWithLifecycle(initialValue = null)
    val fold = layout?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull() ?: return null
    val bounds = fold.bounds
    val safe = WindowInsets.safeDrawing
    val direction = LocalLayoutDirection.current
    return with(LocalDensity.current) {
        if (fold.orientation == FoldingFeature.Orientation.HORIZONTAL) {
            val top = safe.getTop(this)
            Fold((bounds.top - top) / density, (bounds.bottom - top) / density, true)
        } else {
            val left = safe.getLeft(this, direction)
            val from = (bounds.left - left) / density
            val to = (bounds.right - left) / density
            if (rtl) Fold(width - to, width - from, false) else Fold(from, to, false)
        }
    }
}

val NavClearance = NavHeight + NavLift + 24.dp
val LocalScrolling = compositionLocalOf { false }

/** Small pages stack their two sections on a phone. Keep business state above the slots. */
class PageScope internal constructor(private val split: Split?) {
    @Composable
    fun Panels(first: @Composable ColumnScope.() -> Unit, second: @Composable ColumnScope.() -> Unit) {
        val start = rememberScrollState()
        val end = rememberScrollState()
        when {
            split == null -> Pane(start, true, Modifier.fillMaxSize()) {
                first()
                second()
            }
            split.stacked -> Column(Modifier.fillMaxSize()) {
                Pane(start, false, Modifier.height(split.first.dp).fillMaxWidth(), first)
                Spacer(Modifier.height(split.gap.dp))
                Pane(end, true, Modifier.weight(1f).fillMaxWidth(), second)
            }
            else -> Row(Modifier.fillMaxSize()) {
                Pane(start, true, Modifier.width(split.first.dp).fillMaxHeight(), first)
                Spacer(Modifier.width(split.gap.dp))
                Pane(end, false, Modifier.weight(1f).fillMaxHeight(), second)
            }
        }
    }

    @Composable
    private fun Pane(
        scroll: ScrollState, underNav: Boolean, modifier: Modifier,
        body: @Composable ColumnScope.() -> Unit,
    ) {
        CompositionLocalProvider(LocalScrolling provides scroll.isScrollInProgress) {
            Box(modifier.verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 18.dp)
                        .padding(top = 16.dp, bottom = if (underNav) NavClearance else 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    content = body,
                )
            }
        }
    }
}
