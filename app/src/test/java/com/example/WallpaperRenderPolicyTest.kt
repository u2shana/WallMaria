package com.example

import com.example.utils.WallpaperRenderPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperRenderPolicyTest {
    @Test
    fun staticWallpaperDoesNotContinueFrameLoop() {
        assertFalse(WallpaperRenderPolicy.shouldContinueFrameLoop(transitionActive = false))
    }

    @Test
    fun activeTransitionContinuesFrameLoop() {
        assertTrue(WallpaperRenderPolicy.shouldContinueFrameLoop(transitionActive = true))
    }
}
