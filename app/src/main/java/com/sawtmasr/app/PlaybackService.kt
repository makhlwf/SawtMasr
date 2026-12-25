package com.sawtmasr.app

import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File

/**
 * Media3 playback: ExoPlayer + MediaSessionService.
 * Gives background playback, lock-screen / notification / headset controls,
 * audio-focus handling and becoming-noisy (headphones unplugged) pause.
 * The activity preloads each story's audio chunk (first two chunks right
 * after generation, then always two ahead during playback) and hands the
 * cached files here as a gapless playlist; custom session commands let the
 * notification's next/previous buttons ask the activity for adjacent chunks.
 */
class PlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var session: MediaSession? = null

    companion object {
        const val CMD_NEXT_CHUNK = "com.sawtmasr.NEXT_CHUNK"
        const val CMD_PREV_CHUNK = "com.sawtmasr.PREV_CHUNK"
        /** Set by MainActivity while alive; invoked from notification custom commands. */
        @Volatile var onChunkCommand: ((Boolean) -> Unit)? = null
    }

    override fun onCreate() {
        super.onCreate()
        // Service may start without MainActivity having set the UI language.
        UiLang.current = UiLang.resolve(Settings(this).uiLanguage)
        val exo = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player = exo
        session = MediaSession.Builder(this, exo)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession, controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult {
                    val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                        .buildUpon()
                        .add(SessionCommand(CMD_NEXT_CHUNK, Bundle.EMPTY))
                        .add(SessionCommand(CMD_PREV_CHUNK, Bundle.EMPTY))
                        .build()
                    val buttons = listOf(
                        CommandButton.Builder(CommandButton.ICON_PREVIOUS)
                            .setDisplayName(tr("الخبر اللي قبله", "Previous story"))
                            .setSessionCommand(SessionCommand(CMD_PREV_CHUNK, Bundle.EMPTY))
                            .build(),
                        CommandButton.Builder(CommandButton.ICON_NEXT)
                            .setDisplayName(tr("الخبر اللي بعده", "Next story"))
                            .setSessionCommand(SessionCommand(CMD_NEXT_CHUNK, Bundle.EMPTY))
                            .build()
                    )
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                        .setAvailableSessionCommands(commands)
                        .setCustomLayout(buttons)
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession, controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand, args: Bundle
                ): ListenableFuture<SessionResult> {
                    when (customCommand.customAction) {
                        CMD_NEXT_CHUNK -> onChunkCommand?.invoke(true)
                        CMD_PREV_CHUNK -> onChunkCommand?.invoke(false)
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .build()
        // MediaStyle notification with play/pause + custom next/previous buttons.
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(2002)
                .setChannelId("playback")
                .setChannelName(R.string.playback_channel_name)
                .build()
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null; player = null
        super.onDestroy()
    }
}

/** Builds a MediaItem for one cached briefing chunk file. */
fun chunkMediaItem(file: File, chunk: Chunk, index: Int = -1): MediaItem =
    MediaItem.Builder()
        .setUri(android.net.Uri.fromFile(file))
        .setMediaId(if (index >= 0) index.toString() else file.name)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(chunk.title)
                .setArtist(chunk.source.ifBlank { tr("صوت الأخبار", "Sawt Al-Akhbar") })
                .setAlbumTitle(tr("نشرة صوت الأخبار", "Sawt Al-Akhbar briefing"))
                .build()
        )
        .build()
