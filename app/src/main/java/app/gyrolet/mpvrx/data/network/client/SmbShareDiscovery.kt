/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.data.network.client

import app.gyrolet.mpvrx.domain.network.NetworkFile
import app.gyrolet.mpvrx.domain.network.NetworkPath
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.PipeShare
import com.rapid7.client.dcerpc.Interface
import com.rapid7.client.dcerpc.RPCException
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.RPCTransport
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumSet

/** Enumerates disk shares through SRVSVC on the already-authenticated SMB2/3 session. */
internal object SmbShareDiscovery {
  private const val NERR_SUCCESS = 0
  private const val ERROR_ACCESS_DENIED = 5
  private const val ERROR_INVALID_PARAMETER = 0x57
  private const val ERROR_MORE_DATA = 0xEA

  private const val DCERPC_HEADER_SIZE = 24
  private const val DCERPC_MAX_FRAG_SIZE = 4280
  private const val DCERPC_PTYPE_REQUEST = 0
  private const val DCERPC_PTYPE_RESPONSE = 2
  private const val DCERPC_PTYPE_FAULT = 3
  private const val PFC_FIRST_FRAG = 0x01
  private const val PFC_LAST_FRAG = 0x02
  private const val OPNUM_NETR_SHARE_ENUM = 15

  private const val MAX_PREFERRED_LENGTH = -1
  private const val FALLBACK_PREFERRED_LENGTH = 65_536
  private const val MAX_ENUM_PAGES = 64

  private data class ShareEntry(
    val netName: String?,
    val type: Int,
  )

  private data class ShareEnumPage(
    val shares: List<ShareEntry>,
    val resumeHandle: Int,
    val returnValue: Int,
  )

