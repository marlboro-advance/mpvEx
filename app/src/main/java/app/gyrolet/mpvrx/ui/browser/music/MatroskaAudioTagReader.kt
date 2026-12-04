/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.browser.music

import android.content.Context
import android.net.Uri
import app.gyrolet.mpvrx.utils.logging.Log
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.min

internal data class MatroskaAudioTags(
  val title: String? = null,
  val artist: String? = null,
  val album: String? = null,
  val trackNumber: Int = 0,
  val year: Int = 0,
)

/**
 * Reads Matroska/WebM EBML `Info` and `Tags` metadata directly from `.mka` / `.mkv` / `.webm`
 * files. Android's MediaStore and MediaMetadataRetriever do not parse Matroska `Tags` elements,
 * which otherwise leaves `.mka` tracks under "Unknown Artist" and missing from Albums.
 */
internal object MatroskaAudioTagReader {
  private const val TAG = "MatroskaAudioTagReader"

  private const val ID_EBML = 0x1A45DFA3L
  private const val ID_SEGMENT = 0x18538067L
  private const val ID_SEEK_HEAD = 0x114D9B74L
  private const val ID_SEEK = 0x4DBBL
  private const val ID_SEEK_ID = 0x53ABL
  private const val ID_SEEK_POSITION = 0x53ACL
  private const val ID_INFO = 0x1549A966L
  private const val ID_TITLE = 0x7BA9L
  private const val ID_TAGS = 0x1254C367L
  private const val ID_TAG = 0x7373L
  private const val ID_TARGETS = 0x63C0L
  private const val ID_TARGET_TYPE_VALUE = 0x68CAL
  private const val ID_SIMPLE_TAG = 0x67C8L
  private const val ID_TAG_NAME = 0x45A3L
  private const val ID_TAG_STRING = 0x4487L

  private const val TARGET_TRACK = 30
  private const val DEFAULT_TARGET_TYPE = 50
  private const val MAX_TOP_LEVEL_ELEMENTS = 16384
  private const val MAX_TAG_DEPTH = 4
  private const val MAX_STRING_BYTES = 16384L

  private val MATROSKA_EXTENSIONS = setOf("mka", "mkv", "mks", "mk3d", "webm")
  private val YEAR_REGEX = Regex("""^\s*(\d{4})\b""")

  fun isMatroska(
    pathOrUri: String?,
    mimeType: String? = null,
  ): Boolean {
    if (mimeType != null &&
      (mimeType.contains("matroska", ignoreCase = true) || mimeType.contains("webm", ignoreCase = true))
    ) {
      return true
    }
    val ext =
      pathOrUri
        ?.substringBefore('?')
        ?.substringBefore('#')
        ?.substringAfterLast('.', "")
        ?.lowercase()
    return ext in MATROSKA_EXTENSIONS
  }

