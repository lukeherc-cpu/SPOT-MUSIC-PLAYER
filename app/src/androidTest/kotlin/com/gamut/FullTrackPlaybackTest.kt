package com.gamut

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gamut.core.model.PlaybackState
import com.gamut.core.model.Track
import com.gamut.core.player.Media3MusicPlayer
import com.gamut.core.player.PlaybackSettings
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FullTrackPlaybackTest {
    @Test fun startsAfterEveryRangeIsCached() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val isolatedCache = File(context.cacheDir, "playback-test-$id").apply { mkdirs() }
        val isolatedContext = object : ContextWrapper(context) {
            override fun getCacheDir(): File = isolatedCache
        }
        val player = Media3MusicPlayer(isolatedContext, PlaybackSettings(context))
        val audioBytes = 2 shl 20
        val wav = ByteArray(44 + audioBytes).also { bytes ->
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray()).putInt(audioBytes + 36).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(audioBytes)
        }
        val served = ConcurrentLinkedQueue<IntRange>()
        val range = Regex("bytes=(\\d+)-(\\d+)")
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val match = request.getHeader("Range")?.let(range::matchEntire)
                        ?: return MockResponse().setResponseCode(403)
                    val start = match.groupValues[1].toInt()
                    val limit = if (start == 0) 8191 else start + (1 shl 20) - 1
                    val end = minOf(match.groupValues[2].toInt(), limit, wav.lastIndex)
                    if (start > end) return MockResponse().setResponseCode(416)
                    served.add(start..end)
                    return MockResponse().setResponseCode(206)
                        .setHeader("Content-Type", "audio/wav")
                        .setHeader("Content-Range", "bytes $start-$end/${wav.size}")
                        .setBody(Buffer().write(wav, start, end - start + 1))
                }
            }
            val url = server.url("/fixture.wav?id=$id&itag=1&clen=${wav.size}").toString()
            val track = Track(id, title = "Range playback fixture", artist = "Cadence", durationMs = audioBytes / 16L)
            ActivityScenario.launch(MainActivity::class.java).use {
                try {
                    withContext(Dispatchers.Main) { player.play(track, url) }
                    val state = withTimeout(20_000) {
                        player.playbackState.first { state ->
                            state is PlaybackState.Error || state is PlaybackState.Playing && state.track.isrc == id
                        }
                    }
                    assertTrue("Playback failed: $state", state is PlaybackState.Playing)
                    assertEquals(wav.size, served.sumOf { it.last - it.first + 1 })
                    assertEquals(wav.lastIndex, served.last().last)
                    assertEquals(served.size, server.requestCount)
                } finally {
                    withContext(Dispatchers.Main) { player.pause() }
                }
            }
        }
    }
}
