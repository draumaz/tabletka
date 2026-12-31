package xyz.draumaz.tabletka.design

import org.junit.Assert.*
import org.junit.Test

class LayoutPolicyTest {
    @Test fun wideAndTallWindowsSplit() {
        assertNull(splitFor(839f, 900f))
        assertNull(splitFor(960f, 479f))
        assertEquals(Split(420f, 0f, false), splitFor(840f, 480f))
    }

    @Test fun verticalCreaseGetsBreathingRoomEvenOnNarrowFoldables() {
        assertEquals(Split(324f, 32f, false), splitFor(700f, 820f, Fold(340f, 340f, false)))
    }

    @Test fun hingeWidthIsRespected() {
        assertEquals(Split(350f, 70f, false), splitFor(900f, 700f, Fold(350f, 420f, false)))
    }

    @Test fun tabletopUsesTheRealSplit() {
        assertEquals(Split(304f, 32f, true), splitFor(700f, 600f, Fold(320f, 320f, true)))
    }

    @Test fun avoidUnusablePanes() {
        assertNull(splitFor(740f, 600f, Fold(250f, 250f, false)))
        assertNull(splitFor(720f, 500f, Fold(300f, 300f, true)))
    }

    @Test fun pageTravelMirrorsTabOrderAndDetailDepth() {
        for (rtl in listOf(false, true)) {
            val forward = if (rtl) -1 else 1
            assertEquals(forward, pageDirection(0, 3, false, false, rtl))
            assertEquals(-forward, pageDirection(3, 0, false, false, rtl))
            assertEquals(forward, pageDirection(2, 2, false, true, rtl))
            assertEquals(forward, pageDirection(2, 2, true, true, rtl))
            assertEquals(-forward, pageDirection(2, 2, true, false, rtl))
        }
    }

    @Test fun interruptedSpringsLeaveRoomForEveryTab() {
        for (count in 2..5) {
            val collapsed = 48 * count + 6 * (count - 1)
            for (space in 0..100) {
                var available = collapsed + space
                repeat(count) { i ->
                    val following = count - i - 1
                    val extra = tabExtraWidth(available, 48, 6, following, 80, if (i == 0) 0.4f else 1.08f)
                    assertTrue(extra >= 0)
                    available -= 48 + extra
                    if (following > 0) available -= 6
                    assertTrue(available >= 0)
                }
            }
        }
        assertEquals(0, tabExtraWidth(160, 48, 6, 0, 80, -0.07f))
        assertEquals(40, tabExtraWidth(160, 48, 6, 0, 80, 0.5f))
        assertEquals(80, tabExtraWidth(160, 48, 6, 0, 80, 1f))
        assertEquals(86, tabExtraWidth(160, 48, 6, 0, 80, 1.08f))
    }

    @Test fun predictiveBackPreviewsTheSameDestinationAsCommit() {
        assertEquals("tools", backDestination("tools", "journal", hasDetail = true, handleHome = false))
        assertEquals("journal", backDestination("journal", "journal", hasDetail = true, handleHome = true))
        assertEquals("journal", backDestination("tools", "journal", hasDetail = false, handleHome = true))
        assertNull(backDestination("journal", "journal", hasDetail = false, handleHome = true))
        assertNull(backDestination("tools", "journal", hasDetail = false, handleHome = false))
    }
}