  fun listShares(session: Session): List<NetworkFile> {
    val ipc =
      session.connectShare("IPC$") as? PipeShare
        ?: throw IOException("SMB server does not support shared-folder browsing")
    // Use SMBJ's public pipe API, not RPC's older low-level SMB packet helpers. Close only
    // this pipe handle; IPC$ and any disk trees are cached and owned by the session.
    return ipc
      .open(
        "srvsvc",
        SMB2ImpersonationLevel.Impersonation,
        EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE),
        null,
        EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
        SMB2CreateDisposition.FILE_OPEN,
        null,
      ).use { pipe ->
        val transport =
          object : RPCTransport() {
            override fun transact(
              packetOut: ByteArray,
              packetIn: ByteArray,
            ): Int = pipe.transact(packetOut, packetIn)

            override fun read(packetIn: ByteArray): Int = pipe.read(packetIn)

            override fun write(packetOut: ByteArray) {
              if (pipe.write(packetOut) != packetOut.size) throw IOException("Incomplete SMB RPC write")
            }
          }
        transport.bind(Interface.SRVSVC_V3_0, Interface.NDR_32BIT_V2)
        val shares =
          try {
            // Level 1 supplies names/types without requiring the administrative level-2 fields.
            // ServerService follows resume handles when the server returns multiple pages.
            ServerService(transport).shares1.map { ShareEntry(it.netName, it.type) }
          } catch (error: RPCException) {
            when (error.returnValue) {
              ERROR_ACCESS_DENIED ->
                throw NetworkAuthenticationException(
                  "This account cannot list SMB shares. Sign in with an allowed account or enter a share path such as /Media.",
                  error,
                )
              ERROR_INVALID_PARAMETER ->
                // smbj-rpc sends a NULL ServerName, which macOS SMBX rejects with 0x57.
                // Retry on the already-bound srvsvc pipe with an explicit \\host ServerName.
                enumerateShares1WithServerName(
                  serverHost = session.connection.remoteHostname,
                  originalError = error,
                  transact = { outBuf, inBuf -> pipe.transact(outBuf, inBuf) },
                  read = { inBuf -> pipe.read(inBuf) },
                )
              else -> throw error
            }
          }
        shares
          .mapNotNull { share ->
            // SRVSVC includes Windows administrative shares (ADMIN$, C$, D$, ...).
            // STYPE_SPECIAL is the high bit of SHARE_INFO_1.type; the low bits
            // distinguish disk shares from IPC, printers and devices. Show only
            // ordinary disk shares at the server root. Hidden shares are still
            // accessible when the user explicitly configures /Share$ as a path.
            if (share.type and 0xFFFF != 0 ||
              // STYPE_SPECIAL | STYPE_TEMPORARY: exclude system and temporary exports.
              share.type and 0xC0000000.toInt() != 0
            ) {
              return@mapNotNull null
            }
            val name = share.netName ?: return@mapNotNull null
            if (name.endsWith("$")) return@mapNotNull null
            val path = runCatching { NetworkPath.ROOT.child(name) }.getOrNull() ?: return@mapNotNull null

            // Enumeration does not prove the current account can browse a share.
            // Some servers report administrative volumes as plain names (Admin, C,
            // E), even though they cannot be opened. Check only list permission,
            // not the directory contents: legitimately empty shares stay visible.
            // Leave the session-cached DiskShare alive; close just the probe handle.
            val browsable =
              try {
                val diskShare =
                  session.connectShare(name) as? com.hierynomus.smbj.share.DiskShare
                    ?: return@mapNotNull null
                diskShare
                  .openDirectory(
                    "",
                    EnumSet.of(AccessMask.FILE_LIST_DIRECTORY, AccessMask.FILE_READ_ATTRIBUTES),
                    null,
                    EnumSet.allOf(SMB2ShareAccess::class.java),
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                  ).use { }
                true
              } catch (_: com.hierynomus.mssmb2.SMBApiException) {
                false // Invalid share or insufficient browse permissions.
              }
            if (!browsable) return@mapNotNull null
            NetworkFile(name = name, path = path.value, size = 0L, isDirectory = true)
          }.distinctBy { it.path.lowercase(java.util.Locale.ROOT) }
      }
  }

  private fun enumerateShares1WithServerName(
    serverHost: String,
    originalError: RPCException,
    transact: (ByteArray, ByteArray) -> Int,
    read: (ByteArray) -> Int,
  ): List<ShareEntry> {
    val normalizedHost = serverHost.trim().removePrefix("[").removeSuffix("]").trimStart('\\')
    if (normalizedHost.isEmpty()) throw originalError
    val serverName = "\\\\$normalizedHost"
    var nextCallId = 100

    fun enumerate(preferredMaxLength: Int): Pair<Int, List<ShareEntry>> {
      val collected = mutableListOf<ShareEntry>()
      var resumeHandle = 0
      repeat(MAX_ENUM_PAGES) {
        val request =
          buildNetrShareEnum1Request(
            serverName = serverName,
            preferredMaxLength = preferredMaxLength,
            resumeHandle = resumeHandle,
            callId = nextCallId++,
          )
        val responseStub = readResponseStub(request, transact, read)
        val page = parseNetrShareEnum1Response(responseStub)
        when (page.returnValue) {
          NERR_SUCCESS -> {
            collected += page.shares
            return NERR_SUCCESS to collected
          }
          ERROR_MORE_DATA -> {
            collected += page.shares
            if (page.shares.isEmpty() || page.resumeHandle == 0 || page.resumeHandle == resumeHandle) {
              return NERR_SUCCESS to collected
            }
            resumeHandle = page.resumeHandle
          }
          else -> return page.returnValue to collected
        }
      }
      return NERR_SUCCESS to collected
    }

    var (status, shares) = enumerate(MAX_PREFERRED_LENGTH)
    if (status == ERROR_INVALID_PARAMETER) {
      val retry = enumerate(FALLBACK_PREFERRED_LENGTH)
      status = retry.first
      shares = retry.second
    }
    return when (status) {
      NERR_SUCCESS -> shares
      ERROR_ACCESS_DENIED ->
        throw NetworkAuthenticationException(
          "This account cannot list SMB shares. Sign in with an allowed account or enter a share path such as /Media.",
          originalError,
        )
      ERROR_INVALID_PARAMETER -> throw originalError
      else ->
        throw IOException(
          "NetrShareEnum[1] returned error code: 0x${status.toUInt().toString(16).padStart(8, '0')}",
          originalError,
        )
    }
  }

  private fun buildNetrShareEnum1Request(
    serverName: String,
    preferredMaxLength: Int,
    resumeHandle: Int,
    callId: Int,
  ): ByteArray {
    val charCount = serverName.length + 1
    val stringBytes = charCount * 2
    val stringPad = (4 - (stringBytes and 3)) and 3
    val stubSize =
      4 + // ServerName referent ID
        12 + // MaxCount, Offset, ActualCount
        stringBytes +
        stringPad +
        20 + // InfoStruct: Level, Switch, ContainerRefID, EntriesRead, BufferRefID
        4 + // PreferedMaximumLength
        8 // ResumeHandle: RefID + value

    val totalLength = DCERPC_HEADER_SIZE + stubSize
    val packet = ByteBuffer.allocate(totalLength).order(ByteOrder.LITTLE_ENDIAN)

    // DCE/RPC connection-oriented REQUEST header (24 bytes)
    packet.put(5) // rpc_vers
    packet.put(0) // rpc_vers_minor
    packet.put(DCERPC_PTYPE_REQUEST.toByte())
    packet.put((PFC_FIRST_FRAG or PFC_LAST_FRAG).toByte())
    packet.put(0x10) // little-endian, ASCII
    packet.put(0) // IEEE float
    packet.put(0)
    packet.put(0)
    packet.putShort(totalLength.toShort())
    packet.putShort(0) // auth_length
    packet.putInt(callId)
    packet.putInt(stubSize) // alloc_hint
    packet.putShort(0) // p_cont_id
    packet.putShort(OPNUM_NETR_SHARE_ENUM.toShort())

    // [in, string, unique] SRVSVC_HANDLE ServerName
    packet.putInt(0x00020000)
    packet.putInt(charCount) // MaxCount
    packet.putInt(0) // Offset
    packet.putInt(charCount) // ActualCount
    for (ch in serverName) {
      packet.putShort(ch.code.toShort())
    }
    packet.putShort(0) // NUL terminator
    repeat(stringPad) { packet.put(0) }

    // [in, out] LPSHARE_ENUM_STRUCT InfoStruct (Level 1, empty container)
    packet.putInt(1) // Level
    packet.putInt(1) // ShareInfo union switch
    packet.putInt(0x00020004) // Level1 container referent ID
    packet.putInt(0) // EntriesRead
    packet.putInt(0) // Buffer (NULL)

    // [in] DWORD PreferedMaximumLength
    packet.putInt(preferredMaxLength)

    // [in, out, unique] DWORD* ResumeHandle
    packet.putInt(0x00020008)
    packet.putInt(resumeHandle)

    return packet.array()
  }

  private fun readResponseStub(
    requestPacket: ByteArray,
    transact: (ByteArray, ByteArray) -> Int,
    read: (ByteArray) -> Int,
  ): ByteArray {
    val stubOut = ByteArrayOutputStream()
    val ioBuffer = ByteArray(DCERPC_MAX_FRAG_SIZE)
    var first = true

    while (true) {
      val initialLen =
        if (first) {
          first = false
          transact(requestPacket, ioBuffer)
        } else {
          read(ioBuffer)
        }
      if (initialLen <= 0) throw IOException("Empty SMB RPC response")

      val fragOut = ByteArrayOutputStream()
      fragOut.write(ioBuffer, 0, initialLen)

      while (fragOut.size() < DCERPC_HEADER_SIZE) {
        val more = read(ioBuffer)
        if (more <= 0) throw IOException("Truncated SMB RPC response header")
        fragOut.write(ioBuffer, 0, more)
      }

      var fragBytes = fragOut.toByteArray()
      val header = ByteBuffer.wrap(fragBytes, 0, DCERPC_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
      val rpcVers = header.get(0).toInt() and 0xFF
      val ptype = header.get(2).toInt() and 0xFF
      val flags = header.get(3).toInt() and 0xFF
      val fragLength = header.getShort(8).toInt() and 0xFFFF
      val authLength = header.getShort(10).toInt() and 0xFFFF

      if (rpcVers != 5 || fragLength < DCERPC_HEADER_SIZE) {
        throw IOException("Invalid SMB RPC response header (version=$rpcVers, length=$fragLength)")
      }

      while (fragOut.size() < fragLength) {
        val more = read(ioBuffer)
        if (more <= 0) throw IOException("Truncated SMB RPC response fragment")
        fragOut.write(ioBuffer, 0, more)
      }
      fragBytes = fragOut.toByteArray()

      if (ptype == DCERPC_PTYPE_FAULT) {
        val faultStatus =
          if (fragLength >= DCERPC_HEADER_SIZE + 4) {
            ByteBuffer.wrap(fragBytes, DCERPC_HEADER_SIZE, 4).order(ByteOrder.LITTLE_ENDIAN).int
          } else {
            0
          }
        throw IOException("SMB RPC NetrShareEnum fault: 0x${faultStatus.toUInt().toString(16).padStart(8, '0')}")
      }
      if (ptype != DCERPC_PTYPE_RESPONSE) {
        throw IOException("Unexpected SMB RPC packet type: $ptype")
      }

      val authTrailer = if (authLength > 0) authLength + 8 else 0
      val stubEnd = fragLength - authTrailer
      if (stubEnd < DCERPC_HEADER_SIZE) {
        throw IOException("Invalid SMB RPC response length")
      }
      stubOut.write(fragBytes, DCERPC_HEADER_SIZE, stubEnd - DCERPC_HEADER_SIZE)

      if (flags and PFC_LAST_FRAG != 0) break
    }
    return stubOut.toByteArray()
  }

  private fun parseNetrShareEnum1Response(stub: ByteArray): ShareEnumPage {
    val buf = ByteBuffer.wrap(stub).order(ByteOrder.LITTLE_ENDIAN)

    fun align4() {
      val rem = buf.position() and 3
      if (rem != 0) buf.position(buf.position() + (4 - rem))
    }

    fun readInt(): Int {
      align4()
      if (buf.remaining() < 4) throw IOException("Truncated NetrShareEnum response")
      return buf.int
    }

    fun readConformantVaryingString(): String {
      val maxCount = readInt()
      val offset = readInt()
      val actualCount = readInt()
      if (maxCount < 0 || offset < 0 || actualCount < 0 || actualCount > maxCount) {
        throw IOException("Invalid NDR string header in NetrShareEnum response")
      }
      val byteCount = actualCount * 2
      if (buf.remaining() < byteCount) throw IOException("Truncated NDR string in NetrShareEnum response")
      val chars = CharArray(actualCount)
      for (i in 0 until actualCount) {
        chars[i] = (buf.short.toInt() and 0xFFFF).toChar()
      }
      val lengthWithoutNull = if (actualCount > 0 && chars[actualCount - 1] == '\u0000') actualCount - 1 else actualCount
      return String(chars, 0, lengthWithoutNull)
    }

    // [in, out] LPSHARE_ENUM_STRUCT InfoStruct
    readInt() // Level
    readInt() // ShareInfo union switch
    val containerRefId = readInt()
    val shares = mutableListOf<ShareEntry>()
    if (containerRefId != 0) {
      val entriesRead = readInt()
      val bufferRefId = readInt()
      if (entriesRead < 0) throw IOException("Invalid EntriesRead in NetrShareEnum response")
      if (bufferRefId != 0) {
        val maxCount = readInt()
        if (maxCount < 0) throw IOException("Invalid array count in NetrShareEnum response")
        val nameRefs = IntArray(maxCount)
        val types = IntArray(maxCount)
        val remarkRefs = IntArray(maxCount)
        for (i in 0 until maxCount) {
          nameRefs[i] = readInt()
          types[i] = readInt()
          remarkRefs[i] = readInt()
        }
        val count = minOf(entriesRead, maxCount)
        for (i in 0 until maxCount) {
          val netName = if (nameRefs[i] != 0) readConformantVaryingString() else null
          if (remarkRefs[i] != 0) readConformantVaryingString()
          if (i < count) {
            shares += ShareEntry(netName = netName, type = types[i])
          }
        }
      }
    }

    // [out] DWORD* TotalEntries
    readInt()
    // [in, out, unique] DWORD* ResumeHandle
    val resumeRefId = readInt()
    val nextResumeHandle = if (resumeRefId != 0) readInt() else 0
    // NET_API_STATUS ReturnValue
    val returnValue = readInt()
    return ShareEnumPage(shares = shares, resumeHandle = nextResumeHandle, returnValue = returnValue)
  }
}
