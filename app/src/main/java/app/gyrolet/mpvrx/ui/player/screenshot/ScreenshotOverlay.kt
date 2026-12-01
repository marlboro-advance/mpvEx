// SPDX-License-Identifier: AGPL-3.0-or-later

package app.gyrolet.mpvrx.ui.player.screenshot

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF

internal fun compositeScreenshotOverlay(
  frame: Bitmap,
  overlay: Bitmap,
  picture: Rect,
) {
  val visiblePicture = Rect(picture)
  if (!visiblePicture.intersect(0, 0, overlay.width, overlay.height)) return

  val canvas = Canvas(frame)
  val paint = Paint(Paint.FILTER_BITMAP_FLAG)
  val scaleX = frame.width.toFloat() / picture.width()
  val scaleY = frame.height.toFloat() / picture.height()
  val left = (visiblePicture.left - picture.left) * scaleX
  val right = (visiblePicture.right - picture.left) * scaleX

  fun draw(
    source: OverlayBand,
    destination: OverlayBand,
  ) {
    val scale = destination.height.toFloat() / source.height
    val insetX = frame.width * (1f - scale) / 2f
    canvas.drawBitmap(
      overlay,
      Rect(visiblePicture.left, source.top, visiblePicture.right, source.bottom),
      RectF(
        insetX + left * scale,
        (destination.top - picture.top) * scaleY,
        insetX + right * scale,
        (destination.bottom - picture.top) * scaleY,
      ),
      paint,
    )
  }

  if (visiblePicture.top == 0 && visiblePicture.bottom == overlay.height) {
    val band = OverlayBand(0, overlay.height)
    draw(band, band)
    return
  }

  // Keep the text above and below short transparent gaps together (e.g. two subtitle lines).
  val lineGap = maxOf(1, visiblePicture.height() / 50)
  val fitted = mutableListOf<Pair<OverlayBand, OverlayBand>>()
  for (band in overlay.findBands(visiblePicture, lineGap)) {
    var source = band
    var destination = source.fitInside(picture)
    // If moving a band into the picture would cover another one, move them together.
    while (fitted.isNotEmpty() && fitted.last().second.bottom > destination.top) {
      val previous = fitted.removeAt(fitted.lastIndex).first
      source = OverlayBand(previous.top, source.bottom)
      destination = source.fitInside(picture)
    }
    fitted.add(source to destination)
  }
  fitted.forEach { (source, destination) -> draw(source, destination) }
}

private data class OverlayBand(
  val top: Int,
  val bottom: Int,
) {
  val height: Int
    get() = bottom - top

  fun fitInside(picture: Rect): OverlayBand {
    if (top >= picture.top && bottom <= picture.bottom) return this
    val fittedHeight = minOf(height, picture.height())
    val margin = minOf(picture.height() / 50, (picture.height() - fittedHeight) / 2)
    val fittedTop =
      if (top < picture.top) picture.top + margin else picture.bottom - margin - fittedHeight
    return OverlayBand(fittedTop, fittedTop + fittedHeight)
  }
}

private fun Bitmap.findBands(
  picture: Rect,
  maxLineGap: Int,
): List<OverlayBand> =
  buildList {
    val row = IntArray(picture.width())
    var top = -1
    var bottom = -1
    for (y in 0 until height) {
      getPixels(row, 0, row.size, picture.left, y, row.size, 1)
      if (row.none { it ushr 24 != 0 }) continue
      if (top < 0 || y - bottom > maxLineGap) {
        if (top >= 0) add(OverlayBand(top, bottom))
        top = y
      }
      bottom = y + 1
    }
    if (top >= 0) add(OverlayBand(top, bottom))
  }
