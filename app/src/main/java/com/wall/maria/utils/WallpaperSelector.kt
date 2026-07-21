package com.wall.maria.utils

import com.wall.maria.data.WallpaperConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.util.Locale
import kotlin.random.Random

data class WallpaperCandidate(
    val uri: String,
    val name: String,
    val lastModified: Long
)

data class WallpaperSelection(
    val candidate: WallpaperCandidate,
    val shufflePlayedUris: String
)

object WallpaperSelector {
    private val uriListAdapter = Moshi.Builder().build().adapter<List<String>>(
        Types.newParameterizedType(List::class.java, String::class.java)
    )

    fun selectNext(
        candidates: List<WallpaperCandidate>,
        config: WallpaperConfig,
        random: Random = Random.Default
    ): WallpaperSelection? {
        val uniqueCandidates = candidates.distinctBy { it.uri }
        if (uniqueCandidates.isEmpty()) return null

        return if (config.changeOrder == WallpaperConfig.ORDER_SHUFFLE) {
            selectShuffled(uniqueCandidates, config.shufflePlayedUris, random)
        } else {
            selectOrdered(uniqueCandidates, config)
        }
    }

    fun markAsPlayed(serializedUris: String, uri: String): String {
        val played = parsePlayedUris(serializedUris).toMutableSet()
        played += uri
        return uriListAdapter.toJson(played.toList())
    }

    private fun selectShuffled(
        candidates: List<WallpaperCandidate>,
        serializedPlayedUris: String,
        random: Random
    ): WallpaperSelection {
        val currentUris = candidates.mapTo(mutableSetOf()) { it.uri }
        var playedUris = parsePlayedUris(serializedPlayedUris).filterTo(linkedSetOf()) {
            it in currentUris
        }
        var remaining = candidates.filterNot { it.uri in playedUris }

        if (remaining.isEmpty()) {
            playedUris = linkedSetOf()
            remaining = candidates
        }

        val selected = remaining[random.nextInt(remaining.size)]
        playedUris += selected.uri
        return WallpaperSelection(selected, uriListAdapter.toJson(playedUris.toList()))
    }

    private fun selectOrdered(
        candidates: List<WallpaperCandidate>,
        config: WallpaperConfig
    ): WallpaperSelection {
        val byName = compareBy<WallpaperCandidate> {
            it.name.lowercase(Locale.getDefault())
        }.thenBy { it.name }.thenBy { it.uri }
        val byModified = compareBy<WallpaperCandidate> { it.lastModified }
            .thenBy { it.name.lowercase(Locale.getDefault()) }
            .thenBy { it.name }
            .thenBy { it.uri }

        val sorted = when (config.changeOrder) {
            WallpaperConfig.ORDER_NAME_DESC -> candidates.sortedWith(byName.reversed())
            WallpaperConfig.ORDER_MODIFIED_ASC -> candidates.sortedWith(byModified)
            WallpaperConfig.ORDER_MODIFIED_DESC -> candidates.sortedWith(byModified.reversed())
            else -> candidates.sortedWith(byName)
        }

        val currentIndex = sorted.indexOfFirst { it.uri == config.lastAppliedWallpaperUri }
        val nextIndex = if (currentIndex < 0) 0 else (currentIndex + 1) % sorted.size
        return WallpaperSelection(sorted[nextIndex], config.shufflePlayedUris)
    }

    private fun parsePlayedUris(serializedUris: String): List<String> {
        return runCatching { uriListAdapter.fromJson(serializedUris).orEmpty() }
            .getOrDefault(emptyList())
    }
}
