package xyz.draumaz.tabletka.widget

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.data.deeplink.DeepLinkCodec
import xyz.draumaz.tabletka.data.deeplink.DeepLinkTarget
import xyz.draumaz.tabletka.domain.DosePhase
import xyz.draumaz.tabletka.engine.PhaseWindow

class WidgetLayoutTest {
    @Test fun widgetDestinationsDontNeedAPersistedSessionOrProfile() {
        assertEquals(DeepLinkTarget.ActiveNow, DeepLinkCodec.parse("tabletka://active"))
        assertEquals(DeepLinkTarget.Tab("journal"), DeepLinkCodec.parse("tabletka://journal"))
        assertTrue(DeepLinkCodec.parse("tabletka://quicklog") is DeepLinkTarget.QuickLog)
    }

    @Test fun refreshAtTheNextPhaseOrInFiveMinutesAndStopWhenIdle() {
        val now = 10_000_000L
        val past = PhaseWindow(DosePhase.ONSET, now - 10_000, now)
        val soon = PhaseWindow(DosePhase.PEAK, now, now + 85_000)
        val late = PhaseWindow(DosePhase.OFFSET, now, now + 900_000)
        assertEquals(now + 85_000, nextWidgetRefresh(now, listOf(past, late, soon), true, true))
        assertEquals(now + 300_000, nextWidgetRefresh(now, listOf(past, late), true, false))
        assertEquals(now + 300_000, nextWidgetRefresh(now, emptyList(), true, false))
        assertEquals(now + 60_000, nextWidgetRefresh(now, emptyList(), false, true))
        assertNull(nextWidgetRefresh(now, emptyList(), false, false))
    }

    @Test fun compactAndLargeTextLayoutsPrioritizeTheGraphAndNames() {
        val card = WidgetLayout(340, 230, 2, 1f)
        assertEquals(2, card.rows)
        assertTrue(card.showAmounts && card.showTime && card.showNotice)
        assertTrue(card.graphHeight >= 52)
        assertEquals(0, card.more)
        val narrow = WidgetLayout(180, 180, 4, 1.5f)
        assertFalse(narrow.showAmounts || narrow.showTime)
        assertTrue(narrow.rows >= 1 && narrow.more > 0)
        assertEquals(4, narrow.rows + narrow.more)
        assertFalse(WidgetLayout(340, 260, 1, 1.5f).showAmounts)
        assertTrue(WidgetLayout(0, 0, 0, 1f).graphHeight > 0)
    }
}
