package com.wall.maria

import com.wall.maria.utils.WallpaperTransitionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperTransitionPolicyTest {
    @Test
    fun transitionUsesBlackBetweenTwoFiveHundredMillisecondHalves() {
        val start = WallpaperTransitionPolicy.frameAt(0L)
        assertEquals(255, start.outgoingAlpha)
        assertEquals(0, start.incomingAlpha)

        val fadingOut = WallpaperTransitionPolicy.frameAt(250L)
        assertTrue(fadingOut.outgoingAlpha in 127..128)
        assertEquals(0, fadingOut.incomingAlpha)

        val middle = WallpaperTransitionPolicy.frameAt(500L)
        assertEquals(0, middle.outgoingAlpha)
        assertEquals(0, middle.incomingAlpha)

        val fadingIn = WallpaperTransitionPolicy.frameAt(750L)
        assertEquals(0, fadingIn.outgoingAlpha)
        assertTrue(fadingIn.incomingAlpha in 127..128)

        val end = WallpaperTransitionPolicy.frameAt(1_000L)
        assertEquals(0, end.outgoingAlpha)
        assertEquals(255, end.incomingAlpha)
        assertTrue(end.finished)
    }
}
