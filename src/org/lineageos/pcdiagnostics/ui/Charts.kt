package org.lineageos.pcdiagnostics.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.round

/** A line of a chart: points with x and y from 0 to 1 (y grows downwards, as on the screen) and its color. */
data class UnitSeries(val points: List<Offset>, val color: Color)

private const val GRID_STEPS = 4
private const val FILL_ALPHA = 0.30f

/**
 * Bars move in steps of half a percent. Memory and battery change by a few bytes or a hundredth of a percent at
 * every reading; a change too small to see must not start an animation, which redraws the screen for a few hundred
 * milliseconds at the panel's refresh rate (#351).
 */
private const val BAR_STEPS = 200f

private fun roundToBarStep(fraction: Float): Float = round(fraction.coerceIn(0f, 1f) * BAR_STEPS) / BAR_STEPS

/**
 * Lines over time on a light grid, with the value axis on the left ([axisLabels], top to bottom) and the time
 * axis below ([timeLabels], oldest first). Each line is a smooth curve over a fill that fades out downwards.
 */
@Composable
fun AreaChart(
    series: List<UnitSeries>,
    axisLabels: List<String>,
    timeLabels: List<String>,
    modifier: Modifier = Modifier,
    height: Dp = 200.dp,
) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val labelStyle = MaterialTheme.typography.labelSmall.tabular()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.fillMaxWidth()) {
        Column(Modifier.height(height).padding(end = 10.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
            axisLabels.forEach { Text(it, style = labelStyle, color = labelColor) }
        }
        Column(Modifier.weight(1f)) {
            // The plot's top and bottom lines sit at the middle of the first and last axis label.
            Canvas(Modifier.fillMaxWidth().height(height).padding(vertical = 8.dp)) {
                drawGrid(grid)
                series.forEach { drawSmoothSeries(it.points, it.color, 2.5.dp.toPx()) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                timeLabels.forEach { Text(it, style = labelStyle, color = labelColor) }
            }
        }
    }
}

private fun DrawScope.drawGrid(color: Color) {
    val stroke = 1.dp.toPx()
    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
    (0..GRID_STEPS).forEach { step ->
        val y = size.height * step / GRID_STEPS
        // The baseline is solid, the lines above it dashed and fainter.
        val isBaseline = step == GRID_STEPS
        drawLine(
            color.copy(alpha = 1f.takeIf { isBaseline } ?: 0.6f),
            Offset(0f, y),
            Offset(size.width, y),
            strokeWidth = stroke,
            pathEffect = dash.takeUnless { isBaseline },
        )
    }
}

/** Draws [points] as a smooth line with a fill under it that fades from the line's color to transparent. */
fun DrawScope.drawSmoothSeries(points: List<Offset>, color: Color, strokeWidth: Float, fillAlpha: Float = FILL_ALPHA) {
    val scaled = points.map { Offset(it.x * size.width, it.y * size.height) }
    val first = scaled.firstOrNull() ?: return
    val line = buildSmoothPath(scaled)
    val area = Path().apply {
        addPath(line)
        lineTo(scaled.last().x, size.height)
        lineTo(first.x, size.height)
        close()
    }
    drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = fillAlpha), color.copy(alpha = 0f)), startY = 0f, endY = size.height))
    drawPath(line, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A curve through [points]: each segment's control points sit halfway across it, so the curve never overshoots. */
private fun buildSmoothPath(points: List<Offset>): Path = Path().apply {
    moveTo(points.first().x, points.first().y)
    points.zipWithNext().forEach { (from, to) ->
        val middle = (from.x + to.x) / 2f
        cubicTo(middle, from.y, middle, to.y, to.x, to.y)
    }
}

/** A small chart without axes, for a stat card. */
@Composable
fun Sparkline(points: List<Offset>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(40.dp)) { drawSmoothSeries(points, color, 2.dp.toPx(), fillAlpha = 0.24f) }
}

/** A series' color dot, its name and its current value, on a pill. */
@Composable
fun LegendChip(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(PILL_SHAPE).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 12.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge.tabular(), fontWeight = FontWeight.SemiBold)
    }
}

/** A rounded bar on its track, filled up to [fraction]; it glides when the value changes by a visible step. */
@Composable
fun UsagePill(fraction: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, height: Dp = 10.dp) {
    val shown by animateFloatAsState(roundToBarStep(fraction), label = "usage")
    Box(modifier.fillMaxWidth().height(height).clip(PILL_SHAPE).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        Box(Modifier.fillMaxWidth(shown).fillMaxHeight().clip(PILL_SHAPE).background(color))
    }
}

/** A bar split in segments, each [fractions] wide, in [colors]; the rest is the track. */
@Composable
fun SegmentedPill(fractions: List<Float>, colors: List<Color>, modifier: Modifier = Modifier, height: Dp = 14.dp) {
    Row(
        modifier.fillMaxWidth().height(height).clip(PILL_SHAPE).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        fractions.zip(colors).forEach { (fraction, color) ->
            val shown by animateFloatAsState(roundToBarStep(fraction), label = "segment")
            // A zero weight is not allowed: an empty segment keeps a sliver that the track's color hides.
            Box(Modifier.weight(shown.coerceAtLeast(MIN_WEIGHT)).fillMaxHeight().background(color.copy(alpha = 1f.takeIf { shown > MIN_WEIGHT } ?: 0f)))
        }
        val rest = 1f - fractions.sum()
        Box(Modifier.weight(rest.coerceAtLeast(MIN_WEIGHT)).fillMaxHeight())
    }
}

private const val MIN_WEIGHT = 0.0001f
