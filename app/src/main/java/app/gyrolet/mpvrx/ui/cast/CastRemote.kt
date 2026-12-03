/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.cast

import android.content.Context
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import app.gyrolet.mpvrx.utils.logging.Log
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.CastState
import com.google.android.gms.cast.framework.CastStateListener
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The running Cast session, for the whole process. The remote controller and the player's Cast button read and
 * control the receiver through this, so neither depends on the player screen that started the cast: that screen can
 * be closed, or Android can recreate mpvRx, while the TV keeps playing.
 */
object CastRemote {
  private const val TAG = "CastRemote"
  private const val POSITION_POLL_MS = 1_000L
  private const val VOLUME_DEBOUNCE_MS = 300L

  private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
  private val _state = MutableStateFlow(CastSessionState())
  val state: StateFlow<CastSessionState> = _state.asStateFlow()

  // Kept apart from [_state], whose subscriber count says whether anyone needs the moving position.
  private val connected = MutableStateFlow(false)

  private var attached = false
  private var castContext: CastContext? = null
  private var castSession: CastSession? = null
  private var remoteMediaClient: RemoteMediaClient? = null
  private var volumeJob: Job? = null

  private val statusCallback =
    object : RemoteMediaClient.Callback() {
      override fun onStatusUpdated() = refresh()

      override fun onMetadataUpdated() = refresh()
    }

  private val castStateListener =
    CastStateListener { castState ->
      if (castSession == null) _state.update { it.copy(isConnecting = castState == CastState.CONNECTING) }
    }

  private val sessionListener =
    object : SessionManagerListener<CastSession> {
      override fun onSessionStarting(session: CastSession) = markConnecting()

      override fun onSessionStarted(
        session: CastSession,
        sessionId: String,
      ) = adopt(session)

      override fun onSessionStartFailed(
        session: CastSession,
        error: Int,
      ) = forget(session)

      override fun onSessionResuming(
        session: CastSession,
        sessionId: String,
      ) = markConnecting()

      override fun onSessionResumed(
        session: CastSession,
        wasSuspended: Boolean,
      ) = adopt(session)

      override fun onSessionResumeFailed(
        session: CastSession,
        error: Int,
      ) = forget(session)

      override fun onSessionSuspended(
        session: CastSession,
        reason: Int,
      ) = Unit

      override fun onSessionEnding(session: CastSession) = Unit

      override fun onSessionEnded(
        session: CastSession,
        error: Int,
      ) {
        // The local file server only feeds the receiver, also when no player is open any more.
        CastMediaServer.stop()
        forget(session)
      }
    }

  init {
    scope.launch {
      combine(connected, _state.subscriptionCount) { isConnected, subscribers -> isConnected && subscribers > 0 }
        .distinctUntilChanged()
        .collectLatest { polling ->
          if (!polling) return@collectLatest
          while (true) {
            refresh()
            delay(POSITION_POLL_MS)
          }
        }
    }
  }

  /** Connects to the Cast framework once per process. The framework resumes a session that is still running. */
  @MainThread
  fun attach(context: Context) {
    if (attached) return
    attached = true
    _state.update { it.copy(isConnecting = true) }
    val appContext = context.applicationContext
    try {
      CastContext
        .getSharedInstance(appContext, ContextCompat.getMainExecutor(appContext))
        .addOnSuccessListener { cast ->
          castContext = cast
          cast.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
          cast.addCastStateListener(castStateListener)
          val session = cast.sessionManager.currentCastSession
          if (session?.isConnected == true) {
            adopt(session)
          } else {
            _state.update { it.copy(isConnecting = cast.castState == CastState.CONNECTING) }
          }
        }.addOnFailureListener { error ->
          Log.w(TAG, "Google Cast is unavailable", error)
          detach()
        }
    } catch (error: RuntimeException) {
      Log.w(TAG, "Google Cast initialization failed", error)
      detach()
    }
  }

  fun play() {
    remoteMediaClient?.play()?.setResultCallback { result ->
      if (!result.status.isSuccess) Log.w(TAG, "Cast play failed: ${result.status.statusCode}")
    }
  }

