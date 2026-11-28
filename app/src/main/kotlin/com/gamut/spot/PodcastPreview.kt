package com.gamut.spot

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.gamut.core.model.Track
import com.gamut.podcasts.PodcastEpisode
import com.gamut.podcasts.SubtitleCue
import com.gamut.speech.PodcastSubtitles
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(UnstableApi::class)
@Composable
internal fun PodcastPreview(
    episode: PodcastEpisode,
    track: Track,
    enabled: Boolean,
    dockHeight: Dp,
    musicPlaying: Boolean,
    vm: SpotViewModel,
) {
    val context = LocalContext.current
    val rootView = LocalView.current.rootView
    val dockPixels = with(LocalDensity.current) { dockHeight.toPx() }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var visible by remember(track.isrc) { mutableStateOf(false) }
    var requested by remember(track.isrc) { mutableStateOf(true) }
    val active = visible && enabled && requested && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    var player by remember(track.isrc) { mutableStateOf<ExoPlayer?>(null) }
    var muted by remember(track.isrc) { mutableStateOf(true) }
    var hasVideo by remember(track.isrc) { mutableStateOf(false) }
    var embeddedCaptions by remember(track.isrc) { mutableStateOf(false) }
    var ready by remember(track.isrc) { mutableStateOf(false) }

    DisposableEffect(active, episode.audioUrl, episode.videoUrl) {
        if (!active) return@DisposableEffect onDispose {}
        val preview = ExoPlayer.Builder(context).build()
        var usingVideo = episode.videoUrl != null
        var triedAudio = false
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                hasVideo = tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
                embeddedCaptions = tracks.isTypeSelected(C.TRACK_TYPE_TEXT)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                ready = playbackState == Player.STATE_READY
                if (playbackState == Player.STATE_ENDED) requested = false
            }

            override fun onPlayerError(error: PlaybackException) {
                if (usingVideo && !triedAudio && episode.videoUrl != episode.audioUrl) {
                    usingVideo = false
                    triedAudio = true
                    preview.setMediaItem(MediaItem.fromUri(episode.audioUrl))
                    preview.prepare()
                } else {
                    requested = false
                }
            }
        }
        preview.addListener(listener)
        preview.trackSelectionParameters = preview.trackSelectionParameters.buildUpon()
            .setPreferredTextLanguage(context.resources.configuration.locales[0].language)
            .setSelectUndeterminedTextLanguage(true)
            .build()
        preview.volume = 0f
        preview.setMediaItem(MediaItem.fromUri(episode.videoUrl ?: episode.audioUrl))
        preview.prepare()
        preview.play()
        player = preview
        onDispose {
            muted = true
            player = null
            ready = false
            hasVideo = false
            embeddedCaptions = false
            preview.removeListener(listener)
            preview.release()
        }
    }

    LaunchedEffect(musicPlaying) {
        if (musicPlaying && !muted) {
            muted = true
            player?.volume = 0f
        }
    }

    var caption by remember(track.isrc) { mutableStateOf("") }
    LaunchedEffect(player, ready, embeddedCaptions) {
        caption = ""
        val preview = player ?: return@LaunchedEffect
        if (!ready || embeddedCaptions) return@LaunchedEffect
        val transcript = try {
            vm.previewTranscript(track)?.takeIf { it.timed }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val generated = mutableMapOf<Long, List<SubtitleCue>>()
        val window = PodcastSubtitles.WINDOW
        if (transcript == null) launch {
            while (isActive) {
                val start = preview.currentPosition / window * window
                generated.keys.removeAll { it < start - window }
                for (offset in listOf(start, start + window)) {
                    if (offset !in generated && (preview.duration <= 0 || offset < preview.duration)) {
                        generated[offset] = vm.podcastSubtitles.previewCues(track, offset)
                    }
                }
                delay(750)
            }
        }
        while (isActive) {
            val at = preview.currentPosition
            val cues = transcript?.cues ?: generated[at / window * window].orEmpty()
            caption = cues.lastOrNull { it.startMs <= at && at < it.endMs }?.text.orEmpty()
            delay(200)
        }
    }

    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clipToBounds().onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInWindow()
        val location = IntArray(2).also(rootView::getLocationInWindow)
        val bottom = location[1] + rootView.height - dockPixels
        val visibleHeight = minOf(bounds.bottom, bottom) - maxOf(bounds.top, location[1].toFloat())
        visible = coordinates.size.height > 0 && visibleHeight >= coordinates.size.height * .6f
    }) {
        SArt(track.albumArtUrl, Modifier.fillMaxSize())
        val preview = player
        if (preview != null) {
            AndroidView(
                factory = { PlayerView(it).apply { useController = false; setShutterBackgroundColor(android.graphics.Color.TRANSPARENT) } },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    view.player = preview
                    view.videoSurfaceView?.visibility = if (hasVideo) android.view.View.VISIBLE else android.view.View.INVISIBLE
                },
                onRelease = { it.player = null },
            )
        }
        if (active && caption.isNotBlank() && !embeddedCaptions) {
            Text(
                caption, color = Color.White, style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 60.dp, bottom = 12.dp)
                    .background(Color.Black.copy(alpha = .85f)).padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (active && preview != null) IconButton(
                onClick = {
                    if (muted) vm.player.pause()
                    muted = !muted
                    preview.volume = if (muted) 0f else 1f
                },
                modifier = Modifier.background(Color.Black.copy(alpha = .7f), CircleShape),
            ) {
                Icon(
                    if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    if (muted) "Unmute episode preview" else "Mute episode preview", tint = Color.White,
                )
            }
            IconButton(
                onClick = { requested = !requested },
                enabled = enabled,
                modifier = Modifier.background(Color.Black.copy(alpha = .7f), CircleShape),
            ) {
                Icon(if (active) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (active) "Stop episode preview" else "Play episode preview", tint = Color.White)
            }
        }
    }
}
