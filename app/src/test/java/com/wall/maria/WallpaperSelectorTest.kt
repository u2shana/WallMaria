package com.wall.maria

import com.wall.maria.data.WallpaperConfig
import com.wall.maria.utils.WallpaperCandidate
import com.wall.maria.utils.WallpaperSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WallpaperSelectorTest {
    private val files = listOf(
        WallpaperCandidate("uri-a", "zeta.jpg", 30L),
        WallpaperCandidate("uri-b", "alpha.jpg", 10L),
        WallpaperCandidate("uri-c", "middle.jpg", 20L)
    )

    @Test
    fun shuffleDoesNotRepeatUntilTheRoundIsComplete() {
        var config = WallpaperConfig()
        val random = Random(42)
        val selected = buildList {
            repeat(files.size) {
                val result = WallpaperSelector.selectNext(files, config, random)!!
                add(result.candidate.uri)
                config = config.copy(shufflePlayedUris = result.shufflePlayedUris)
            }
        }

        assertEquals(files.size, selected.toSet().size)
        val next = WallpaperSelector.selectNext(files, config, random)!!
        assertTrue(next.candidate.uri in selected)
    }

    @Test
    fun orderedModesAdvanceFromTheCurrentWallpaper() {
        val config = WallpaperConfig(
            changeOrder = WallpaperConfig.ORDER_NAME_ASC,
            lastAppliedWallpaperUri = "uri-b"
        )
        assertEquals("uri-c", WallpaperSelector.selectNext(files, config)!!.candidate.uri)

        val modifiedDesc = config.copy(
            changeOrder = WallpaperConfig.ORDER_MODIFIED_DESC,
            lastAppliedWallpaperUri = "uri-a"
        )
        assertEquals("uri-c", WallpaperSelector.selectNext(files, modifiedDesc)!!.candidate.uri)
    }

    @Test
    fun newFilesAreEligibleDuringAnExistingShuffleRound() {
        val config = WallpaperConfig(shufflePlayedUris = "[\"uri-a\"]")
        val expanded = files + WallpaperCandidate("uri-new", "new.jpg", 40L)
        val result = WallpaperSelector.selectNext(expanded, config, Random(1))!!
        assertNotEquals("uri-a", result.candidate.uri)
        assertTrue(result.candidate.uri in setOf("uri-b", "uri-c", "uri-new"))
    }
}