  fun pause() {
    remoteMediaClient?.pause()?.setResultCallback { result ->
      if (!result.status.isSuccess) Log.w(TAG, "Cast pause failed: ${result.status.statusCode}")
    }
  }

  fun seekTo(positionMs: Long) {
    val target = positionMs.coerceAtLeast(0L)
    remoteMediaClient?.seek(MediaSeekOptions.Builder().setPosition(target).build()) ?: return
    // Keeps the seek bar at the target instead of the old position until the receiver reports back.
    _state.update { it.copy(currentPosition = target) }
  }

  fun setVolume(volume: Double) {
    val target = volume.coerceIn(0.0, 1.0)
    volumeJob?.cancel()
    volumeJob =
      scope.launch {
        delay(VOLUME_DEBOUNCE_MS)
        try {
          castSession?.volume = target
          _state.update { it.copy(volume = target) }
        } catch (error: Exception) {
          Log.w(TAG, "Failed to set the Cast volume", error)
        }
      }
  }

  fun setPlaybackSpeed(speed: Float) {
    remoteMediaClient?.setPlaybackRate(speed.toDouble()) ?: return
    _state.update { it.copy(playbackSpeed = speed) }
  }

  fun disconnect() {
    try {
      castContext?.sessionManager?.endCurrentSession(true)
    } catch (error: RuntimeException) {
      Log.w(TAG, "Error disconnecting Cast", error)
    }
  }

  private fun detach() {
    attached = false
    _state.update { it.copy(isConnecting = false) }
  }

  private fun markConnecting() {
    if (castSession == null) _state.update { it.copy(isConnecting = true) }
  }

  private fun adopt(session: CastSession) {
    castSession = session
    val client = session.remoteMediaClient
    if (client !== remoteMediaClient) {
      remoteMediaClient?.unregisterCallback(statusCallback)
      remoteMediaClient = client?.also { it.registerCallback(statusCallback) }
    }
    connected.value = true
    _state.update {
      it.copy(
        isConnected = true,
        isConnecting = false,
        deviceName = session.castDevice?.friendlyName ?: it.deviceName,
      )
    }
    refresh()
  }

  private fun forget(session: CastSession) {
    if (castSession != null && castSession !== session) return
    remoteMediaClient?.unregisterCallback(statusCallback)
    remoteMediaClient = null
    castSession = null
    volumeJob?.cancel()
    connected.value = false
    _state.value = CastSessionState()
  }

  private fun refresh() {
    val session = castSession ?: return
    val client = remoteMediaClient
    try {
      val status = client?.mediaStatus
      val media = status?.mediaInfo ?: client?.mediaInfo
      val playerState = status?.playerState ?: MediaStatus.PLAYER_STATE_UNKNOWN
      val position = client?.approximateStreamPosition ?: -1L
      val volume = session.volume
      val muted = session.isMute
      _state.update { current ->
        current.copy(
          isConnected = true,
          isConnecting = false,
          deviceName = session.castDevice?.friendlyName ?: current.deviceName,
          isPlaying = playerState == MediaStatus.PLAYER_STATE_PLAYING,
          isPaused = playerState == MediaStatus.PLAYER_STATE_PAUSED,
          isBuffering =
            playerState == MediaStatus.PLAYER_STATE_BUFFERING || playerState == MediaStatus.PLAYER_STATE_LOADING,
          currentPosition = if (position >= 0L) position else current.currentPosition,
          duration = media?.streamDuration?.takeIf { it > 0L } ?: current.duration,
          title = if (media != null) media.metadata?.getString(MediaMetadata.KEY_TITLE).orEmpty() else current.title,
          playbackSpeed = status?.playbackRate?.takeIf { it > 0.0 }?.toFloat() ?: current.playbackSpeed,
          volume = volume,
          isMuted = muted,
        )
      }
    } catch (error: RuntimeException) {
      // The session can drop between its callback and this read.
      Log.w(TAG, "Could not read the Cast receiver status", error)
    }
  }
}
