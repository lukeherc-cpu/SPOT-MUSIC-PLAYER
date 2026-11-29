package com.gamut.core.player

import java.io.IOException

/** Bounded requests let providers serve the track in chunks while preserving existing cache spans. */
internal fun cacheAudioRanges(
    length: Long,
    cachedLength: (position: Long, length: Long) -> Long,
    cacheRange: (position: Long, length: Long) -> Unit,
) {
    var position = 0L
    while (position < length) {
        val remaining = length - position
        val span = cachedLength(position, remaining)
        if (span > 0) {
            position += span
        } else {
            val requestLength = minOf(remaining, -span, AUDIO_RANGE_BYTES)
            if (requestLength <= 0) throw IOException("Invalid audio cache span")
            cacheRange(position, requestLength)
            if (cachedLength(position, remaining) <= 0) throw IOException("Audio range is incomplete")
        }
    }
}

private const val AUDIO_RANGE_BYTES = 1L shl 20
