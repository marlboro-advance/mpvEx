/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.cast

import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import app.gyrolet.mpvrx.utils.logging.Log
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.net.InetAddress

data class CastMediaSnapshot(
  val source: Uri,
  val title: String,
  val mimeType: String?,
  val durationMs: Long,
  val positionMs: Long,
  val isPlaying: Boolean,
)

/**
 * Hands the player's media to a Cast receiver and takes it back: loads it when a session starts, pauses the local
 * copy, and resumes it near the receiver's position when the session ends. Showing and controlling the receiver is
 * [CastRemote]'s job, which outlives this player.
 */
class CastPlaybackController(
  private val activity: AppCompatActivity,
  private val currentMedia: () -> CastMediaSnapshot?,
  private val pauseLocal: () -> Unit,
  private val restoreLocal: (positionMs: Long, play: Boolean) -> Unit,
  private val notifyUser: (String) -> Unit,
) {
  private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

  private var castContext: CastContext? = null
  private var remoteMediaClient: RemoteMediaClient? = null
  private var released = false
  private var localWasPlaying = false
  private var lastRemotePositionMs = 0L
  private var remoteWasPlaying = false
  private var capturedRemoteEndState = false
  private var transferredByThisController = false
  private var transferredContentId: String? = null

  private val sessionListener =
    object : SessionManagerListener<CastSession> {
      override fun onSessionStarted(
        session: CastSession,
        sessionId: String,
      ) {
        remoteMediaClient = session.remoteMediaClient
        loadCurrentMedia(session)
      }

      override fun onSessionResumed(
        session: CastSession,
        wasSuspended: Boolean,
      ) {
        val remote = session.remoteMediaClient
        remoteMediaClient = remote
        if (remote?.mediaInfo != null) {
          transferredByThisController = true
          transferredContentId = remote.mediaInfo?.contentId
          localWasPlaying = currentMedia()?.isPlaying == true
          remoteWasPlaying = localWasPlaying
          captureRemotePlayback(remote)
          pauseLocal()
        } else {
          loadCurrentMedia(session)
        }
      }

      override fun onSessionEnding(session: CastSession) {
        session.remoteMediaClient?.let { captureRemotePlayback(it) }
      }

      override fun onSessionEnded(
        session: CastSession,
        error: Int,
      ) {
        CastMediaServer.stop()
        if (transferredByThisController) {
          restoreLocal(
            lastRemotePositionMs,
            if (capturedRemoteEndState) remoteWasPlaying else localWasPlaying,
          )
        }
        capturedRemoteEndState = false
        transferredByThisController = false
        transferredContentId = null
        remoteMediaClient = null
      }

      override fun onSessionStartFailed(
        session: CastSession,
        error: Int,
      ) {
        CastMediaServer.stop()
        notifyUser("Could not connect to Cast device")
      }

      override fun onSessionResumeFailed(
        session: CastSession,
        error: Int,
      ) {
        CastMediaServer.stop()
      }

      override fun onSessionStarting(session: CastSession) = Unit

      override fun onSessionResuming(
        session: CastSession,
        sessionId: String,
      ) = Unit

      override fun onSessionSuspended(
        session: CastSession,
        reason: Int,
      ) = Unit
    }

  fun start() {
    released = false
    CastRemote.attach(activity)
    // CastRemote polls the receiver while anyone collects its state, which keeps the resume point current.
    scope.launch { CastRemote.state.collect { remoteMediaClient?.let(::captureRemotePlayback) } }
    try {
      CastContext
        .getSharedInstance(activity.applicationContext, ContextCompat.getMainExecutor(activity))
        .addOnSuccessListener { context ->
          if (released) return@addOnSuccessListener
          castContext = context
          context.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
          context.sessionManager.currentCastSession
            ?.takeIf { it.isConnected }
            ?.let { session -> sessionListener.onSessionResumed(session, false) }
        }.addOnFailureListener { exception ->
          Log.w(TAG, "Google Cast is unavailable; continuing with local playback", exception)
        }
    } catch (exception: RuntimeException) {
      Log.w(TAG, "Google Cast initialization failed; continuing with local playback", exception)
    }
  }

  fun release() {
    released = true
    scope.cancel() // cancel all coroutines so they don't hold references after destroy
    val context = castContext
    castContext = null
    remoteMediaClient = null
    context?.sessionManager?.removeSessionManagerListener(sessionListener, CastSession::class.java)
    if (context?.sessionManager?.currentCastSession?.isConnected != true) {
      CastMediaServer.stop()
    }
  }

  private fun openRemoteController() {
    activity.startActivity(
      Intent(activity, CastRemoteControllerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
    )
  }

  private fun loadCurrentMedia(session: CastSession) {
    val snapshot = currentMedia()
    if (snapshot == null) {
      notifyUser("Media is not ready to cast")
      castContext?.sessionManager?.endCurrentSession(true)
      return
    }

    val contentUrl = resolveContentUrl(snapshot, session.castDevice?.inetAddress)
    if (contentUrl == null) {
      notifyUser("This media source cannot be reached by the Cast device")
      castContext?.sessionManager?.endCurrentSession(true)
      return
    }

    val contentType = snapshot.mimeType ?: inferMimeType(snapshot.source)
    val metadataType =
      if (contentType.startsWith("audio/")) {
        MediaMetadata.MEDIA_TYPE_MUSIC_TRACK
      } else {
        MediaMetadata.MEDIA_TYPE_MOVIE
      }
    val metadata =
      MediaMetadata(metadataType).apply {
        putString(MediaMetadata.KEY_TITLE, snapshot.title)
      }
    val mediaInfo =
      MediaInfo
        .Builder(contentUrl)
        .setStreamType(
          if (snapshot.durationMs > 0L) MediaInfo.STREAM_TYPE_BUFFERED else MediaInfo.STREAM_TYPE_LIVE,
        ).setContentType(contentType)
        .setMetadata(metadata)
        .setStreamDuration(snapshot.durationMs.coerceAtLeast(0L))
        .build()
    val request =
      MediaLoadRequestData
        .Builder()
        .setMediaInfo(mediaInfo)
        .setAutoplay(snapshot.isPlaying)
        .setCurrentTime(snapshot.positionMs.coerceAtLeast(0L))
        .build()
    val remote =
      session.remoteMediaClient ?: run {
        notifyUser("Cast receiver is not ready")
        return
      }

    remote.load(request).setResultCallback { result ->
      activity.runOnUiThread {
        if (result.status.isSuccess) {
          localWasPlaying = snapshot.isPlaying
          lastRemotePositionMs = snapshot.positionMs
          remoteWasPlaying = snapshot.isPlaying
          capturedRemoteEndState = false
          transferredByThisController = true
          transferredContentId = contentUrl
          captureRemotePlayback(remote)
          pauseLocal()
          openRemoteController()
        } else {
          CastMediaServer.stop()
          notifyUser(result.status.statusMessage ?: "Unable to play this media on the Cast device")
        }
      }
    }
  }

  /** Keeps the local resume snapshot current, so an unexpected disconnect resumes near the receiver position. */
  private fun captureRemotePlayback(client: RemoteMediaClient) {
    if (!transferredByThisController ||
      client !== remoteMediaClient ||
      transferredContentId == null ||
      client.mediaInfo?.contentId != transferredContentId
    ) {
      return
    }
    val state = client.mediaStatus?.playerState ?: return
    if (state != MediaStatus.PLAYER_STATE_PLAYING &&
      state != MediaStatus.PLAYER_STATE_PAUSED &&
      state != MediaStatus.PLAYER_STATE_BUFFERING
    ) {
      return
    }
    val position = client.approximateStreamPosition
    if (position < 0L) return
    lastRemotePositionMs = position
    if (state != MediaStatus.PLAYER_STATE_BUFFERING) remoteWasPlaying = state == MediaStatus.PLAYER_STATE_PLAYING
    capturedRemoteEndState = true
  }

  private fun resolveContentUrl(
    snapshot: CastMediaSnapshot,
    receiver: InetAddress?,
  ): String? {
    val scheme = snapshot.source.scheme?.lowercase()
    if (scheme == "http" || scheme == "https") {
      val host = snapshot.source.host.orEmpty()
      if (host != "127.0.0.1" && host != "localhost" && host != "0.0.0.0") {
        return snapshot.source.toString()
      }
      return null
    }
    if (scheme == "content" || scheme == "file") {
      return CastMediaServer.expose(
        context = activity,
        source = snapshot.source,
        mimeType = snapshot.mimeType ?: inferMimeType(snapshot.source),
        receiver = receiver,
      )
    }
    return null
  }

  private fun inferMimeType(uri: Uri): String {
    activity.contentResolver.getType(uri)?.let { return it }
    val extension = MimeTypeMap.getFileExtensionFromUrl(uri.toString())
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase()) ?: "video/mp4"
  }

  companion object {
    const val TAG = "CastPlaybackController"
  }
}