  fun read(
    context: Context,
    uri: Uri,
    path: String? = null,
    mimeType: String? = null,
  ): MatroskaAudioTags? {
    if (!isMatroska(path ?: uri.lastPathSegment, mimeType)) return null
    val localFile = path?.toLocalFilePath()?.let(::File)?.takeIf { it.isFile && it.canRead() }
    return try {
      if (localFile != null) {
        FileInputStream(localFile).channel.use { readChannel(it) }
      } else {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
          FileInputStream(descriptor.fileDescriptor).channel.use { readChannel(it) }
        }
      }
    } catch (error: IOException) {
      Log.w(TAG, "Could not read Matroska tags for $uri", error)
      null
    } catch (error: SecurityException) {
      Log.w(TAG, "Matroska file not accessible for $uri", error)
      null
    } catch (error: IllegalArgumentException) {
      Log.w(TAG, "Could not open Matroska file for $uri", error)
      null
    }
  }

  private fun readChannel(channel: FileChannel): MatroskaAudioTags? {
    val file = SeekableMedia(channel)
    val length = file.length()
    if (length < 16L) return null

    file.seek(0L)
    val ebmlHeader = readElementHeader(file) ?: return null
    if (ebmlHeader.id != ID_EBML) return null
    var position = ebmlHeader.dataEnd(length)

    var segmentDataOffset = -1L
    var segmentEnd = length
    while (position < length - 2) {
      file.seek(position)
      val header = readElementHeader(file) ?: return null
      val dataEnd = header.dataEnd(length)
      if (header.id == ID_SEGMENT) {
        segmentDataOffset = header.dataOffset
        segmentEnd = dataEnd
        break
      }
      if (header.size < 0 || dataEnd <= position) return null
      position = dataEnd
    }
    if (segmentDataOffset < 0 || segmentDataOffset >= segmentEnd) return null

    var infoTitle: String? = null
    var parsedTags = false
    var parsedInfo = false
    val seekTargets = mutableListOf<Pair<Long, Long>>()
    val collected = mutableListOf<ParsedSimpleTag>()

    position = segmentDataOffset
    var elementsVisited = 0
    while (position < segmentEnd - 2 && elementsVisited++ < MAX_TOP_LEVEL_ELEMENTS) {
      file.seek(position)
      val header = readElementHeader(file) ?: break
      val dataEnd = header.dataEnd(segmentEnd)
      if (dataEnd < header.dataOffset || dataEnd > segmentEnd) break

      when (header.id) {
        ID_SEEK_HEAD -> {
          if (header.size > 0) {
            parseSeekHead(file, header.dataOffset, dataEnd, segmentDataOffset, seekTargets)
          }
        }
        ID_INFO -> {
          if (header.size > 0) {
            infoTitle = parseInfoTitle(file, header.dataOffset, dataEnd) ?: infoTitle
            parsedInfo = true
          }
        }
        ID_TAGS -> {
          if (header.size > 0) {
            parseTagsElement(file, header.dataOffset, dataEnd, collected)
            parsedTags = true
          }
        }
      }

      if (parsedTags && parsedInfo) break
      if (header.size < 0 || dataEnd <= position) break
      position = dataEnd
    }

    if (!parsedTags || !parsedInfo) {
      for ((seekId, absoluteOffset) in seekTargets) {
        if (absoluteOffset !in segmentDataOffset until segmentEnd - 2) continue
        if (seekId == ID_TAGS && !parsedTags) {
          file.seek(absoluteOffset)
          val header = readElementHeader(file) ?: continue
          if (header.id == ID_TAGS && header.size > 0) {
            val dataEnd = header.dataEnd(segmentEnd)
            parseTagsElement(file, header.dataOffset, dataEnd, collected)
            parsedTags = true
          }
        } else if (seekId == ID_INFO && !parsedInfo) {
          file.seek(absoluteOffset)
          val header = readElementHeader(file) ?: continue
          if (header.id == ID_INFO && header.size > 0) {
            val dataEnd = header.dataEnd(segmentEnd)
            infoTitle = parseInfoTitle(file, header.dataOffset, dataEnd) ?: infoTitle
            parsedInfo = true
          }
        }
      }
    }

    return buildTags(collected, infoTitle)
  }

  private fun parseSeekHead(
    file: SeekableMedia,
    start: Long,
    end: Long,
    segmentDataOffset: Long,
    out: MutableList<Pair<Long, Long>>,
  ) {
    var position = start
    while (position < end - 2) {
      file.seek(position)
      val header = readElementHeader(file) ?: return
      val dataEnd = header.dataEnd(end)
      if (dataEnd < header.dataOffset || dataEnd > end) return
      if (header.id == ID_SEEK && header.size > 0) {
        var seekPos = -1L
        var seekId = -1L
        var childPos = header.dataOffset
        while (childPos < dataEnd - 2) {
          file.seek(childPos)
          val child = readElementHeader(file) ?: break
          val childEnd = child.dataEnd(dataEnd)
          if (childEnd < child.dataOffset || childEnd > dataEnd) break
          when (child.id) {
            ID_SEEK_ID -> seekId = readUnsignedInt(file, child.dataOffset, child.size) ?: seekId
            ID_SEEK_POSITION -> seekPos = readUnsignedInt(file, child.dataOffset, child.size) ?: seekPos
          }
          if (child.size < 0 || childEnd <= childPos) break
          childPos = childEnd
        }
        if ((seekId == ID_TAGS || seekId == ID_INFO) && seekPos >= 0) {
          out.add(seekId to (segmentDataOffset + seekPos))
        }
      }
      if (header.size < 0 || dataEnd <= position) return
      position = dataEnd
    }
  }

  private fun parseInfoTitle(
    file: SeekableMedia,
    start: Long,
    end: Long,
  ): String? {
    var position = start
    while (position < end - 2) {
      file.seek(position)
      val header = readElementHeader(file) ?: return null
      val dataEnd = header.dataEnd(end)
      if (dataEnd < header.dataOffset || dataEnd > end) return null
      if (header.id == ID_TITLE && header.size > 0) {
        return readString(file, header.dataOffset, header.size)?.takeIf(String::isNotBlank)
      }
      if (header.size < 0 || dataEnd <= position) return null
      position = dataEnd
    }
    return null
  }

  private fun parseTagsElement(
    file: SeekableMedia,
    start: Long,
    end: Long,
    out: MutableList<ParsedSimpleTag>,
  ) {
    var position = start
    while (position < end - 2) {
      file.seek(position)
      val header = readElementHeader(file) ?: return
      val dataEnd = header.dataEnd(end)
      if (dataEnd < header.dataOffset || dataEnd > end) return
      if (header.id == ID_TAG && header.size > 0) {
        parseTagElement(file, header.dataOffset, dataEnd, out)
      }
      if (header.size < 0 || dataEnd <= position) return
      position = dataEnd
    }
  }

  private fun parseTagElement(
    file: SeekableMedia,
    start: Long,
    end: Long,
    out: MutableList<ParsedSimpleTag>,
  ) {
    var targetTypeValue = DEFAULT_TARGET_TYPE
    val simpleTagRanges = mutableListOf<Pair<Long, Long>>()
    var position = start
    while (position < end - 2) {
      file.seek(position)
      val header = readElementHeader(file) ?: return
      val dataEnd = header.dataEnd(end)
      if (dataEnd < header.dataOffset || dataEnd > end) return
      when (header.id) {
        ID_TARGETS -> targetTypeValue = parseTargetTypeValue(file, header.dataOffset, dataEnd)
        ID_SIMPLE_TAG -> if (header.size > 0) simpleTagRanges.add(header.dataOffset to dataEnd)
      }
      if (header.size < 0 || dataEnd <= position) return
      position = dataEnd
    }
    for ((tagStart, tagEnd) in simpleTagRanges) {
      parseSimpleTag(file, tagStart, tagEnd, targetTypeValue, depth = 0, out = out)
    }
  }

  private fun parseTargetTypeValue(
    file: SeekableMedia,
    start: Long,
    end: Long,
  ): Int {
    var position = start
    while (position < end - 2) {
      file.seek(position)
      val header = readElementHeader(file) ?: return DEFAULT_TARGET_TYPE
      val dataEnd = header.dataEnd(end)
      if (dataEnd < header.dataOffset || dataEnd > end) return DEFAULT_TARGET_TYPE
      if (header.id == ID_TARGET_TYPE_VALUE && header.size in 1..8) {
        return readUnsignedInt(file, header.dataOffset, header.size)?.toInt() ?: DEFAULT_TARGET_TYPE
      }
      if (header.size < 0 || dataEnd <= position) return DEFAULT_TARGET_TYPE
      position = dataEnd
    }
    return DEFAULT_TARGET_TYPE
  }

  private fun parseSimpleTag(
    file: SeekableMedia,
    start: Long,
    end: Long,
    targetTypeValue: Int,
    depth: Int,
    out: MutableList<ParsedSimpleTag>,
  ) {
    if (depth > MAX_TAG_DEPTH) return
    var name: String? = null
    var value: String? = null
    var position = start
    while (position < end - 2) {
      file.seek(position)
      val header = readElementHeader(file) ?: return
      val dataEnd = header.dataEnd(end)
      if (dataEnd < header.dataOffset || dataEnd > end) return
      when (header.id) {
        ID_TAG_NAME -> name = readString(file, header.dataOffset, header.size)
        ID_TAG_STRING -> value = readString(file, header.dataOffset, header.size)
        ID_SIMPLE_TAG ->
          if (header.size > 0) {
            parseSimpleTag(file, header.dataOffset, dataEnd, targetTypeValue, depth + 1, out)
          }
      }
      if (header.size < 0 || dataEnd <= position) return
      position = dataEnd
    }
    val cleanName = name?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return
    val cleanValue = value?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" } ?: return
    out.add(ParsedSimpleTag(name = cleanName, value = cleanValue, targetTypeValue = targetTypeValue))
  }

  private fun buildTags(
    tags: List<ParsedSimpleTag>,
    infoTitle: String?,
  ): MatroskaAudioTags? {
    if (tags.isEmpty() && infoTitle.isNullOrBlank()) return null

    fun pickTag(vararg names: String): String? {
      for (name in names) {
        val matches = tags.filter { it.name == name }
        val trackMatch = matches.firstOrNull { it.targetTypeValue == TARGET_TRACK }?.value
        if (trackMatch != null) return trackMatch
        val anyMatch = matches.firstOrNull()?.value
        if (anyMatch != null) return anyMatch
      }
      return null
    }

    val title = pickTag("TITLE") ?: infoTitle?.takeIf { it.isNotBlank() }
    val artist =
      pickTag(
        "ARTIST",
        "ARTISTS",
        "PERFORMER",
        "ALBUM_ARTIST",
        "ALBUMARTIST",
        "ALBUM ARTIST",
        "AUTHOR",
        "COMPOSER",
      )
    val album = pickTag("ALBUM", "ALBUM_TITLE", "ALBUM TITLE")
    val trackNumber =
      pickTag("PART_NUMBER", "TRACK", "TRACKNUMBER", "TRACK_NUMBER")
        ?.substringBefore('/')
        ?.trim()
        ?.toIntOrNull()
        ?.coerceAtLeast(0)
        ?: 0
    val year =
      pickTag("YEAR", "DATE_RELEASED", "DATE", "ORIGINAL_DATE")
        ?.let { raw ->
          YEAR_REGEX
            .find(raw)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
        }?.takeIf { it in 1000..2999 }
        ?: 0

    if (title == null && artist == null && album == null && trackNumber == 0 && year == 0) {
      return null
    }
    return MatroskaAudioTags(
      title = title,
      artist = artist,
      album = album,
      trackNumber = trackNumber,
      year = year,
    )
  }

  private data class ParsedSimpleTag(
    val name: String,
    val value: String,
    val targetTypeValue: Int,
  )

  private class SeekableMedia(
    private val channel: FileChannel,
  ) {
    private val oneByte = ByteBuffer.allocate(1)

    fun length(): Long = channel.size()

    fun position(): Long = channel.position()

    fun seek(offset: Long) {
      channel.position(offset)
    }

    fun read(): Int {
      oneByte.clear()
      return if (channel.read(oneByte) == 1) oneByte.array()[0].toInt() and 0xFF else -1
    }

    fun readFully(bytes: ByteArray) {
      val buffer = ByteBuffer.wrap(bytes)
      while (buffer.hasRemaining()) {
        if (channel.read(buffer) <= 0) throw java.io.EOFException("Truncated Matroska element")
      }
    }
  }

  private fun readElementHeader(file: SeekableMedia): ElementHeader? {
    val id = readEbmlId(file) ?: return null
    val size = readEbmlSize(file) ?: return null
    return ElementHeader(
      id = id,
      size = size,
      dataOffset = file.position(),
    )
  }

  private fun readEbmlId(file: SeekableMedia): Long? {
    val first = file.read()
    if (first < 0) return null
    val length = vintLength(first).takeIf { it in 1..4 } ?: return null
    var value = first.toLong()
    repeat(length - 1) {
      val next = file.read()
      if (next < 0) return null
      value = (value shl 8) or next.toLong()
    }
    return value
  }

  private fun readEbmlSize(file: SeekableMedia): Long? {
    val first = file.read()
    if (first < 0) return null
    val length = vintLength(first).takeIf { it in 1..8 } ?: return null
    val mask = (1 shl (8 - length)) - 1
    var value = (first and mask).toLong()
    repeat(length - 1) {
      val next = file.read()
      if (next < 0) return null
      value = (value shl 8) or next.toLong()
    }
    val unknownValue = (1L shl (7 * length)) - 1L
    return if (value == unknownValue) -1L else value
  }

  private fun vintLength(firstByte: Int): Int {
    var mask = 0x80
    for (length in 1..8) {
      if ((firstByte and mask) != 0) return length
      mask = mask ushr 1
    }
    return -1
  }

  private fun readUnsignedInt(
    file: SeekableMedia,
    offset: Long,
    size: Long,
  ): Long? {
    if (size !in 1..8) return null
    val bytes = ByteArray(size.toInt())
    file.seek(offset)
    file.readFully(bytes)
    var value = 0L
    for (b in bytes) {
      value = (value shl 8) or (b.toInt() and 0xFF).toLong()
    }
    return value
  }

  private fun readString(
    file: SeekableMedia,
    offset: Long,
    size: Long,
  ): String? {
    if (size !in 1..MAX_STRING_BYTES) return null
    val bytes = ByteArray(size.toInt())
    file.seek(offset)
    file.readFully(bytes)
    return bytes.toString(Charsets.UTF_8).trim('\u0000', ' ', '\t', '\n', '\r')
  }

  private fun String.toLocalFilePath(): String? =
    when {
      startsWith("file://", ignoreCase = true) -> removePrefix("file://")
      contains("://") -> null
      else -> this
    }?.replace("%20", " ")

  private fun ElementHeader.dataEnd(parentEnd: Long): Long =
    if (size < 0) {
      parentEnd
    } else {
      min(parentEnd, dataOffset + size)
    }

  private data class ElementHeader(
    val id: Long,
    val size: Long,
    val dataOffset: Long,
  )
}
