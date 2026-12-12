// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.MoreExecutors
import io.github.joyelliot.zivplayer.platform.playback.PlaybackRequestMetadata
import io.github.joyelliot.zivplayer.platform.playback.PlaybackRequestSequencer
import io.github.joyelliot.zivplayer.platform.playback.PlaybackStartContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val COMMAND_WAIT_TIMEOUT_MS = 20_000L

@Composable
internal fun PendingPlaybackRequestEffect(
    controller: MediaController?,
    pendingPlayback: PendingMediaPlayback?,
    homeVideoRequest: () -> Long?,
    isPlaybackPending: (Long) -> Boolean,
    onPlaybackConsumed: (Long) -> Unit,
    onPlaybackFailed: (Long) -> Unit,
) {
    LaunchedEffect(controller, pendingPlayback?.requestId) {
        val activeController = controller ?: return@LaunchedEffect
        val request = pendingPlayback ?: return@LaunchedEffect
        if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
        val document = request.document
        val mediaItems = request.documents.map { queuedDocument ->
            val metadata = MediaMetadata.Builder().apply {
                setExtras(
                    Bundle().apply {
                        putString(PlaybackRequestMetadata.TOKEN_EXTRA, request.dispatchToken)
                        putLong(PlaybackRequestMetadata.SEQUENCE_EXTRA, request.requestId)
                    },
                )
                queuedDocument.metadata.title?.let(::setTitle)
                queuedDocument.metadata.artist?.let(::setArtist)
                queuedDocument.metadata.album?.let(::setAlbumTitle)
                queuedDocument.metadata.artworkLocator?.let { setArtworkUri(it.toUri()) }
            }.build()
            MediaItem.Builder().setMediaId(queuedDocument.mediaId.value).setUri(queuedDocument.sourceUri.toUri())
                .apply { queuedDocument.mimeType?.let(::setMimeType) }.setMediaMetadata(metadata).build()
        }
        try {
            if (!activeController.isConnected) {
                throw PlaybackControllerDisconnectedException()
            }
            val currentItem = activeController.currentMediaItem
            val previousError = activeController.playerError
            val requestAlreadyApplied = previousError == null &&
                activeController.playbackState != Player.STATE_ENDED &&
                currentItem?.mediaId == document.mediaId.value &&
                currentItem.mediaMetadata.extras
                    ?.getString(PlaybackRequestMetadata.TOKEN_EXTRA) == request.dispatchToken
            if (!requestAlreadyApplied) {
                val sameActiveMedia = currentItem?.mediaId == document.mediaId.value
                val startPositionMs = when {
                    sameActiveMedia && (
                        activeController.playbackState == Player.STATE_IDLE ||
                            activeController.playbackState == Player.STATE_ENDED
                        ) -> 0L

                    sameActiveMedia && activeController.playerError == null -> maxOf(
                        request.startPositionMs,
                        activeController.currentPosition.coerceAtLeast(0L),
                    )

                    else -> request.startPositionMs
                }
                activeController.awaitCommand(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
                activeController.setMediaItems(mediaItems, request.startIndex, startPositionMs)
            }
            activeController.awaitRequestInstalled(request.dispatchToken, previousError)
            if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
            activeController.awaitCommand(Player.COMMAND_PREPARE)
            if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
            activeController.prepare()
            if (homeVideoRequest() == request.requestId) {
                snapshotFlow(homeVideoRequest).first { it != request.requestId }
            }
            if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
            if (PlaybackRequestSequencer.current() != request.requestId) {
                onPlaybackConsumed(request.requestId)
                return@LaunchedEffect
            }
            activeController.awaitPlaybackStart(document.mediaId.value, request.dispatchToken, request.requestId)
            if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
            if (PlaybackRequestSequencer.current() != request.requestId) {
                onPlaybackConsumed(request.requestId)
                return@LaunchedEffect
            }
            activeController.awaitPlaybackReady(request.dispatchToken, expectedSequence = request.requestId)
            if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
            onPlaybackConsumed(request.requestId)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: PlaybackControllerDisconnectedException) {
            // Keep the request pending; a fresh controller will replay it after reconnect.
        } catch (_: Exception) {
            onPlaybackFailed(request.requestId)
        }
    }
}

private suspend fun MediaController.awaitCommand(command: Int) {
    try {
        withTimeout(COMMAND_WAIT_TIMEOUT_MS) {
            awaitCommandWithoutTimeout(command)
        }
    } catch (_: TimeoutCancellationException) {
        throw IllegalStateException("Timed out while awaiting playback command $command.")
    }
}

private suspend fun MediaController.awaitCommandWithoutTimeout(command: Int) {
    while (true) {
        if (!isConnected) {
            throw PlaybackControllerDisconnectedException()
        }
        if (isCommandAvailable(command)) {
            return
        }
        playerError?.let { throw it }
        suspendCancellableCoroutine { continuation ->
            var completed = false
            lateinit var listener: Player.Listener
            fun resumeWhenReady() {
                if (!completed && continuation.isActive) {
                    val error = playerError
                    val disconnected = !isConnected
                    val commandAvailable = !disconnected && isCommandAvailable(command)
                    if (disconnected || commandAvailable || error != null) {
                        completed = true
                        removeListenerOnApplicationLooper(listener)
                        when {
                            disconnected -> continuation.resumeWithException(
                                PlaybackControllerDisconnectedException(),
                            )

                            commandAvailable -> continuation.resume(Unit)
                            else -> continuation.resumeWithException(checkNotNull(error))
                        }
                    }
                }
            }
            listener = object : Player.Listener {
                override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                    resumeWhenReady()
                }

                override fun onPlayerErrorChanged(error: PlaybackException?) = resumeWhenReady()

                override fun onEvents(player: Player, events: Player.Events) = resumeWhenReady()
            }
            addListener(listener)
            continuation.invokeOnCancellation {
                if (!completed) {
                    completed = true
                    removeListenerOnApplicationLooper(listener)
                }
            }
            resumeWhenReady()
        }
    }
}

