// SPDX-License-Identifier: AGPL-3.0-or-later
package app.gyrolet.mpvrx.ui.player.controls.components.sheets

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.preferences.AudioPreferences
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.ui.components.themedSegmentedButtonColors
import app.gyrolet.mpvrx.ui.player.AutoEq
import app.gyrolet.mpvrx.ui.player.EQ_TARGET_REFERENCE_HZ
import app.gyrolet.mpvrx.ui.player.EqTargetPoint
import app.gyrolet.mpvrx.ui.player.audioInfoKhz
import app.gyrolet.mpvrx.ui.player.audioInfoNumber
import app.gyrolet.mpvrx.ui.player.controls.components.tvFocusHighlight
import app.gyrolet.mpvrx.ui.player.eqTargetResponseAt
import app.gyrolet.mpvrx.ui.theme.AppShapeScale
import app.gyrolet.mpvrx.ui.theme.spacing
import app.gyrolet.mpvrx.utils.logging.Log
import org.koin.compose.koinInject
import java.io.IOException
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private const val TAG = "HarmanTargetReference"
private const val MIN_HZ = 20.0
private const val MAX_HZ = 20_000.0
private const val LOG_SPAN = 3.0
private const val MIN_DB = -25.0
private const val MAX_DB = 15.0
private val plotHeight = 208.dp
private val frequencyGrid = listOf(20, 50, 100, 200, 500, 1_000, 2_000, 5_000, 10_000, 20_000)
private val labeledFrequencies = listOf(20, 100, 1_000, 5_000, 20_000)
private val levelGrid = listOf(-20, -10, 0, 10)

