package xyz.draumaz.tabletka.design

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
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

private data class Page<T : Any>(val tab: String, val detail: DetailPage<T>?) {
    val depth get() = detail?.depth ?: 0
}

// The swipe seeks a linear timeline. Springs would finish most of their travel
// in the first few pixels and can overshoot when the user holds the gesture.
private const val BackMillis = 260
private fun <T> backTravel() = tween<T>(BackMillis, easing = LinearEasing)

private fun detailTransform(direction: Int, opening: Boolean, seeking: Boolean): ContentTransform {
    // One opaque page moves over its parent. The same geometry works in reverse
    // for Up, a completed Back swipe and a cancelled gesture.
    val easing = if (seeking) LinearEasing else FastOutSlowInEasing
    val travel = tween<IntOffset>(BackMillis, easing = easing)
    val dim = tween<Float>(BackMillis, easing = easing)
    return if (opening) {
        slideInHorizontally(travel) { direction * it } togetherWith
            (slideOutHorizontally(travel) { -direction * it / 8 } + fadeOut(dim, targetAlpha = 0.72f))
    } else {
        (slideInHorizontally(travel) { direction * it / 8 } + fadeIn(dim, initialAlpha = 0.72f)) togetherWith
            slideOutHorizontally(travel) { -direction * it }
    }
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
    detail: DetailPage<T>?,
    onPopDetail: () -> Unit = { onSelectTab(selectedTab) },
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
        val previous = Page(destination ?: active, detail?.parent)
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
            if (latest == origin && destination != null) {
                if (origin.detail != null) onPopDetail() else onSelectTab(previous.tab)
            }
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
    // Keep the list position and filters of covered pages. Release them only
    // when the user actually pops that visit, never during a cancelled preview.
    generateSequence(detail) { it.parent }.forEach { visit ->
        key(visit.stateKey) {
            DisposableEffect(states) { onDispose { states.removeState(visit.stateKey) } }
        }
    }
    val motion = MaterialTheme.motionScheme
    val surface = MaterialTheme.colorScheme.surface
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Surface(Modifier.fillMaxSize(), color = surface) {
        // Keep vertical insets inside each scroll range so content can pass under both bars.
        BoxWithConstraints(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .imePadding(),
        ) {
            val fold = currentFold(maxWidth.value, rtl)
            val split = splitFor(maxWidth.value, (maxHeight - topClearance).value, fold)
            val pages = remember(split) { PageScope(split) }
            // Capture both parts of the route so an outgoing tab never renders the new detail.
            transition.AnimatedContent(
                Modifier.fillMaxSize(),
                transitionSpec = {
                    // Give nested pages a consistent drawing order even across quick reversals.
                    val layer = targetState.depth * 2f + if (targetState.tab == home) 0f else 1f
                    val edge = swipeEdge
                    val sign = if (edge != null) {
                        if (edge == BackEventCompat.EDGE_RIGHT) 1 else -1
                    } else pageDirection(
                        from = destinations.indexOfFirst { it.key == initialState.tab },
                        to = destinations.indexOfFirst { it.key == targetState.tab },
                        fromDepth = initialState.depth,
                        toDepth = targetState.depth,
                        rtl = rtl,
                    )
                    val transform = if (edge != null || initialState.depth != targetState.depth) {
                        detailTransform(sign, opening = targetState.depth > initialState.depth, seeking = edge != null)
                    } else {
                        val enter = slideInHorizontally(motion.defaultSpatialSpec()) { sign * it / 10 } +
                            fadeIn(tween(170, delayMillis = 24, easing = LinearOutSlowInEasing)) +
                            scaleIn(motion.defaultSpatialSpec(), 0.98f)
                        val exit = slideOutHorizontally(motion.defaultSpatialSpec()) { -sign * it / 10 } +
                            fadeOut(tween(115))
                        enter togetherWith exit
                    }
                    transform.apply { targetContentZIndex = layer }.using(null)
                },
            ) { page ->
                Box(Modifier.fillMaxSize().background(surface).inactiveIf(page != target)) {
                    states.SaveableStateProvider(page.detail?.stateKey ?: page.tab) {
                        pages.content(page.tab, page.detail?.screen)
                    }
                }
            }

            // Keep both fades stationary across tab changes and predictive Back.
            SystemBarFade(bottom = false)
            SystemBarFade(bottom = true)

            // The overlay never enters AnimatedContent. Keep the bar and feedback in one pane.
            val lane = if (split != null && !split.stacked) split.first.dp else maxWidth
            Box(
                Modifier.align(Alignment.BottomStart).width(lane)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
                contentAlignment = Alignment.BottomCenter,
            ) {
                transition.AnimatedVisibility(
                    visible = { showNav && it.detail == null },
                    enter = if (transition.currentState.detail != null) {
                        fadeIn(tween(85, delayMillis = BackMillis - 85)) + slideInVertically(backTravel()) { it / 2 }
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
internal fun BoxScope.SystemBarFade(bottom: Boolean) {
    val density = LocalDensity.current
    val barHeightPx = if (bottom) {
        // The keyboard owns the gesture handle while it covers the bottom of the window.
        WindowInsets.navigationBars.exclude(WindowInsets.ime).getBottom(density)
    } else {
        WindowInsets.statusBars.getTop(density)
    }
    if (barHeightPx == 0) return

    // Stay within the page gutter. Some renderers leave a seam on odd-height gradients.
    val pixels = barHeightPx + with(density) { 12.dp.roundToPx() }
    val fadeHeightPx = pixels - pixels % 2

    val surface = MaterialTheme.colorScheme.surface
    val fade = remember(surface, bottom, fadeHeightPx) {
        Brush.verticalGradient(
            0f to surface.copy(alpha = 0.78f),
            0.40f to surface.copy(alpha = 0.74f),
            0.55f to surface.copy(alpha = 0.66f),
            0.80f to surface.copy(alpha = 0.14f),
            1f to surface.copy(alpha = 0f),
            startY = if (bottom) fadeHeightPx.toFloat() else 0f,
            endY = if (bottom) 0f else fadeHeightPx.toFloat(),
        )
    }
    Spacer(
        Modifier.align(if (bottom) Alignment.BottomCenter else Alignment.TopCenter)
            .fillMaxWidth().height(with(density) { fadeHeightPx.toDp() }).background(fade),
    )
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

private val topClearance
    @Composable get() = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()

@Composable
internal fun pageContentPadding(top: Dp = 16.dp) = PaddingValues(
    start = 18.dp, end = 18.dp, top = topClearance + top, bottom = NavClearance,
)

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
                // The hinge is measured from the safe top. Only this pane reaches the status bar.
                Pane(start, false, Modifier.height(split.first.dp + topClearance).fillMaxWidth(), body = first)
                Spacer(Modifier.height(split.gap.dp))
                Pane(end, true, Modifier.weight(1f).fillMaxWidth(), topInset = 0.dp, body = second)
            }
            else -> Row(Modifier.fillMaxSize()) {
                Pane(start, true, Modifier.width(split.first.dp).fillMaxHeight(), body = first)
                Spacer(Modifier.width(split.gap.dp))
                Pane(end, false, Modifier.weight(1f).fillMaxHeight(), body = second)
            }
        }
    }

    @Composable
    private fun Pane(
        scroll: ScrollState, underNav: Boolean, modifier: Modifier,
        topInset: Dp = topClearance,
        body: @Composable ColumnScope.() -> Unit,
    ) {
        CompositionLocalProvider(LocalScrolling provides scroll.isScrollInProgress) {
            Box(modifier.verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 18.dp)
                        .padding(top = topInset + 16.dp, bottom = if (underNav) NavClearance else 24.dp + bottomClearance),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    content = body,
                )
            }
        }
    }
}
