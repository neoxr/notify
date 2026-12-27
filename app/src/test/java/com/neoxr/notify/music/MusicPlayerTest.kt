package com.neoxr.notify.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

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
        assertTrue("Chipmunk" !in names)
        assertTrue("Male" !in names)
        assertTrue("Female" !in names)
        assertTrue("Car Cabin" !in names)
        assertTrue(soundEffectPresets.all { it.speed in 0.5f..2.0f && it.pitch in 0.5f..2.0f })
    }

    @Test
    fun embeddedArtHeaderDetectionMatchesContainers() {
        fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        fun synchsafe(v: Int) = byteArrayOf(
            ((v ushr 21) and 0x7F).toByte(),
            ((v ushr 14) and 0x7F).toByte(),
            ((v ushr 7) and 0x7F).toByte(),
            (v and 0x7F).toByte()
        )
        fun id3v23(vararg frames: Pair<String, ByteArray>): ByteArray {
            val body = ByteArrayOutputStream()
            for ((id, payload) in frames) {
                body.write(id.toByteArray(Charsets.US_ASCII))
                body.write(be32(payload.size))
                body.write(byteArrayOf(0, 0))
                body.write(payload)
            }
            val bytes = body.toByteArray()
            return "ID3".toByteArray(Charsets.US_ASCII) + byteArrayOf(3, 0, 0) + synchsafe(bytes.size) + bytes
        }
        assertFalse(hasEmbeddedArtHeader(ByteArrayInputStream(id3v23("TIT2" to "Song".toByteArray()))))
        assertTrue(hasEmbeddedArtHeader(ByteArrayInputStream(id3v23("TIT2" to "Song".toByteArray(), "APIC" to byteArrayOf(0, 1, 2, 3)))))

        val flacNoArt = "fLaC".toByteArray() + byteArrayOf(0x80.toByte(), 0, 0, 4, 1, 2, 3, 4)
        val flacWithArt = "fLaC".toByteArray() + byteArrayOf(0x00, 0, 0, 2, 1, 2, 0x86.toByte(), 0, 0, 3, 9, 8, 7)
        assertFalse(hasEmbeddedArtHeader(ByteArrayInputStream(flacNoArt)))
        assertTrue(hasEmbeddedArtHeader(ByteArrayInputStream(flacWithArt)))

        assertFalse(hasEmbeddedArtHeader(ByteArrayInputStream("OggS\u0000\u0002TITLE=Track".toByteArray())))
        assertTrue(hasEmbeddedArtHeader(ByteArrayInputStream("OggS\u0000\u0002METADATA_BLOCK_PICTURE=AAAA".toByteArray())))

        fun mp4Box(type: String, payload: ByteArray): ByteArray =
            be32(8 + payload.size) + type.toByteArray(Charsets.US_ASCII) + payload
        val ftyp = mp4Box("ftyp", "M4A ".toByteArray())
        val moovNoArt = mp4Box("moov", mp4Box("udta", mp4Box("meta", byteArrayOf(0, 0, 0, 0) + mp4Box("ilst", mp4Box("©nam", byteArrayOf(1, 2))))))
        val moovWithArt = mp4Box("moov", mp4Box("udta", mp4Box("meta", byteArrayOf(0, 0, 0, 0) + mp4Box("ilst", mp4Box("covr", byteArrayOf(1, 2, 3))))))
        assertFalse(hasEmbeddedArtHeader(ByteArrayInputStream(ftyp + moovNoArt)))
        assertTrue(hasEmbeddedArtHeader(ByteArrayInputStream(ftyp + moovWithArt)))

        assertFalse(hasEmbeddedArtHeader(ByteArrayInputStream("RIFF\u0024\u0000\u0000\u0000WAVEfmt ".toByteArray())))
    }

    @Test
    fun mp3TagBuilderWritesValidId3v23AndPreservesAudioRange() {
        val withArt = Mp3TagEditor.buildId3v23Tag(
            Mp3TagData(
                title = "Lagu Uji",
                artist = "Artis",
                album = "Album",
                genre = "Pop",
                year = "2026",
                trackNumber = "3",
                coverArtBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()),
                coverArtMime = "image/jpeg"
            )
        )
        assertTrue(hasEmbeddedArtHeader(ByteArrayInputStream(withArt)))

        val withoutArt = Mp3TagEditor.buildId3v23Tag(
            Mp3TagData(title = "Tanpa Cover", artist = "Artis", coverArtBytes = null)
        )
        assertFalse(hasEmbeddedArtHeader(ByteArrayInputStream(withoutArt)))

        val tmp = java.io.File.createTempFile("mp3_range_", ".mp3")
        try {
            val fakeAudio = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00.toByte(), 1, 2, 3, 4)
            tmp.writeBytes(withArt + fakeAudio)
            val (start, end) = Mp3TagEditor.findAudioRange(tmp)
            assertEquals(withArt.size.toLong(), start)
            assertEquals((withArt.size + fakeAudio.size).toLong(), end)
        } finally {
            tmp.delete()
        }
    }
}
