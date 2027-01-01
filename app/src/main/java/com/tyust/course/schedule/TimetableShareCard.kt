package com.tyust.course.schedule

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import android.content.Intent
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class TimetableShareDay(val day: Int, val label: String, val date: String)
data class TimetableSharePeriod(val period: Int, val start: String, val end: String)
data class TimetableShareBlock(
    val id: String, val name: String, val teacher: String, val location: String,
    val day: Int, val startPeriod: Int, val endPeriod: Int, val colorIndex: Int
)
data class TimetableShareCardModel(
    val title: String, val subtitle: String,
    val days: List<TimetableShareDay>, val periods: List<TimetableSharePeriod>,
    val blocks: List<TimetableShareBlock>, val showTeacher: Boolean, val showLocation: Boolean
)

/** 从课表记录与作息生成一周卡片模型；与界面共用同一份周次与调课解析。 */
object TimetableShareCardBuilder {
    private val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    fun build(
        courses: List<ScheduleCourseRecord>, base: ScheduleTimeBase?, week: Int, termLabel: String = "",
        zone: TimeZone = TimeZone.getDefault(), showWeekend: Boolean = true,
        showTeacher: Boolean = true, showLocation: Boolean = true
    ): TimetableShareCardModel? {
        val firstWeek = ScheduleDates.firstWeekDate(base?.firstWeekDate, zone) ?: return null
        if (base == null || week !in 1..ScheduleMaxWeeks) return null
        val start = ScheduleDates.date(base.firstWeekDate, week, 1, zone)?.timeInMillis ?: return null
        val end = awaitWeekEnd(start, zone)
        val order = ScheduleDates.weekDayOrder(base.firstWeekDate, showWeekend, zone)
        if (order.isEmpty()) return null
        val today = ScheduleDates.dayAt(System.currentTimeMillis(), zone)
        val startOfToday = Calendar.getInstance(zone).apply {
            timeInMillis = System.currentTimeMillis()
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val days = order.map { day ->
            val date = ScheduleDates.date(base.firstWeekDate, week, day, zone)
            val isToday = date != null && run {
                val value = (date.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                value == startOfToday
            }
            TimetableShareDay(day, dayLabels[day - 1], date?.let { "${it.get(Calendar.MONTH) + 1}/${it.get(Calendar.DAY_OF_MONTH)}" }.orEmpty() + if (isToday) " 今天" else "")
        }
        val occurrences = ScheduleOccurrenceResolver.resolve(courses, base, zone)
            .filter { it.startsAt >= start && it.startsAt < end && !it.isExam }
        val blocks = occurrences.mapNotNull { item ->
            val day = ScheduleDates.dayAt(item.startsAt, zone)
            if (day !in order) return@mapNotNull null
            val course = item.course
            TimetableShareBlock(course.id, course.name, course.teacher, course.location, day,
                course.startPeriod, course.endPeriod, ScheduleIdentity.colorIndex(course.id, 8))
        }.distinctBy { listOf(it.id, it.day, it.startPeriod, it.endPeriod) }
            .sortedWith(compareBy<TimetableShareBlock> { it.day }.thenBy { it.startPeriod }.thenBy { it.name })
        val lastPeriod = maxOf(blocks.maxOfOrNull { it.endPeriod } ?: 0,
            base.periodStarts.keys.maxOrNull() ?: 0).coerceIn(1, 16)
        val periods = (1..lastPeriod).map { period ->
            TimetableSharePeriod(period, base.periodStarts[period].orEmpty(), base.periodEnds[period].orEmpty())
        }
        val title = "第 $week 周课表"
        val subtitle = listOf(termLabel.takeIf(String::isNotBlank), "共 ${blocks.size} 节").filterNotNull().joinToString(" · ")
        return TimetableShareCardModel(title, subtitle, days, periods, blocks, showTeacher, showLocation)
    }

    private fun awaitWeekEnd(start: Long, zone: TimeZone): Long =
        (Calendar.getInstance(zone).apply { timeInMillis = start; add(Calendar.DAY_OF_YEAR, 7) }).timeInMillis

    /** 兼容测试与旧入口：仅解析锚点，不依赖当前时间。 */
    internal fun anchorDate(base: ScheduleTimeBase?, zone: TimeZone = TimeZone.getDefault()): Calendar? =
        ScheduleDates.firstWeekDate(base?.firstWeekDate, zone)
}

object TimetableShareCardRenderer {
    private val palette = listOf(
        0xFF5C6BC0, 0xFF42A5F5, 0xFF66BB6A, 0xFFFFA726,
        0xFFAB47BC, 0xFFEF5350, 0xFF26C6DA, 0xFF8D6E63
    ).map { it.toInt() }

    fun render(model: TimetableShareCardModel, width: Int = 1080, density: Float = 2.625f): Bitmap {
        val pad = 44f
        val titleSize = 44f
        val subtitleSize = 22f
        val dayHeader = 60f
        val rowHeight = 78f
        val timeWidth = 96f
        val gap = 8f
        val headerHeight = 148f
        val footerHeight = 52f
        val gridHeight = model.periods.size * rowHeight
        val height = (pad + headerHeight + dayHeader + gridHeight + footerHeight + pad).toInt().coerceAtLeast(320)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFFF2F5FA.toInt())

        fun paint(size: Float, color: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val titlePaint = paint(titleSize, 0xFF1D2433.toInt(), true)
        val subtitlePaint = paint(subtitleSize, 0xFF6B7280.toInt())
        val dayPaint = paint(24f, 0xFF1D2433.toInt(), true)
        val dayDatePaint = paint(17f, 0xFF6B7280.toInt())
        val timePaint = paint(18f, 0xFF6B7280.toInt())
        val blockTitle = paint(23f, 0xFFFFFFFF.toInt(), true)
        val blockSub = paint(17f, 0xD9FFFFFF.toInt())
        val line = paint(1f, 0xFFE2E8F0.toInt())

        canvas.drawText(model.title, pad, pad + titleSize, titlePaint)
        if (model.subtitle.isNotBlank()) canvas.drawText(model.subtitle, pad, pad + titleSize + 34f, subtitlePaint)

        val gridTop = pad + headerHeight
        val timeLeft = pad
        val gridLeft = pad + timeWidth
        val gridWidth = width - pad - gridLeft
        val colWidth = gridWidth / model.days.size
        val gridBottom = gridTop + dayHeader + gridHeight

        // 表头日期
        model.days.forEachIndexed { index, day ->
            val center = gridLeft + colWidth * index + colWidth / 2f
            drawCentered(canvas, day.label, center, gridTop + 24f, dayPaint)
            if (day.date.isNotBlank()) drawCentered(canvas, day.date, center, gridTop + 48f, dayDatePaint)
        }
        // 节次时间
        model.periods.forEachIndexed { index, period ->
            val top = gridTop + dayHeader + index * rowHeight
            drawCentered(canvas, period.period.toString(), timeLeft + timeWidth / 2f, top + rowHeight / 2f - 2f, dayPaint)
            if (period.start.isNotBlank()) drawCentered(canvas, period.start, timeLeft + timeWidth / 2f, top + rowHeight / 2f + 18f, timePaint)
        }
        // 网格线
        for (i in 0..model.days.size) {
            val x = gridLeft + colWidth * i
            canvas.drawLine(x, gridTop + dayHeader, x, gridBottom, line)
        }
        for (i in 0..model.periods.size) {
            val y = gridTop + dayHeader + i * rowHeight
            canvas.drawLine(gridLeft, y, width - pad, y, line)
        }
        // 课程块（同一格重叠时并排显示）
        val blocks = model.blocks.filter { block ->
            val dayIndex = model.days.indexOfFirst { it.day == block.day }
            val startIndex = model.periods.indexOfFirst { it.period == block.startPeriod }
            val endIndex = model.periods.indexOfLast { it.period == block.endPeriod }
            dayIndex >= 0 && startIndex >= 0 && endIndex >= startIndex
        }
        val lanes = computeLanes(blocks)
        blocks.forEach { block ->
            val dayIndex = model.days.indexOfFirst { it.day == block.day }
            val startIndex = model.periods.indexOfFirst { it.period == block.startPeriod }
            val endIndex = model.periods.indexOfLast { it.period == block.endPeriod }
            val lane = lanes[block] ?: (0 to 1)
            val cellLeft = gridLeft + colWidth * dayIndex + gap / 2f
            val cellWidth = colWidth - gap
            val laneWidth = cellWidth / lane.second
            val left = cellLeft + laneWidth * lane.first
            val top = gridTop + dayHeader + startIndex * rowHeight + gap / 2f
            val bottom = gridTop + dayHeader + (endIndex + 1) * rowHeight - gap / 2f
            val rect = RectF(left + 2f, top, left + laneWidth - 2f, bottom)
            val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette[block.colorIndex % palette.size] }
            canvas.drawRoundRect(rect, 14f, 14f, blockPaint)
            val textLeft = rect.left + 10f
            val maxWidth = rect.width() - 20f
            var baseline = rect.top + 27f
            val lines = buildList {
                add(block.name to blockTitle)
                if (model.showTeacher && block.teacher.isNotBlank()) add(block.teacher to blockSub)
                if (model.showLocation && block.location.isNotBlank()) add(block.location to blockSub)
            }
            for ((text, textPaint) in lines) {
                if (baseline > rect.bottom - 6f) break
                val fitted = ellipsize(text, textPaint, maxWidth)
                if (fitted.isNotEmpty()) { canvas.drawText(fitted, textLeft, baseline, textPaint); baseline += 23f }
            }
        }
        val footer = paint(18f, 0xFF9CA3AF.toInt())
        canvas.drawText("教务助手 · 课表分享", pad, height - pad + 8f, footer)
        return bitmap
    }

    private fun computeLanes(blocks: List<TimetableShareBlock>): Map<TimetableShareBlock, Pair<Int, Int>> {
        val result = mutableMapOf<TimetableShareBlock, Pair<Int, Int>>()
        blocks.groupBy { it.day }.values.forEach { dayBlocks ->
            val sorted = dayBlocks.sortedWith(compareBy<TimetableShareBlock> { it.startPeriod }.thenBy { it.endPeriod })
            var clusterStart = 0
            while (clusterStart < sorted.size) {
                var clusterEnd = clusterStart
                var maxEnd = sorted[clusterStart].endPeriod
                while (clusterEnd + 1 < sorted.size && sorted[clusterEnd + 1].startPeriod <= maxEnd) {
                    clusterEnd++; maxEnd = maxOf(maxEnd, sorted[clusterEnd].endPeriod)
                }
                val cluster = sorted.subList(clusterStart, clusterEnd + 1)
                val laneEnds = mutableListOf<Int>()
                val assigned = mutableListOf<Pair<TimetableShareBlock, Int>>()
                cluster.forEach { block ->
                    val free = laneEnds.indexOfFirst { it < block.startPeriod }
                    val laneIndex = if (free >= 0) free else laneEnds.size.also { laneEnds.add(0) }
                    laneEnds[laneIndex] = block.endPeriod
                    assigned += block to laneIndex
                }
                val lanes = laneEnds.size.coerceAtLeast(1)
                assigned.forEach { (block, index) -> result[block] = index to lanes }
                clusterStart = clusterEnd + 1
            }
        }
        return result
    }

    private fun drawCentered(canvas: Canvas, text: String, centerX: Float, baseline: Float, paint: Paint) {
        canvas.drawText(text, centerX - paint.measureText(text) / 2f, baseline, paint)
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 0 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) end--
        return if (end == 0) "" else text.substring(0, end) + ellipsis
    }
}

internal object TimetableShareCardSharer {
    fun writeAndShare(context: Context, bitmap: Bitmap) {
        val directory = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(directory, "课表_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())}.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "分享课表卡片"))
    }
}
