/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.data.network.client

import android.net.Uri
import app.gyrolet.mpvrx.domain.network.NetworkConnection
import app.gyrolet.mpvrx.domain.network.NetworkFile
import app.gyrolet.mpvrx.domain.network.NetworkPath
import app.gyrolet.mpvrx.domain.network.encodeNetworkPathForUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.time.Duration

class FtpClient(
  private val connection: NetworkConnection,
) : NetworkClient {
  private val controlMutex = Mutex()

  @Volatile
  private var ftpClient: FTPClient? = null

  override suspend fun connect(): Result<Unit> =
    withControlChannel {
      val _ = openControlChannel()
    }

  override suspend fun disconnect() {
    withContext(Dispatchers.IO) {
      controlMutex.withLock { closeControlChannel() }
    }
  }

  override fun isConnected(): Boolean = ftpClient?.isConnected == true

  override suspend fun listFiles(path: String): Result<List<NetworkFile>> =
    withControlChannel {
      var client = ftpClient ?: throw IOException("Not connected")
      if (!client.isConnected || !runCatching { client.sendNoOp() }.getOrDefault(false)) {
        client = openControlChannel()
      }

      val directory = NetworkPath.from(path)
      listDirectory(client, directory).mapNotNull { file ->
        val name = file.name.takeUnless { it == "." || it == ".." } ?: return@mapNotNull null
        runCatching {
          val filePath = directory.child(name)
          NetworkFile(
            name = name,
            path = filePath.value,
            isDirectory = file.isDirectory,
            size = if (file.isDirectory) 0L else file.size,
            lastModified = file.timestamp?.timeInMillis ?: 0,
            mimeType = if (!file.isDirectory) NetworkMimeTypes.forFileName(name) else null,
          )
        }.getOrNull()
      }
    }

  override suspend fun getFileSize(path: String): Result<Long> =
    withControlChannel {
      val client = ftpClient ?: throw IOException("Not connected")
      val filePath = NetworkPath.from(path)
      if (filePath.isRoot) throw IOException("FTP file size is unavailable")

      val wirePath = remotePath(filePath)
      val size = client.getSize(wirePath)?.toLongOrNull()
      if (size != null && size >= 0L) return@withControlChannel size

      val file =
        client.mlistFile(wirePath) ?: run {
          val parent = NetworkPath.from(filePath.value.substringBeforeLast('/'))
          val name = filePath.value.substringAfterLast('/')
          listDirectory(client, parent).firstOrNull { it.name == name }
        }
      if (file == null || file.isDirectory || file.size < 0L) {
        throw IOException("FTP file size is unavailable")
      }
      file.size
    }

  override suspend fun getFileStream(
    path: String,
    offset: Long,
  ): Result<InputStream> =
    withContext(Dispatchers.IO) {
      require(offset >= 0L) { "Stream offset must not be negative" }
      var clientToClose: FTPClient? = null
      try {
        val streamClient = newClient(streaming = true)
        clientToClose = streamClient
        streamClient.connect(connection.host, connection.port)
        ensurePositiveReply(streamClient, "FTP server refused connection")
        if (!login(streamClient)) throw IOException("FTP login failed")
        if (!streamClient.setFileType(FTP.BINARY_FILE_TYPE)) throw IOException("FTP binary mode was rejected")
        streamClient.enterLocalPassiveMode()
        val _ = runCatching { streamClient.sendCommand("OPTS UTF8 ON") }
        if (offset > 0L) streamClient.setRestartOffset(offset)

        val rawStream =
          streamClient.retrieveFileStream(remotePath(NetworkPath.from(path)))
            ?: throw IOException("FTP server rejected the file request (reply ${streamClient.replyCode})")
        val ownedClient = streamClient
        clientToClose = null

        Result.success(
          object : InputStream() {
            private var closed = false

            override fun read(): Int = rawStream.read()

            override fun read(b: ByteArray): Int = rawStream.read(b)

            override fun read(
              b: ByteArray,
              off: Int,
              len: Int,
            ): Int = rawStream.read(b, off, len)

            override fun available(): Int = rawStream.available()

            override fun close() {
              if (closed) return
              closed = true
              val _ = runCatching { rawStream.close() }
              val _ = runCatching { ownedClient.completePendingCommand() }
              closeClient(ownedClient)
            }
          },
        )
      } catch (cancellation: CancellationException) {
        closeClient(clientToClose)
        throw cancellation
      } catch (error: Exception) {
        closeClient(clientToClose)
        Result.failure(error)
      }
    }

  /** Credential-free origin URI. Authenticated playback must use the loopback proxy. */
  override suspend fun getFileUri(path: String): Result<Uri> =
    withContext(Dispatchers.IO) {
      try {
        val host =
          connection.host
            .trim()
            .removePrefix("[")
            .removeSuffix("]")
        val origin = URI("ftp", null, host, connection.port, null, null, null)
        val encodedPath = encodeNetworkPathForUrl(remotePath(NetworkPath.from(path)))
        Result.success(Uri.parse("${origin.toASCIIString()}$encodedPath"))
      } catch (cancellation: CancellationException) {
        throw cancellation
      } catch (error: Exception) {
        Result.failure(error)
      }
    }

  private suspend fun <T> withControlChannel(operation: () -> T): Result<T> =
    withContext(Dispatchers.IO) {
      controlMutex.withLock {
        try {
          Result.success(operation())
        } catch (cancellation: CancellationException) {
          throw cancellation
        } catch (error: Exception) {
          Result.failure(error)
        }
      }
    }

  private fun openControlChannel(): FTPClient {
    closeControlChannel()
    val client = newClient(streaming = false)
    try {
      client.connect(connection.host, connection.port)
      ensurePositiveReply(client, "FTP server refused connection")

      if (!login(client)) throw IOException("FTP login failed")
      if (!client.setFileType(FTP.BINARY_FILE_TYPE)) throw IOException("FTP binary mode was rejected")
      client.enterLocalPassiveMode()
      val _ = runCatching { client.sendCommand("OPTS UTF8 ON") }

      val root = remotePath(NetworkPath.ROOT)
      if (root != "/" && !client.changeWorkingDirectory(root)) {
        throw IOException("FTP base path is unavailable (reply ${client.replyCode})")
      }

      ftpClient = client
      return client
    } catch (error: Exception) {
      closeClient(client)
      throw error
    }
  }

  private fun closeControlChannel() {
    val client = ftpClient
    ftpClient = null
    closeClient(client)
  }

  private fun listDirectory(
    client: FTPClient,
    directory: NetworkPath,
  ): Array<FTPFile> {
    // Some servers glob path arguments to LIST. CWD treats the path literally.
    if (!client.changeWorkingDirectory(remotePath(directory))) {
      throw IOException("FTP directory is unavailable (reply ${client.replyCode})")
    }

    // The MLST feature advertises both MLST and MLSD.
    if (client.hasFeature("MLST")) {
      val files = client.mlistDir()
      when (client.replyCode) {
        FTPReply.UNRECOGNIZED_COMMAND,
        FTPReply.SYNTAX_ERROR_IN_ARGUMENTS,
        FTPReply.COMMAND_NOT_IMPLEMENTED,
        FTPReply.COMMAND_NOT_IMPLEMENTED_FOR_PARAMETER,
        -> Unit
        else -> {
          ensurePositiveReply(client, "FTP directory listing failed")
          return files
        }
      }
    }

    val files = client.listFiles()
    ensurePositiveReply(client, "FTP directory listing failed")
    return files
  }

  private fun remotePath(path: NetworkPath): String {
    val segments = NetworkPath.from(connection.path).segments + path.segments
    return if (segments.isEmpty()) "/" else "/${segments.joinToString("/")}"
  }

  private fun newClient(streaming: Boolean): FTPClient =
    FTPClient().apply {
      controlEncoding = "UTF-8"
      setConnectTimeout(15_000)
      setDataTimeout(if (streaming) Duration.ofMinutes(2) else Duration.ofSeconds(60))
      setDefaultTimeout(if (streaming) 120_000 else 60_000)
      setControlKeepAliveTimeout(if (streaming) Duration.ofMinutes(10) else Duration.ofMinutes(5))
      setControlKeepAliveReplyTimeout(if (streaming) Duration.ofSeconds(15) else Duration.ofSeconds(10))
      bufferSize = 64 * 1024
    }

  private fun login(client: FTPClient): Boolean =
    if (connection.isAnonymous) {
      client.login("anonymous", "")
    } else {
      client.login(connection.username, connection.password)
    }

  private fun ensurePositiveReply(
    client: FTPClient,
    message: String,
  ) {
    if (!FTPReply.isPositiveCompletion(client.replyCode)) {
      throw IOException("$message (reply ${client.replyCode})")
    }
  }

  private fun closeClient(client: FTPClient?) {
    if (client == null) return
    val _ = runCatching { if (client.isConnected) client.logout() }
    val _ = runCatching { if (client.isConnected) client.disconnect() }
  }
}