@Composable
internal fun HarmanTargetReference() {
  val context = LocalContext.current
  val preferences = koinInject<AudioPreferences>()
  val inEar by preferences.eqTargetInEar.collectAsState()
  var attempt by remember { mutableIntStateOf(0) }
  var inspectedHz by rememberSaveable { mutableDoubleStateOf(EQ_TARGET_REFERENCE_HZ) }
  val label = stringResource(if (inEar) R.string.autoeq_harman_in_ear else R.string.autoeq_harman_over_ear)

  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = AppShapeScale.largeIncreased,
    color = playerSheetSelectionColor(false),
  ) {
    Column(
      modifier = Modifier.padding(MaterialTheme.spacing.medium),
      verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.smaller),
    ) {
      Text(stringResource(R.string.autoeq_reference_target), style = MaterialTheme.typography.titleMediumEmphasized)
      SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(R.string.autoeq_harman_over_ear, R.string.autoeq_harman_in_ear).forEachIndexed { index, target ->
          val targetInEar = index == 1
          val shape = SegmentedButtonDefaults.itemShape(index, 2)
          SegmentedButton(
            selected = inEar == targetInEar,
            onClick = { preferences.eqTargetInEar.set(targetInEar) },
            shape = shape,
            modifier = Modifier.tvFocusHighlight(shape, clipToShape = false),
            colors = themedSegmentedButtonColors(),
          ) {
            Text(stringResource(target), textAlign = TextAlign.Center)
          }
        }
      }
      key(context, inEar, attempt) {
        val points by produceState<List<EqTargetPoint>?>(null) {
          value =
            try {
              AutoEq.target(context, inEar)
            } catch (error: IOException) {
              Log.w(TAG, "Unable to read the bundled target curve", error)
              emptyList()
            } catch (error: IllegalArgumentException) {
              Log.w(TAG, "Invalid bundled target curve", error)
              emptyList()
            }
        }
        val curve = points
        when {
          curve == null ->
            Box(Modifier.fillMaxWidth().height(plotHeight), contentAlignment = Alignment.Center) {
              CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
          curve.isEmpty() ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(stringResource(R.string.autoeq_reference_unavailable), color = MaterialTheme.colorScheme.error)
              TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.ui_retry)) }
            }
          else -> HarmanResponsePlot(curve, label, inspectedHz, onFrequencySelected = { inspectedHz = it })
        }
      }
      Text(
        text = stringResource(R.string.autoeq_reference_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun HarmanResponsePlot(
  points: List<EqTargetPoint>,
  label: String,
  inspectedHz: Double,
  onFrequencySelected: (Double) -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val context = LocalContext.current
  val density = LocalDensity.current
  val currentOnFrequencySelected by rememberUpdatedState(onFrequencySelected)
  val textMeasurer = rememberTextMeasurer()
  val axisStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
  val dbLabels = levelGrid.map { textMeasurer.measure(context.audioInfoNumber(it), axisStyle) }
  val hzLabels =
    labeledFrequencies.map { hz ->
      val text =
        if (hz >= 1_000) {
          stringResource(R.string.autoeq_reference_tick_k, context.audioInfoNumber(hz / 1_000))
        } else {
          context.audioInfoNumber(hz)
        }
      textMeasurer.measure(text, axisStyle)
    }
  val gap = with(density) { 6.dp.toPx() }
  val insetLeft = maxOf(dbLabels.maxOf { it.size.width } + gap, hzLabels.first().size.width / 2f)
  val insetRight = hzLabels.last().size.width / 2f
  val insetTop = with(density) { 4.dp.toPx() }
  val insetBottom = hzLabels.maxOf { it.size.height } + gap
  val firstHz = points.first().frequency.coerceAtLeast(MIN_HZ)
  val lastHz = points.last().frequency.coerceAtMost(MAX_HZ)
  val cursorHz = inspectedHz.coerceIn(firstHz, lastHz)
  val cursorDb = checkNotNull(points.eqTargetResponseAt(cursorHz))
  val frequencyText =
    if (cursorHz >= 1_000) {
      context.audioInfoKhz(cursorHz)
    } else {
      stringResource(R.string.autoeq_reference_hz, context.audioInfoNumber(cursorHz))
    }
  val gainText = context.audioInfoNumber(if (abs(cursorDb) < 0.005) 0.0 else cursorDb, fractionDigits = 2)
  val readout = stringResource(R.string.autoeq_reference_point, frequencyText, gainText)
  val chartDescription = stringResource(R.string.autoeq_reference_chart_description, label)

  Text(stringResource(R.string.autoeq_reference_level_axis), style = axisStyle)
  Box(
    Modifier
      .fillMaxWidth()
      .height(plotHeight)
      .semantics { contentDescription = chartDescription }
      .pointerInput(firstHz, lastHz, insetLeft, insetRight, insetTop, insetBottom) {
        detectTapGestures { touch ->
          val width = size.width - insetLeft - insetRight
          if (width > 0 && touch.x in insetLeft..(insetLeft + width) &&
            touch.y in insetTop..(size.height - insetBottom)
          ) {
            val fraction = (touch.x - insetLeft) / width
            val frequency = MIN_HZ * 10.0.pow(LOG_SPAN * fraction)
            currentOnFrequencySelected(frequency.roundToInt().toDouble().coerceIn(firstHz, lastHz))
          }
        }
      }.drawWithCache {
        val plot = Rect(insetLeft, insetTop, size.width - insetRight, size.height - insetBottom)
        if (plot.width <= 0 || plot.height <= 0) return@drawWithCache onDrawBehind {}

        fun x(hz: Double): Float = plot.left + (log10(hz / MIN_HZ) / LOG_SPAN).toFloat() * plot.width

        fun y(db: Double): Float = plot.top + ((MAX_DB - db) / (MAX_DB - MIN_DB)).toFloat() * plot.height

        val curve =
          Path().apply {
            moveTo(x(points.first().frequency), y(points.first().response))
            for (i in 1 until points.size) lineTo(x(points[i].frequency), y(points[i].response))
          }
        val fill =
          Path().apply {
            addPath(curve)
            lineTo(x(points.last().frequency), plot.bottom)
            lineTo(x(points.first().frequency), plot.bottom)
            close()
          }
        val gradient =
          Brush.verticalGradient(
            listOf(colors.primary.copy(alpha = 0.24f), colors.primary.copy(alpha = 0.04f)),
            startY = plot.top,
            endY = plot.bottom,
          )
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        onDrawBehind {
          val grid = colors.outlineVariant.copy(alpha = 0.65f)
          frequencyGrid.forEach { hz ->
            val at = x(hz.toDouble())
            drawLine(grid, Offset(at, plot.top), Offset(at, plot.bottom))
          }
          levelGrid.forEachIndexed { index, db ->
            val at = y(db.toDouble())
            val tick = dbLabels[index]
            drawLine(
              color = if (db == 0) colors.outline else grid,
              start = Offset(plot.left, at),
              end = Offset(plot.right, at),
            )
            drawText(tick, topLeft = Offset(plot.left - gap - tick.size.width, at - tick.size.height / 2f))
          }
          var labelEnd = -gap
          labeledFrequencies.forEachIndexed { index, hz ->
            val tick = hzLabels[index]
            val left = x(hz.toDouble()) - tick.size.width / 2f
            if (left >= labelEnd + gap) {
              drawText(tick, topLeft = Offset(left, plot.bottom + gap))
              labelEnd = left + tick.size.width
            }
          }
          val cursor = Offset(x(cursorHz), y(cursorDb))
          clipRect(plot.left, plot.top, plot.right, plot.bottom) {
            drawPath(fill, gradient)
            drawLine(colors.primary.copy(alpha = 0.45f), Offset(cursor.x, plot.top), Offset(cursor.x, plot.bottom))
            drawPath(curve, colors.primary, style = stroke)
          }
          drawCircle(colors.primary, radius = 3.5.dp.toPx(), center = cursor)
        }
      },
  )
  Text(
    text = stringResource(R.string.autoeq_reference_frequency_axis),
    modifier = Modifier.fillMaxWidth(),
    style = axisStyle,
    textAlign = TextAlign.Center,
  )
  Text(
    text = readout,
    style = MaterialTheme.typography.labelLargeEmphasized,
    color = colors.primary,
  )
}
