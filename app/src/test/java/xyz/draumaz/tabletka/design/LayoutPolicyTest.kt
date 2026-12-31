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
}
