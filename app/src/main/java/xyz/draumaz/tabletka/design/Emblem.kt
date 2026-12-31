package xyz.draumaz.tabletka.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest

/** Defer angle reads to a graphics layer. Scroll, zero duration scale and user opt-out cost no idle frames. */
@Composable
private fun rememberTurn(running: Boolean): State<Float> {
    val degrees = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val scale = coroutineContext[MotionDurationScale]
        snapshotFlow { scale?.scaleFactor ?: 1f }.collectLatest { factor ->
            if (factor <= 0f) return@collectLatest
            var last = withFrameNanos { it }
            var speed = 0f
            while (true) {
                withFrameNanos { now ->
                    val seconds = (now - last).coerceAtMost(100_000_000L) / 1_000_000_000f
                    // Ease back into the turn after a fling, without catching up on paused time.
                    val dt = seconds / factor
                    speed += (9f - speed) * (1f - kotlin.math.exp(-dt * 6f))
                    degrees.floatValue = (degrees.floatValue + speed * dt) % 360f
                    last = now
                }
            }
        }
    }
    return degrees
}

/** Rotate the scallop, never the glyph. Pass a state key to replay the spring after a change. */
@Composable
fun Emblem(
    stateKey: Any, modifier: Modifier = Modifier, running: Boolean = true,
    glyph: @Composable () -> Unit,
) {
    val scrolling = LocalScrolling.current
    val angle = rememberTurn(running && LocalAmbientMotion.current && !scrolling)
    val pop = remember { Animatable(1f) }
    val cookie = MaterialShapes.Cookie9Sided.toShape()
    LaunchedEffect(stateKey) {
        if (!running || scrolling || (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) <= 0f) {
            pop.snapTo(1f)
            return@LaunchedEffect
        }
        pop.snapTo(0.84f)
        pop.animateTo(1f, spring(0.38f, 320f))
    }
    Box(modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = angle.value }
            .background(LocalContentColor.current, cookie))
        glyph()
    }
}

@Composable
fun TabletkaArt(stateKey: Any, running: Boolean = true) {
    val cutout = MaterialTheme.colorScheme.primaryContainer
    Box(Modifier.fillMaxSize().widthIn(max = 340.dp), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.AutoAwesome, null, Modifier.offset(x = (-102).dp, y = (-30).dp).size(36.dp))
        Icon(Icons.Rounded.Star, null, Modifier.offset(x = 102.dp, y = 34.dp).size(26.dp)
            .graphicsLayer { rotationZ = 16f })
        Emblem(stateKey, Modifier.size(144.dp), running) {
            Canvas(Modifier.size(80.dp).graphicsLayer { rotationZ = -35f }) {
                val w = size.width
                val h = size.height
                val pillH = h * 0.44f
                val pillW = w * 0.88f
                val top = (h - pillH) / 2f
                val left = (w - pillW) / 2f
                val radius = pillH / 2f
                drawRoundRect(
                    color = cutout,
                    topLeft = Offset(left, top),
                    size = Size(pillW, pillH),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                    style = Stroke(width = w * 0.11f),
                )
                drawLine(
                    color = cutout,
                    start = Offset(w / 2f, top + w * 0.04f),
                    end = Offset(w / 2f, top + pillH - w * 0.04f),
                    strokeWidth = w * 0.09f,
                    cap = StrokeCap.Round,
                )
                // Subtle filled dot on one half to evoke active/scored tablet
                drawCircle(
                    color = cutout,
                    radius = w * 0.06f,
                    center = Offset(left + pillW * 0.28f, h / 2f),
                )
            }
        }
    }
}
