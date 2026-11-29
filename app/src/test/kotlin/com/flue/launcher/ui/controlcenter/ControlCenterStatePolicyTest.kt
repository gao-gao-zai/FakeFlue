package com.flue.launcher.ui.controlcenter

import com.flue.launcher.ui.navigation.resolveOverlaySettleOpen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlCenterStatePolicyTest {
    @Test
    fun `fast upward flick closes the control center but slow drags only scroll`() {
        assertTrue(isControlCenterFlickDismiss(-3f))
        assertTrue(isControlCenterFlickDismiss(-CONTROL_CENTER_FLICK_DISMISS_VELOCITY))
        assertFalse(isControlCenterFlickDismiss(-2f))
        assertFalse(isControlCenterFlickDismiss(-0.5f))
        assertFalse(isControlCenterFlickDismiss(3f))
        assertFalse(isControlCenterFlickDismiss(Float.NaN))
        assertFalse(isControlCenterFlickDismiss(Float.NEGATIVE_INFINITY))
    }

    @Test
    fun `a flick that qualifies is also settled as closed by the overlay host`() {
        assertFalse(
            resolveOverlaySettleOpen(
                progress = 1f,
                velocity = -CONTROL_CENTER_FLICK_DISMISS_VELOCITY,
                currentlyOpen = true,
                cancelled = false,
            ),
        )
    }

    @Test
    fun `disabling vertical scrolling clears the stale header offset`() {
        assertEquals(0f, controlCenterHeaderScrollOffset(false, 84), 0f)
        assertEquals(84f, controlCenterHeaderScrollOffset(true, 84), 0f)
    }

    @Test
    fun `music and notification placement stays stable across swap matrix`() {
        assertEquals(
            ControlCenterCardPlacement(
                musicInControlCenter = true,
                musicOnSideScreen = false,
                notificationInControlCenter = false,
                notificationOnSideScreen = true,
            ),
            controlCenterCardPlacement(showMusic = true, showNotifications = true, swapped = false),
        )
        assertEquals(
            ControlCenterCardPlacement(
                musicInControlCenter = false,
                musicOnSideScreen = true,
                notificationInControlCenter = true,
                notificationOnSideScreen = false,
            ),
            controlCenterCardPlacement(showMusic = true, showNotifications = true, swapped = true),
        )
        assertEquals(
            ControlCenterCardPlacement(
                musicInControlCenter = false,
                musicOnSideScreen = true,
                notificationInControlCenter = false,
                notificationOnSideScreen = false,
            ),
            controlCenterCardPlacement(showMusic = true, showNotifications = false, swapped = true),
        )
    }
}
