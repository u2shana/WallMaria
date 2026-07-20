package com.example

import com.example.utils.WallpaperRenderPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperRenderPolicyTest {
    @Test
    fun onlyLongFrameGapsAreTreatedAsDisplayWake() {
        assertFalse(WallpaperRenderPolicy.resumedAfterPause(0L, 2_000_000_000L))
        assertFalse(
            WallpaperRenderPolicy.resumedAfterPause(
                1_000_000_000L,
                1_500_000_000L
            )
        )
        assertTrue(
            WallpaperRenderPolicy.resumedAfterPause(
                1_000_000_000L,
                2_000_000_000L
            )
        )
    }
}
