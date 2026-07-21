package com.wall.maria

import com.wall.maria.data.WallpaperConfig
import com.wall.maria.utils.WallpaperHelper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WallpaperHelperTest {
    @Test
    fun centerCropFillsTheTarget() {
        val rect = WallpaperHelper.destinationRect(
            sourceWidth = 1600,
            sourceHeight = 900,
            targetWidth = 1080,
            targetHeight = 2400,
            fitMode = WallpaperConfig.FIT_CENTER_CROP
        )
        assertEquals(-1593.33f, rect.left, 0.5f)
        assertEquals(0f, rect.top, 0.5f)
        assertEquals(2673.33f, rect.right, 0.5f)
        assertEquals(2400f, rect.bottom, 0.5f)
    }

    @Test
    fun insideKeepsTheWholeImageCentered() {
        val rect = WallpaperHelper.destinationRect(
            sourceWidth = 1600,
            sourceHeight = 900,
            targetWidth = 1080,
            targetHeight = 2400,
            fitMode = WallpaperConfig.FIT_INSIDE
        )
        assertEquals(0f, rect.left, 0.5f)
        assertEquals(896.25f, rect.top, 0.5f)
        assertEquals(1080f, rect.right, 0.5f)
        assertEquals(1503.75f, rect.bottom, 0.5f)
    }
}
