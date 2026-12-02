package ru.fhnb.iotkiosk.features

import org.junit.Assert.assertEquals
import org.junit.Test

class PanelInteractionTest {
    @Test fun panelSheetEndsAboveVisibleNavigationAndStartsBelowTheBackdrop() {
        val bounds = assistantBoundsPx(safeTop = 34, safeBottom = 1270, percent = 55)
        assertEquals(1270, bounds.bottom)
        assertEquals(590, bounds.top)
        assertEquals(680, bounds.height)
    }

    @Test fun hiddenNavigationAndLandscapeUseTheActualSafeBounds() {
        assertEquals(SheetBounds(600, 1334), assistantBoundsPx(0, 1334, 55))
        assertEquals(SheetBounds(340, 724), assistantBoundsPx(26, 724, 55))
        assertEquals(SheetBounds(24, 24), assistantBoundsPx(24, 6, 55))
    }

    @Test fun modalHeightUsesMeasuredViewportAtEveryDensity() {
        assertEquals(734, assistantHeightPx(1334, 55))
        assertEquals(367, assistantHeightPx(667, 55))
        assertEquals(396, assistantHeightPx(720, 55))
        assertEquals(0, assistantHeightPx(0, 55))
    }

    @Test fun invalidSettingsCannotExpandAModalToFullScreen() {
        assertEquals(900, assistantHeightPx(1000, 123))
        assertEquals(300, assistantHeightPx(1000, -5))
    }

    @Test fun rightEdgeGivesDirectionalFeedbackBeforeCommit() {
        assertEquals(.25f, swipeProgress(-10f, 0f, SwipeDirection.LEFT, 40), 0f)
        assertEquals(1f, swipeProgress(-70f, 3f, SwipeDirection.LEFT, 40), 0f)
        assertEquals(0f, swipeProgress(35f, 0f, SwipeDirection.LEFT, 40), 0f)
    }

    @Test fun scrollingParallelToAnEdgeKeepsTheBrowserGesture() {
        assertEquals(0f, swipeProgress(8f, 48f, SwipeDirection.RIGHT, 40), 0f)
        assertEquals(0f, swipeProgress(48f, -7f, SwipeDirection.UP, 40), 0f)
    }
}
