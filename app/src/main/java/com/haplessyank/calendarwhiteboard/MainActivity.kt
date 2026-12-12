package com.haplessyank.calendarwhiteboard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.floor

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Color.White) {
                    CalendarWorkspace()
                }
            }
        }
    }
}

@Composable
private fun CalendarWorkspace() {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var selectedDate by remember { mutableStateOf<LocalDate?>(null) }

    val firstMonth = YearMonth.of(2026, 1)
    val monthCount = 12
    val monthsPerRow = 3

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(0.75f, 24f)
                    val ratio = newScale / scale
                    offset = centroid - (centroid - offset) * ratio + pan
                    scale = newScale
                }
            }
            .pointerInput(scale, offset) {
                detectTapGestures { tap ->
                    val canvasPoint = (tap - offset) / scale
                    val cellWidth = 44f
                    val cellHeight = 38f
                    val monthWidth = cellWidth * 7
                    val monthHeight = cellHeight * 7 + 34f
                    val gap = 24f
                    val col = floor(canvasPoint.x / (monthWidth + gap)).toInt()
                    val row = floor(canvasPoint.y / (monthHeight + gap)).toInt()
                    val monthIndex = row * monthsPerRow + col
                    if (monthIndex in 0 until monthCount && col in 0 until monthsPerRow && row >= 0) {
                        val localX = canvasPoint.x - col * (monthWidth + gap)
                        val localY = canvasPoint.y - row * (monthHeight + gap) - 34f
                        val weekday = floor(localX / cellWidth).toInt()
                        val week = floor(localY / cellHeight).toInt()
                        val month = firstMonth.plusMonths(monthIndex.toLong())
                        val firstOffset = month.atDay(1).dayOfWeek.value % 7
                        val day = week * 7 + weekday - firstOffset + 1
                        if (localX >= 0f && localX < monthWidth &&
                            localY >= 0f && localY < cellHeight * 6 &&
                            day in 1..month.lengthOfMonth()
                        ) {
                            selectedDate = month.atDay(day)
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val native = drawContext.canvas.nativeCanvas
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.BLACK
                textSize = 13f
            }
            val linePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.LTGRAY
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 1f
            }
            val cellPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.DKGRAY
                textSize = 11f
            }
            val selectedFillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(222, 238, 255)
                style = android.graphics.Paint.Style.FILL
            }
            val selectedBorderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(25, 105, 190)
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 2.5f
            }

            native.save()
            native.translate(offset.x, offset.y)
            native.scale(scale, scale)

            val cellW = 44f
            val cellH = 38f
            val monthW = cellW * 7
            val monthH = cellH * 7 + 34f
            val gap = 24f

            for (index in 0 until monthCount) {
                val month = firstMonth.plusMonths(index.toLong())
                val col = index % monthsPerRow
                val row = index / monthsPerRow
                val left = col * (monthW + gap)
                val top = row * (monthH + gap)

                paint.textSize = 17f
                native.drawText(
                    month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + month.year,
                    left,
                    top + 20f,
                    paint
                )
                paint.textSize = 10f
                val weekdays = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
                weekdays.forEachIndexed { dayIndex, label ->
                    native.drawText(label, left + dayIndex * cellW + 3f, top + 31f, cellPaint)
                }

                for (week in 0 until 6) {
                    for (dayCol in 0 until 7) {
                        val x = left + dayCol * cellW
                        val y = top + 34f + week * cellH
                        native.drawRect(x, y, x + cellW, y + cellH, linePaint)
                    }
                }

                val firstDayOffset = month.atDay(1).dayOfWeek.value % 7
                for (day in 1..month.lengthOfMonth()) {
                    val slot = firstDayOffset + day - 1
                    val dayCol = slot % 7
                    val week = slot / 7
                    val cellLeft = left + dayCol * cellW
                    val cellTop = top + 34f + week * cellH

                    if (selectedDate == month.atDay(day)) {
                        native.drawRect(
                            cellLeft + 0.8f,
                            cellTop + 0.8f,
                            cellLeft + cellW - 0.8f,
                            cellTop + cellH - 0.8f,
                            selectedFillPaint
                        )
                        native.drawRect(
                            cellLeft + 0.8f,
                            cellTop + 0.8f,
                            cellLeft + cellW - 0.8f,
                            cellTop + cellH - 0.8f,
                            selectedBorderPaint
                        )
                    }

                    native.drawText(
                        day.toString(),
                        cellLeft + 4f,
                        cellTop + 13f,
                        cellPaint
                    )
                }
            }
            native.restore()
        }

        selectedDate?.let { date ->
            val dateLabel = date.format(
                DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.getDefault())
            )
            Text(
                text = "Selected: $dateLabel",
                fontSize = 12.sp,
                color = Color.Black
            )
        }
    }
}
