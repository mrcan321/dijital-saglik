package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_MINUTE

private val AXIS_WIDTH = 56.dp
private val LABEL_HEIGHT = 20.dp
private val MAX_BAR_WIDTH = 24.dp

private fun PointerInputScope.columnAt(x: Float, count: Int): Int =
    (x / (size.width - AXIS_WIDTH.toPx()) * count).toInt().coerceIn(0, count - 1)

/** Süre ekseninin çizgileri: en çok üç, yuvarlak değerlerde. */
fun minuteTicks(max: Long): List<Long> = ticks(max, listOf(5, 10, 15, 30, 60, 120, 180, 240, 360, 480).map { it * MILLIS_PER_MINUTE })

fun countTicks(max: Long): List<Long> = ticks(max, listOf(1, 2, 5, 10, 20, 50, 100, 200, 500, 1000))

private fun ticks(max: Long, steps: List<Long>): List<Long> {
    val step = steps.firstOrNull { it * 3 >= max } ?: ((max + 2) / 3)
    return (1..3L).map { it * step }.let { all -> all.take(all.count { it < max } + 1) }
}

/**
 * Tek seriden oluşan çubuk grafik. Çubuğa dokununca değeri yazılır; ekran okuyucu bütün değerleri okur.
 *
 * @param values veri olmayan yerde `null`
 * @param axisLabels yalnızca yazılacak olanlar
 * @param names dokununca ve ekran okuyucuda kullanılan adlar
 */
@Composable
fun ColumnChart(
    values: List<Long?>,
    axisLabels: List<String?>,
    names: List<String>,
    title: String,
    ticks: (max: Long) -> List<Long>,
    format: (Long) -> String,
) {
    var selected by remember(values) { mutableStateOf<Int?>(null) }
    val color = if (isSystemInDarkTheme()) Color(0xFF35A88A) else Color(0xFF0B7D63)
    val faded = color.copy(alpha = 0.35f)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelSmall
    val measurer = rememberTextMeasurer()
    val lines = ticks(values.maxOf { it ?: 0 }.coerceAtLeast(1))

    fun describe(index: Int) = "${names[index]}: ${values[index]?.let(format) ?: "veri yok"}"

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            selected?.let(::describe) ?: "Değerini görmek için çubuğa dokun.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected == null) ink else MaterialTheme.colorScheme.onSurface,
        )
        Canvas(
            Modifier.fillMaxWidth().height(150.dp)
                .semantics { contentDescription = "$title. " + values.indices.joinToString(". ", transform = ::describe) }
                .pointerInput(values) {
                    detectTapGestures { offset -> selected = columnAt(offset.x, values.size).takeIf { it != selected } }
                }
                .pointerInput(values) {
                    detectHorizontalDragGestures { change, _ -> selected = columnAt(change.position.x, values.size) }
                },
        ) {
            val plotWidth = size.width - AXIS_WIDTH.toPx()
            val baseline = size.height - LABEL_HEIGHT.toPx()
            val top = 8.dp.toPx()
            fun y(value: Long) = baseline - (baseline - top) * value / lines.last()

            (listOf(0L) + lines).forEach { value ->
                drawLine(grid, Offset(0f, y(value)), Offset(plotWidth, y(value)), 1f)
                if (value > 0) {
                    val text = measurer.measure(format(value), labelStyle)
                    drawText(text, ink, Offset(size.width - text.size.width, y(value) - text.size.height / 2))
                }
            }
            val slot = plotWidth / values.size
            val width = minOf(MAX_BAR_WIDTH.toPx(), slot - 2.dp.toPx())
            values.forEachIndexed { index, value ->
                val left = slot * index + (slot - width) / 2
                if (value != null && value > 0) {
                    val radius = CornerRadius(minOf(4.dp.toPx(), width / 2, baseline - y(value)))
                    val bar = Path().apply {
                        addRoundRect(RoundRect(Rect(Offset(left, y(value)), Size(width, baseline - y(value))), topLeft = radius, topRight = radius))
                    }
                    drawPath(bar, if (selected == null || selected == index) color else faded)
                }
                axisLabels[index]?.let { label ->
                    val text = measurer.measure(label, labelStyle)
                    val x = (left + width / 2 - text.size.width / 2).coerceIn(0f, plotWidth - text.size.width)
                    drawText(text, ink, Offset(x, baseline + 4.dp.toPx()))
                }
            }
        }
    }
}
