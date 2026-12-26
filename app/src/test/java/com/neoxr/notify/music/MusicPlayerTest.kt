package com.neoxr.notify.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicPlayerTest {
    private fun track(
        id: String,
        title: String,
        artist: String,
        duration: Int,
        dateAdded: Long
    ) = MusicTrack(
        id = id,
        uriString = "content://media/external/audio/media/$id",
        title = title,
        artist = artist,
        album = "Album",
        duration = duration,
        dateAdded = dateAdded
    )

    private val sample = listOf(
        track("1", "Unsayable", "Brambles", 172_000, 100L),
        track("2", "To Speak Of Solitude", "Brambles", 261_000, 300L),
        track("3", "Salt Photographs", "Ambient", 414_000, 200L)
    )

    @Test
    fun sortByTitleAscendingAndDescending() {
        val asc = filterAndSortTracks(sample, SortBy.TITLE, sortAsc = true, favoritesOnly = false, favorites = emptySet(), query = "")
        assertEquals(listOf("3", "2", "1"), asc.map { it.id })

        val desc = filterAndSortTracks(sample, SortBy.TITLE, sortAsc = false, favoritesOnly = false, favorites = emptySet(), query = "")
        assertEquals(listOf("1", "2", "3"), desc.map { it.id })
    }

    @Test
    fun sortByDurationAndDateAdded() {
        val byDur = filterAndSortTracks(sample, SortBy.DURATION, sortAsc = true, favoritesOnly = false, favorites = emptySet(), query = "")
        assertEquals(listOf("1", "2", "3"), byDur.map { it.id })

        val byDateDesc = filterAndSortTracks(sample, SortBy.DATE_ADDED, sortAsc = false, favoritesOnly = false, favorites = emptySet(), query = "")
        assertEquals(listOf("2", "3", "1"), byDateDesc.map { it.id })
    }

    @Test
    fun filterFavoritesAndSearchQuery() {
        val favs = filterAndSortTracks(sample, SortBy.TITLE, sortAsc = true, favoritesOnly = true, favorites = setOf("1", "3"), query = "")
        assertEquals(listOf("3", "1"), favs.map { it.id })

        val search = filterAndSortTracks(sample, SortBy.TITLE, sortAsc = true, favoritesOnly = false, favorites = emptySet(), query = "brambles")
        assertEquals(listOf("2", "1"), search.map { it.id })
    }

    @Test
    fun waveformAndEqPresetsAreValid() {
        val wave = trackWaveform("1", bars = 52)
        assertEquals(52, wave.size)
        assertTrue(wave.all { it in 0.1f..1.0f })

        val bands = defaultEqBands()
        assertEquals(5, bands.size)
        val bassWeights = presetBandWeights("Bass Boost")
        assertEquals(5, bassWeights.size)
        assertTrue(bassWeights[0] > bassWeights[2])
    }

    @Test
    fun soundEffectPresetsAndFxDefaultsAreValid() {
        val fx = MusicFxState()
        assertEquals(1.0f, fx.speed, 0.001f)
        assertEquals(1.0f, fx.pitch, 0.001f)
        assertEquals("Normal", fx.soundEffect)

        val names = soundEffectPresets.map { it.name }.toSet()
        assertTrue("Normal" in names)
        assertTrue("Nightcore" in names)
        assertTrue("Slowed" in names)
        assertTrue("Cave" in names)
        assertTrue("Chipmunk" in names)
        assertTrue("Male" !in names)
        assertTrue("Female" !in names)
        assertTrue("Car Cabin" !in names)
        assertTrue(soundEffectPresets.all { it.speed in 0.5f..2.0f && it.pitch in 0.5f..2.0f })
    }
}
