package xyz.draumaz.tabletka.design

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.*
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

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
    RoutedShell<Unit>(destinations, selectedTab, onSelectTab, messages, detail = null,
        showNav = showNav, handleBackToHome = handleBackToHome) { key, _ -> content(key) }
}

private data class Page<T>(val tab: String, val detail: T?)

// The swipe seeks a linear timeline. Springs would finish most of their travel
// in the first few pixels and can overshoot when the user holds the gesture.
private const val BackMillis = 220
private fun <T> backTravel() = tween<T>(BackMillis, easing = LinearEasing)

private fun backTransform(edge: Int): ContentTransform {
    val direction = if (edge == BackEventCompat.EDGE_RIGHT) -1 else 1
    val reveal = fadeIn(tween(160, delayMillis = 60, easing = LinearEasing)) +
        scaleIn(backTravel(), 0.97f)
    val leave = fadeOut(tween(170, easing = LinearEasing)) +
        scaleOut(backTravel(), 0.93f) +
        slideOutHorizontally(backTravel()) { direction * it / 10 }
    return reveal togetherWith leave
}

// An exiting page stays composed for its animation, but its actions are no longer current.
internal fun Modifier.inactiveIf(exiting: Boolean) = if (!exiting) this else
    clearAndSetSemantics {}.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

@Composable
internal fun <T : Any> RoutedShell(
    destinations: List<Destination<String>>,
    selectedTab: String,
    onSelectTab: (String) -> Unit,
    messages: SnackbarHostState,
    detail: T?,
    showNav: Boolean = true,
    handleBackToHome: Boolean = detail == null,
    content: @Composable PageScope.(String, T?) -> Unit,
) {
    val home = destinations.first().key
    val active = selectedTab.takeIf { key -> destinations.any { it.key == key } } ?: home
    val target = Page(active, detail)
    val latest by rememberUpdatedState(target)
    val state = remember { SeekableTransitionState(target) }
    val transition = rememberTransition(state, label = "navigation")
    var swipeEdge by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    var restore by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(target) {
        restore?.cancel()
        // After a committed swipe this continues from the current fraction.
        state.animateTo(target)
        swipeEdge = null
    }
    val destination = backDestination(active, home, detail != null, handleBackToHome)
    PredictiveBackHandler(enabled = destination != null) { events ->
        val origin = target
        val previous = Page<T>(destination ?: active, null)
        var seeking = false
        val durationScale = coroutineContext[MotionDurationScale]
        try {
            events.collect { event ->
                if (latest != origin || (durationScale?.scaleFactor ?: 1f) <= 0f) return@collect
                if (!seeking) {
                    restore?.cancel()
                    if (state.currentState != origin) state.snapTo(origin)
                    swipeEdge = event.swipeEdge
                    seeking = true
                }
                state.seekTo(event.progress.coerceIn(0f, 1f), previous)
            }
            // Hardware Back can commit without any progress events.
            if (latest == origin && destination != null) onSelectTab(previous.tab)
        } catch (cancelled: CancellationException) {
            if (seeking && latest == origin) {
                restore = scope.launch {
                    state.animateTo(origin, tween(160))
                    swipeEdge = null
                }
            }
            throw cancelled
        }
    }
    val states = rememberSaveableStateHolder()
    val motion = MaterialTheme.motionScheme
    val surface = MaterialTheme.colorScheme.surface
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Surface(Modifier.fillMaxSize(), color = surface) {
        // Scroll behind the system gesture handle. Only fixed controls and the end
        // of the scroll range need bottom clearance.
        BoxWithConstraints(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                .imePadding(),
        ) {
            val fold = currentFold(maxWidth.value, rtl)
            val split = splitFor(maxWidth.value, maxHeight.value, fold)
            val pages = remember(split) { PageScope(split) }
            // Capture both parts of the route so an outgoing tab never renders the new detail.
            transition.AnimatedContent(
                Modifier.fillMaxSize(),
                transitionSpec = {
                    swipeEdge?.let { return@AnimatedContent backTransform(it).using(null) }
                    val sign = pageDirection(
                        from = destinations.indexOfFirst { it.key == initialState.tab },
                        to = destinations.indexOfFirst { it.key == targetState.tab },
                        fromDetail = initialState.detail != null,
                        toDetail = targetState.detail != null,
                        rtl = rtl,
                    )
                    val enter = slideInHorizontally(motion.defaultSpatialSpec()) { sign * it / 10 } +
                        fadeIn(motion.defaultEffectsSpec()) +
                        scaleIn(motion.defaultSpatialSpec(), if (targetState.detail != null) 0.94f else 0.98f)
                    val exit = slideOutHorizontally(motion.defaultSpatialSpec()) { -sign * it / 10 } +
                        fadeOut(motion.fastEffectsSpec())
                    (enter togetherWith exit).using(null)
                },
            ) { page ->
                Box(Modifier.fillMaxSize().inactiveIf(page != target)) {
                    if (page.detail == null) {
                        states.SaveableStateProvider(page.tab) { pages.content(page.tab, null) }
                    } else {
                        pages.content(page.tab, page.detail)
                    }
                }
            }

            // The overlay never enters AnimatedContent. Keep the bar and feedback in one pane.
            val lane = if (split != null && !split.stacked) split.first.dp else maxWidth
            Box(
                Modifier.align(Alignment.BottomStart).width(lane)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
                contentAlignment = Alignment.BottomCenter,
            ) {
                transition.AnimatedVisibility(
                    visible = { showNav && it.detail == null },
                    enter = if (swipeEdge != null) {
                        fadeIn(backTravel()) + slideInVertically(backTravel()) { it / 2 }
                    } else {
                        fadeIn(motion.defaultEffectsSpec()) +
                            slideInVertically(motion.defaultSpatialSpec()) { it / 2 }
                    },
                    exit = fadeOut(motion.fastEffectsSpec()) +
                        slideOutVertically(motion.fastSpatialSpec()) { it / 2 },
                ) {
                    FloatingNav(destinations, active, onSelectTab,
                        Modifier.inactiveIf(!showNav || detail != null)
                            .padding(horizontal = 12.dp).padding(bottom = NavLift))
                }
                SnackbarHost(
                    messages,
                    Modifier.padding(bottom = if (showNav && detail == null) NavHeight + NavLift + 8.dp else 16.dp),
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

val NavClearance
    @Composable get() = NavHeight + NavLift + 24.dp + bottomClearance

private val bottomClearance
    @Composable get() = WindowInsets.safeDrawing.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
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
                        .padding(top = 16.dp, bottom = if (underNav) NavClearance else 24.dp + bottomClearance),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    content = body,
                )
            }
        }
    }
}