private suspend fun MediaController.awaitPlaybackStart(mediaId: String, token: String, sequence: Long) {
    if (!isConnected) throw PlaybackControllerDisconnectedException()
    val future = sendCustomCommand(SessionCommand(PlaybackStartContract.ACTION, Bundle.EMPTY), Bundle().apply {
        putString(PlaybackStartContract.MEDIA_ID, mediaId)
        putString(PlaybackStartContract.TOKEN, token)
        putLong(PlaybackStartContract.SEQUENCE, sequence)
    })
    // The service owns preparation deadlines. Cancelling this UI wait (for example on
    // recreation) must not cancel a still-current request; explicit transport actions
    // invalidate its shared sequence instead.
    val result = suspendCancellableCoroutine<SessionResult> { continuation ->
        future.addListener({
            if (continuation.isActive) continuation.resumeWith(runCatching { future.get() })
        }, MoreExecutors.directExecutor())
    }
    if (!isConnected || result.resultCode == SessionError.ERROR_SESSION_DISCONNECTED) {
        throw PlaybackControllerDisconnectedException()
    }
    check(result.resultCode == SessionResult.RESULT_SUCCESS) { "The playback request could not start." }
}

private suspend fun MediaController.awaitPlaybackReady(dispatchToken: String, expectedSequence: Long? = null) {
    fun superseded() = expectedSequence != null && PlaybackRequestSequencer.current() != expectedSequence
    try {
        withTimeout(COMMAND_WAIT_TIMEOUT_MS) {
            while (true) {
                if (superseded()) return@withTimeout
                if (!isConnected) {
                    throw PlaybackControllerDisconnectedException()
                }
                playerError?.let { throw it }
                if (isPlaybackReady(dispatchToken)) {
                    return@withTimeout
                }
                suspendCancellableCoroutine { continuation ->
                    var completed = false
                    lateinit var listener: Player.Listener
                    fun resumeWhenSettled() {
                        if (!completed && continuation.isActive) {
                            val error = playerError
                            val disconnected = !isConnected
                            val obsolete = superseded()
                            val playbackReady = !disconnected && error == null &&
                                isPlaybackReady(dispatchToken)
                            if (obsolete || disconnected || error != null || playbackReady) {
                                completed = true
                                removeListenerOnApplicationLooper(listener)
                                when {
                                    obsolete -> continuation.resume(Unit)
                                    disconnected -> continuation.resumeWithException(
                                        PlaybackControllerDisconnectedException(),
                                    )

                                    error != null -> continuation.resumeWithException(error)
                                    else -> continuation.resume(Unit)
                                }
                            }
                        }
                    }
                    listener = object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) {
                            resumeWhenSettled()
                        }

                        override fun onPlayerErrorChanged(error: PlaybackException?) {
                            resumeWhenSettled()
                        }
                    }
                    addListener(listener)
                    continuation.invokeOnCancellation {
                        if (!completed) {
                            completed = true
                            removeListenerOnApplicationLooper(listener)
                        }
                    }
                    resumeWhenSettled()
                }
            }
        }
    } catch (_: TimeoutCancellationException) {
        throw IllegalStateException("Timed out while preparing the selected media.")
    }
}

