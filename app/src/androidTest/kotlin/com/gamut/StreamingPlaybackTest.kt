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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StreamingPlaybackTest {
    @Test fun startsWhileDownloadingAndClearsLoadingWhenSkipping(): Unit = runBlocking {
        val player = isolatedPlayer()
        val slow = Track("slow", title = "Slow stream", artist = "Cadence", durationMs = 60_000)
        val next = slow.copy(isrc = "next", title = "Next stream")
        val wav = fixture()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    return if (request.path == "/slow.wav") {
                        audio(wav).throttleBody(24 * 1024L, 1, TimeUnit.SECONDS)
                    } else audio(wav)
                }
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                try {
                    withContext(Dispatchers.Main) {
                        player.setSourceResolver { track, _, _ -> server.url("/${track.isrc}.wav").toString() }
                        player.setQueue(listOf(slow, next), 0)
                        player.skipTo(0)
                    }
                    withTimeout(8_000) {
                        player.playbackState.first { it is PlaybackState.Playing && it.track.isrc == slow.isrc }
                    }
                    delay(2_500) // Let the player preload the next queue entry.
                    withContext(Dispatchers.Main) { player.skipNext() }
                    withTimeout(8_000) {
                        player.playbackState.first { it is PlaybackState.Playing && it.track.isrc == next.isrc }
                        player.awaitingAudio.first { !it }
                        player.loadingTrack.first { !it }
                    }
                } finally {
                    withContext(Dispatchers.Main) { player.pause() }
                }
            }
        }
    }

    @Test fun resumesAtTheSamePositionWhenTheConnectionStalls(): Unit = runBlocking {
        val player = isolatedPlayer()
        val track = Track("stalled", title = "Stalled stream", artist = "Cadence", durationMs = 60_000)
        val wav = fixture()
        val refreshes = AtomicInteger()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val start = request.getHeader("Range")?.substringAfter("bytes=")?.substringBefore('-')?.toIntOrNull() ?: 0
                    if (start >= wav.size) return MockResponse().setResponseCode(416)
                    val response = audio(wav, start)
                    return when {
                        request.path != "/stalled.wav" -> response
                        start == 0 -> response.throttleBody(32 * 1024L, 14, TimeUnit.SECONDS)
                        else -> MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                    }
                }
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                try {
                    withContext(Dispatchers.Main) {
                        player.setSourceResolver { _, refresh, _ ->
                            if (refresh) refreshes.incrementAndGet()
                            server.url(if (refresh) "/recovered.wav" else "/stalled.wav").toString()
                        }
                        player.setQueue(listOf(track), 0)
                        player.skipTo(0)
                    }
                    withTimeout(8_000) {
                        player.playbackState.first { it is PlaybackState.Playing && it.positionMs >= 1_000 }
                    }
                    val playback = withTimeout(28_000) {
                        player.playbackState.first {
                            it is PlaybackState.Playing && refreshes.get() != 0 && it.positionMs >= 2_000
                        }
                    } as PlaybackState.Playing
                    assertTrue(playback.positionMs >= 2_000)
                } finally {
                    withContext(Dispatchers.Main) { player.pause() }
                }
            }
        }
    }

    private fun isolatedPlayer(): Media3MusicPlayer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cache = File(context.cacheDir, "playback-test-${UUID.randomUUID()}").apply { mkdirs() }
        val isolatedContext = object : ContextWrapper(context) {
            override fun getCacheDir(): File = cache
        }
        return Media3MusicPlayer(isolatedContext, PlaybackSettings(context))
    }

    private fun fixture(): ByteArray {
        val audioBytes = 60 * 16_000
        return ByteArray(44 + audioBytes).also { bytes ->
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray()).putInt(audioBytes + 36).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(audioBytes)
        }
    }

    private fun audio(wav: ByteArray, start: Int = 0): MockResponse =
        MockResponse().setResponseCode(if (start == 0) 200 else 206)
            .setHeader("Content-Type", "audio/wav")
            .apply { if (start > 0) setHeader("Content-Range", "bytes $start-${wav.lastIndex}/${wav.size}") }
            .setBody(Buffer().write(wav, start, wav.size - start))
}
