package com.gamut.core.player

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioCacheRangesTest {
    @Test fun requestsBoundedRangesAndResumesShortResponses() {
        val chunk = 1L shl 20
        val total = 2 * chunk + 123
        var contiguous = 200L
        val requests = mutableListOf<Pair<Long, Long>>()

        cacheAudioRanges(total, { position, length ->
            if (position < contiguous) contiguous - position else -length
        }) { position, length ->
            assertEquals(contiguous, position)
            requests += position to length
            contiguous += if (requests.size == 1) 400 else length
        }

        assertEquals(total, contiguous)
        assertEquals(listOf(200L to chunk, 600L to chunk, (chunk + 600) to (chunk - 477)), requests)
    }

    @Test fun rejectsAResponseThatDoesNotFillTheRequestedHole() {
        assertThrows(IOException::class.java) {
            cacheAudioRanges(1_000, { _, length -> -length }) { _, _ -> }
        }
    }
}