private suspend fun MediaController.awaitRequestInstalled(
    dispatchToken: String,
    ignoredPreviousError: PlaybackException?,
) {
    try {
        withTimeout(COMMAND_WAIT_TIMEOUT_MS) {
            while (true) {
                if (!isConnected) {
                    throw PlaybackControllerDisconnectedException()
                }
                playerError?.takeUnless { it === ignoredPreviousError }?.let { throw it }
                if (isRequestInstalled(dispatchToken)) {
                    return@withTimeout
                }
                suspendCancellableCoroutine { continuation ->
                    var completed = false
                    lateinit var listener: Player.Listener
                    fun resumeWhenInstalled() {
                        if (!completed && continuation.isActive) {
                            val disconnected = !isConnected
                            val error = playerError?.takeUnless { it === ignoredPreviousError }
                            val requestInstalled = !disconnected &&
                                isRequestInstalled(dispatchToken)
                            if (disconnected || error != null || requestInstalled) {
                                completed = true
                                removeListenerOnApplicationLooper(listener)
                                when {
                                    disconnected -> continuation.resumeWithException(
                                        PlaybackControllerDisconnectedException(),
                                    )

                                    error != null -> continuation.resumeWithException(error)
                                    else -> continuation.resume(Unit)
                                }
                            }
                        }
                    }
                    listener = object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) {
                            resumeWhenInstalled()
                        }

                        override fun onPlayerErrorChanged(error: PlaybackException?) {
                            resumeWhenInstalled()
                        }
                    }
                    addListener(listener)
                    continuation.invokeOnCancellation {
                        if (!completed) {
                            completed = true
                            removeListenerOnApplicationLooper(listener)
                        }
                    }
                    resumeWhenInstalled()
                }
            }
        }
    } catch (_: TimeoutCancellationException) {
        throw IllegalStateException("Timed out while installing the selected media.")
    }
}

private fun MediaController.isPlaybackReady(dispatchToken: String): Boolean {
    val tokenMatches = currentMediaItem?.mediaMetadata?.extras
        ?.getString(PlaybackRequestMetadata.TOKEN_EXTRA) == dispatchToken
    return tokenMatches &&
        (playbackState == Player.STATE_ENDED || isPlaying)
}

private fun MediaController.isRequestInstalled(dispatchToken: String): Boolean {
    val extras = currentMediaItem?.mediaMetadata?.extras ?: return false
    return playerError == null && extras.getString(PlaybackRequestMetadata.QUEUE_ITEM_EXTRA) != null &&
        extras.getString(PlaybackRequestMetadata.TOKEN_EXTRA) == dispatchToken
}

private fun MediaController.removeListenerOnApplicationLooper(listener: Player.Listener) {
    if (Looper.myLooper() == applicationLooper) {
        removeListener(listener)
    } else {
        Handler(applicationLooper).post { removeListener(listener) }
    }
}

private class PlaybackControllerDisconnectedException : IllegalStateException(
    "Playback service disconnected while handling a media request.",
)
