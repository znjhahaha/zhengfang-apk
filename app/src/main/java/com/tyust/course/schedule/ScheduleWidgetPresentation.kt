package com.tyust.course.schedule

import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.tyust.course.R
import com.tyust.course.manager.AppThemeCoordinator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class ScheduleWidgetAction { Today, Course, Login, Sync, Calendar }

internal data class ScheduleWidgetCourse(
    val occurrence: ScheduleOccurrence,
    val status: String,
    val name: String,
    val location: String,
    val time: String,
    val dateLabel: String
) {
    val course get() = occurrence.course
}

/** Structured fields shared by every widget size; prediction never guesses unknown teaching weeks. */
internal data class ScheduleWidgetState(
    val snapshot: ScheduleSnapshot?, val agenda: ScheduleAgenda?, val now: Long,
    val heading: String, val date: String,
    val primary: ScheduleWidgetCourse?, val secondary: ScheduleWidgetCourse?,
    val message: String?, val actionLabel: String, val action: ScheduleWidgetAction, val summary: String,
    /** Base instant for the countdown style: the next boundary (class start or class end). */
    val countdownAt: Long? = null, val countdownLabel: String = "",
    /** 明日课程：只有打开“显示明日课表”外观点才会渲染，默认不展示。 */
    val tomorrow: List<ScheduleWidgetCourse> = emptyList(), val tomorrowDate: String = "",
    val tomorrowSummary: String = "",
    /** 当天课表状态有效（缓存/开学日期/周次/节次时间都没问题），可以安全展示明日课程。 */
    val allowTomorrow: Boolean = false
) {
    val title get() = primary?.name ?: message.orEmpty()
    companion object {
        fun from(snapshot: ScheduleSnapshot?, now: Long, zone: TimeZone = TimeZone.getDefault(),
                 exams: List<com.tyust.course.study.ExamRecord> = emptyList()): ScheduleWidgetState {
            fun format(pattern: String, time: Long) = SimpleDateFormat(pattern, Locale.CHINA).apply { timeZone = zone }.format(Date(time))
            val date = format("M月d日 E", now)
            fun empty(message: String, label: String, action: ScheduleWidgetAction, agenda: ScheduleAgenda? = null) =
                ScheduleWidgetState(snapshot, agenda, now, "今日课表", date, null, null, message, label, action, "")
            if (snapshot == null) return empty("登录后查看课表", "去登录", ScheduleWidgetAction.Login)
            val dayStart = Calendar.getInstance(zone).apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val tomorrowCalendar = (dayStart.clone() as Calendar).apply { add(Calendar.DATE, 1) }
            val tomorrowStart = tomorrowCalendar.timeInMillis
            val dayAfterStart = (tomorrowCalendar.clone() as Calendar).apply { add(Calendar.DATE, 1) }.timeInMillis
            val courses = ScheduleAgenda.calculate(snapshot.courses, snapshot.timeBase, now, zone)
            val relevant = exams.asSequence().filter { it.termId == snapshot.term }
                .mapNotNull { ScheduleWidgetExams.occurrence(it, zone) }
                .filter { it.startsAt in dayStart.timeInMillis until dayAfterStart }.toList()
            val agenda = ScheduleWidgetExams.merge(courses, relevant, now, tomorrowStart)
            if (relevant.isEmpty()) {
                if (!snapshot.hasCache && snapshot.courses.isEmpty()) return empty("还没有本地课表", "同步课表", ScheduleWidgetAction.Sync, agenda)
                if (agenda.needsCalendar) return empty("请设置开学日期", "去设置", ScheduleWidgetAction.Calendar, agenda)
            }
            val tomorrowDate = format("M月d日 E", tomorrowStart)
            fun row(item: ScheduleOccurrence, status: String): ScheduleWidgetCourse {
                val dateLabel = when (format("yyyy-MM-dd", item.startsAt)) {
                    format("yyyy-MM-dd", now) -> ""
                    format("yyyy-MM-dd", tomorrowStart) -> "明天"
                    else -> format("M/d", item.startsAt)
                }
                return ScheduleWidgetCourse(item, status, item.course.name, item.course.location.ifBlank { "教室待定" },
                    "${format("HH:mm", item.startsAt)}–${format("HH:mm", item.endsAt)}", dateLabel)
            }
            // Only real expanded occurrences, never guessed teaching weeks; rendered only when the
            // per-widget “显示明日课表” option is on.
            val tomorrowRows = agenda.upcoming
                .filter { it.startsAt >= tomorrowStart && it.startsAt < dayAfterStart }
                .map { row(it, "明天") }
            val todayUnit = if (agenda.today.any { it.isExam }) "项" else "堂"
            val tomorrowUnit = if (tomorrowRows.any { it.occurrence.isExam }) "项" else "堂"
            val tomorrowSummary = if (tomorrowRows.isEmpty()) "明日无课" else "明日 ${tomorrowRows.size} $tomorrowUnit"
            // A daily widget must not fill an empty slot with another day's lesson.
            // Keep the agenda's cross-day prediction for other consumers and refresh at midnight.
            val upcomingToday = agenda.today.filter { it.startsAt > now }
            val current = agenda.current.firstOrNull()
            val primary = current ?: upcomingToday.firstOrNull()
            if (primary == null) {
                if (relevant.isEmpty() && snapshot.courses.any { !ScheduleWeeks.parse(it.weeks).valid })
                    return empty("课程周次待核对", "查看课表", ScheduleWidgetAction.Today, agenda)
                val hasMissingTime = snapshot.courses.any { snapshot.timeBase.periodStarts[it.startPeriod].isNullOrBlank() ||
                    snapshot.timeBase.periodEnds[it.endPeriod].isNullOrBlank() }
                if (relevant.isEmpty() && hasMissingTime) return empty("请补全节次时间", "去设置", ScheduleWidgetAction.Calendar, agenda)
                return ScheduleWidgetState(snapshot, agenda, now,
                    if (agenda.today.isEmpty()) "今天无课" else "今日已结束", date, null, null,
                    if (agenda.today.isEmpty()) "今天没有课程" else "今日课程已结束",
                    "查看课表", ScheduleWidgetAction.Today,
                    if (agenda.today.isEmpty()) "" else "今日 ${agenda.today.size} $todayUnit · 全部结束",
                    tomorrow = tomorrowRows, tomorrowDate = tomorrowDate, tomorrowSummary = tomorrowSummary,
                    allowTomorrow = true)
            }
            val secondary = when {
                current == null -> upcomingToday.getOrNull(1)
                current.isExam -> agenda.current.getOrNull(1) ?: upcomingToday.firstOrNull()
                else -> upcomingToday.firstOrNull()
            }
            val heading = when {
                agenda.today.isEmpty() -> "今天无课"
                agenda.remaining(now) == 0 -> "今日已结束"
                else -> "今日课表"
            }
            return ScheduleWidgetState(snapshot, agenda, now, heading, date,
                row(primary, when {
                    primary.isExam -> if (current != null) "考试中" else "待考试"
                    current != null -> "正在上课"
                    else -> "下一节"
                }),
                secondary?.let { row(it, when {
                    it.startsAt <= now -> "进行中"
                    it.isExam -> "待考试"
                    current != null -> "下一节"
                    else -> "随后"
                }) },
                null, "查看课表", ScheduleWidgetAction.Today,
                "今日 ${agenda.today.size} $todayUnit · 还剩 ${agenda.remaining(now)} $todayUnit",
                countdownAt = current?.endsAt ?: primary.startsAt,
                countdownLabel = when {
                    primary.isExam -> if (current != null) "距考试结束" else "距开考"
                    current != null -> "距下课"
                    else -> "距上课"
                },
                tomorrow = tomorrowRows, tomorrowDate = tomorrowDate, tomorrowSummary = tomorrowSummary,
                allowTomorrow = true)
        }
    }
}

internal object ScheduleWidgetRenderer {
    private fun labeledName(text: String, dark: Boolean): CharSequence {
        if (!text.startsWith("【考试】")) return text
        return android.text.SpannableString(text).apply {
            val color = if (dark) 0xFFFFB59D else 0xFFAD351B
            setSpan(android.text.style.ForegroundColorSpan(color.toInt()), 0, 4, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private val courseColors = listOf(0xFF5C6BC0, 0xFF42A5F5, 0xFF66BB6A, 0xFFFFA726,
        0xFFAB47BC, 0xFFEF5350, 0xFF26C6DA, 0xFF8D6E63).map { it.toInt() }
    private fun courseColor(id: String) = courseColors[ScheduleIdentity.colorIndex(id, courseColors.size)]

    /** 今日课程结束/无课时，“显示明日课表”选项把主信息切到明日课程。 */
    private data class WidgetDisplay(
        val primary: ScheduleWidgetCourse?, val secondary: ScheduleWidgetCourse?,
        val heading: String, val date: String, val message: String?, val summary: String,
        val tomorrowMode: Boolean
    )

    private fun display(state: ScheduleWidgetState, appearance: ScheduleWidgetAppearance): WidgetDisplay {
        if (!appearance.tomorrow || !state.allowTomorrow || state.primary != null)
            return WidgetDisplay(state.primary, state.secondary, state.heading, state.date, state.message, state.summary, false)
        val first = state.tomorrow.firstOrNull()
        return WidgetDisplay(first, state.tomorrow.getOrNull(1), "今日课程结束", state.tomorrowDate,
            if (first == null) "今日课程结束 · 明日无课" else null, state.tomorrowSummary, true)
    }

    /** Use the launcher's actual size alternatives, including both legacy orientations. */
    fun responsiveViews(context: Context, state: ScheduleWidgetState, options: android.os.Bundle,
                        style: ScheduleWidgetStyle, appearance: ScheduleWidgetAppearance = ScheduleWidgetAppearance()): RemoteViews {
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            @Suppress("DEPRECATION")
            val sizes = options.getParcelableArrayList<android.util.SizeF>(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_SIZES)
                .orEmpty().filter { it.width.isFinite() && it.height.isFinite() && it.width > 0 && it.height > 0 }.distinct().take(16)
            if (sizes.isNotEmpty()) return RemoteViews(sizes.associateWith {
                views(context, state, it.width.toInt(), it.height.toInt(), style, appearance)
            })
        }
        val minW = options.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, when (style) {
            ScheduleWidgetStyle.Single -> 56
            ScheduleWidgetStyle.Grid -> 250
            else -> 130
        }).coerceAtLeast(1)
        val minH = options.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, when (style) {
            ScheduleWidgetStyle.Timeline -> 130
            ScheduleWidgetStyle.Grid -> 110
            else -> 56
        }).coerceAtLeast(1)
        val maxW = options.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minW).coerceAtLeast(minW)
        val maxH = options.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minH).coerceAtLeast(minH)
        return RemoteViews(views(context, state, maxW, minH, style, appearance), views(context, state, minW, maxH, style, appearance))
    }

    fun views(context: Context, state: ScheduleWidgetState, width: Int = 176, height: Int = 88,
              style: ScheduleWidgetStyle = ScheduleWidgetStyle.Double, appearance: ScheduleWidgetAppearance = ScheduleWidgetAppearance()): RemoteViews {
        val config = AppThemeCoordinator.wrapContext(context).resources.configuration
        val dark = config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val primaryColor = if (dark) 0xFFF1F4F8.toInt() else 0xFF1D2433.toInt()
        val secondaryColor = if (dark) 0xFFB8C2D0.toInt() else 0xFF536078.toInt()
        val accentColor = if (dark) 0xFF88BFFF.toInt() else 0xFF0069D9.toInt()
        val scale = config.fontScale.coerceAtLeast(1f)
        if (style == ScheduleWidgetStyle.Timeline)
            return timeline(context, state, width, height, scale, dark, primaryColor, secondaryColor, accentColor, appearance).also { applyAppearance(context, it, appearance, dark) }
        if (style == ScheduleWidgetStyle.Countdown)
            return countdown(context, state, width, height, scale, dark, primaryColor, secondaryColor, accentColor, appearance).also { applyAppearance(context, it, appearance, dark) }
        if (style == ScheduleWidgetStyle.Grid)
            return grid(context, state, width, height, scale, dark, primaryColor, secondaryColor, accentColor, appearance).also { applyAppearance(context, it, appearance, dark) }
        val views = RemoteViews(context.packageName, if (style == ScheduleWidgetStyle.Single) R.layout.schedule_widget_single else R.layout.schedule_widget)
        val shown = display(state, appearance)
        val two = style == ScheduleWidgetStyle.Double
        val padding = if (height < 100 || width < 100) 6 else 10
        val density = context.resources.displayMetrics.density
        views.setViewPadding(R.id.widget_root, (padding * density).toInt(), (padding * density).toInt(),
            (padding * density).toInt(), (padding * density).toInt())
        views.setInt(R.id.widget_root, "setBackgroundResource", if (dark) R.drawable.schedule_widget_dark else R.drawable.schedule_widget_light)
        val cardPadding = if (height < 80) 2 else 5
        val columnWidth = (width - padding * 2 - if (two) 9 else 0) / (if (two) 2f else 1f) - cardPadding * 2
        for (id in listOf(R.id.widget_course, R.id.widget_next)) {
            views.setInt(id, "setBackgroundResource", if (dark) R.drawable.schedule_widget_card_dark else R.drawable.schedule_widget_card_light)
            val px = (cardPadding * density).toInt(); views.setViewPadding(id, px, px, px, px)
        }
        val showTeacher = height >= 120 && columnWidth >= 100
        val fitter = ScheduleWidgetTextFitter(context, (columnWidth - 14).coerceAtLeast(1f) * density)
        val headerHeight = fitter.height(listOf(ScheduleWidgetText(shown.heading, 12f, bold = true))) + fitter.dp(2f)
        val footerHeight = fitter.height(listOf(ScheduleWidgetText(shown.summary, 12f))) + fitter.dp(6f)
        val compactTime = columnWidth + cardPadding * 2 < 116 * scale
        fun fields(item: ScheduleWidgetCourse?): List<ScheduleWidgetText> {
            val time = when {
                item == null -> "查看课表"
                compactTime -> listOf(item.dateLabel, item.time.substringBefore('–')).filter(String::isNotBlank).joinToString(" ")
                else -> listOf(item.dateLabel, item.time).filter(String::isNotBlank).joinToString(" ")
            }
            val room = item?.location.orEmpty()
            return listOf(
                ScheduleWidgetText(item?.name ?: "暂无后续", 14f, bold = true),
                ScheduleWidgetText(if (showTeacher) item?.course?.teacher?.ifBlank { "教师待定" }.orEmpty() else "", 11f, margin = 2f),
                ScheduleWidgetText(time, 11f, margin = 3f, singleLine = true),
                ScheduleWidgetText(room, 11f, margin = 2f)
            )
        }
        val required = listOfNotNull(shown.primary, shown.secondary.takeIf { two }).map(::fields)
        var showHeader = height >= 154 * scale && width >= 150 * scale
        var showFooter = shown.primary != null && height >= 232 * scale && width >= 160 * scale
        fun bodyPixels() = fitter.dp((height - padding * 2 - cardPadding * 2).toFloat()) -
            (if (showHeader) headerHeight else 0) - (if (showFooter) footerHeight else 0)
        // Optional labels yield their space before any required text is made smaller.
        if (required.any { !fitter.fits(it, bodyPixels()) }) showFooter = false
        if (required.any { !fitter.fits(it, bodyPixels()) }) showHeader = false
        val bodyHeight = bodyPixels()
        val separateTargets = two
        views.setTextViewText(R.id.widget_heading, shown.heading)
        views.setTextViewText(R.id.widget_date, shown.date)
        views.visible(R.id.widget_header, showHeader)
        views.visible(R.id.widget_date, width >= 260 * scale)
        views.visible(R.id.widget_courses, shown.primary != null)
        views.visible(R.id.widget_empty, shown.primary == null)
        views.visible(R.id.widget_next, two)
        views.visible(R.id.widget_separator, two)
        views.visible(R.id.widget_footer, showFooter)
        views.setTextViewText(R.id.widget_footer, shown.summary)
        views.setTextViewText(R.id.widget_message, shown.message)
        views.setTextViewText(R.id.widget_action, state.actionLabel)
        val showAction = bodyHeight >= fitter.dp(44f)
        val emptyFields = listOf(ScheduleWidgetText(shown.message.orEmpty(), 14f, bold = true),
            ScheduleWidgetText(if (showAction) state.actionLabel else "", 12f, margin = 4f))
        val emptyScale = ScheduleWidgetTextFitter(context, (width - padding * 2) * density).scale(emptyFields, bodyHeight)
        views.setInt(R.id.widget_message, "setMaxLines", Int.MAX_VALUE)
        views.setTextViewTextSize(R.id.widget_message, android.util.TypedValue.COMPLEX_UNIT_SP, 14f * emptyScale)
        views.setTextViewTextSize(R.id.widget_action, android.util.TypedValue.COMPLEX_UNIT_SP, 12f * emptyScale)
        views.visible(R.id.widget_action, showAction)
        listOf(R.id.widget_heading, R.id.widget_message, R.id.widget_name, R.id.widget_next_name).forEach { views.setTextColor(it, primaryColor) }
        listOf(R.id.widget_date, R.id.widget_location, R.id.widget_next_location, R.id.widget_footer,
            R.id.widget_teacher, R.id.widget_next_teacher)
            .forEach { views.setTextColor(it, secondaryColor) }
        listOf(R.id.widget_status, R.id.widget_next_status, R.id.widget_action, R.id.widget_time, R.id.widget_next_time)
            .forEach { views.setTextColor(it, accentColor) }
        fun row(item: ScheduleWidgetCourse?, container: Int, name: Int, teacher: Int, room: Int, time: Int, status: Int) {
            val fields = fields(item)
            val withStatus = listOf(ScheduleWidgetText(item?.status.orEmpty(), 11f, margin = 2f, singleLine = true)) + fields
            val showStatus = item != null && bodyHeight >= fitter.dp(96f * scale) && fitter.fits(withStatus, bodyHeight)
            val fit = fitter.scale(if (showStatus) withStatus else fields, bodyHeight)
            listOf(name, teacher, time, room).zip(fields).forEach { (id, field) ->
                views.setTextViewText(id, if (id == name) labeledName(field.text, dark) else field.text)
                views.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_SP, field.size * fit)
            }
            views.setTextViewText(status, item?.status.orEmpty())
            views.setTextViewTextSize(status, android.util.TypedValue.COMPLEX_UNIT_SP, 11f * fit)
            views.visible(name, true)
            views.visible(teacher, item != null && showTeacher)
            views.visible(room, item != null)
            views.visible(status, showStatus)
            views.setContentDescription(container, item?.let { "${it.dateLabel} ${it.status}，${it.name}，${it.course.teacher.ifBlank { "教师待定" }}，${it.time}，${it.location}" }
                ?: "暂无后续课程，查看完整课表")
        }
        row(shown.primary, R.id.widget_course, R.id.widget_name, R.id.widget_teacher, R.id.widget_location, R.id.widget_time, R.id.widget_status)
        row(shown.secondary, R.id.widget_next, R.id.widget_next_name, R.id.widget_next_teacher, R.id.widget_next_location, R.id.widget_next_time, R.id.widget_next_status)
        for ((id, item) in listOf(R.id.widget_course_dot to shown.primary, R.id.widget_next_dot to shown.secondary)) {
            views.visible(id, item != null)
            item?.let { views.setTextColor(id, courseColor(it.course.id)) }
        }
        val rootIntent = pending(context, state, if (style == ScheduleWidgetStyle.Single) shown.primary?.occurrence else null,
            if (shown.primary == null) state.action else ScheduleWidgetAction.Today)
        views.setOnClickPendingIntent(R.id.widget_root, rootIntent)
        views.setOnClickPendingIntent(R.id.widget_header, rootIntent)
        views.setOnClickPendingIntent(R.id.widget_course, if (style == ScheduleWidgetStyle.Single || separateTargets) pending(context, state, shown.primary?.occurrence) else rootIntent)
        views.setOnClickPendingIntent(R.id.widget_next, if (separateTargets) pending(context, state, shown.secondary?.occurrence) else rootIntent)
        views.setOnClickPendingIntent(R.id.widget_empty, pending(context, state, action = state.action))
        views.setOnClickPendingIntent(R.id.widget_action, pending(context, state, action = state.action))
        // The entire empty panel performs the same action as its label.
        views.setContentDescription(R.id.widget_empty, "${shown.message}，${state.actionLabel}")
        applyAppearance(context, views, appearance, dark)
        return views
    }

    /**
     * Countdown style: a Chronometer walks the remaining time locally, so the card stays second-accurate
     * between the app's inexact boundary refreshes. Only local cache reads happen here.
     */
    private fun countdown(context: Context, state: ScheduleWidgetState, width: Int, height: Int, scale: Float,
                          dark: Boolean, primary: Int, secondary: Int, accent: Int,
                          appearance: ScheduleWidgetAppearance): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.schedule_widget_countdown)
        val density = context.resources.displayMetrics.density
        val shown = display(state, appearance)
        val padding = if (height < 100 || width < 100) 6 else 10
        val px = (padding * density).toInt()
        views.setViewPadding(R.id.widget_root, px, px, px, px)
        views.setInt(R.id.widget_root, "setBackgroundResource", if (dark) R.drawable.schedule_widget_dark else R.drawable.schedule_widget_light)
        val cardPadding = if (height < 80) 2 else 5
        val cardPx = (cardPadding * density).toInt()
        views.setInt(R.id.widget_course, "setBackgroundResource", if (dark) R.drawable.schedule_widget_card_dark else R.drawable.schedule_widget_card_light)
        views.setViewPadding(R.id.widget_course, cardPx, cardPx, cardPx, cardPx)
        val columnWidth = (width - padding * 2 - cardPadding * 2).toFloat()
        val showTeacher = height >= 120 && columnWidth >= 100
        val fitter = ScheduleWidgetTextFitter(context, (columnWidth - 14).coerceAtLeast(1f) * density)
        val headerHeight = fitter.height(listOf(ScheduleWidgetText(shown.heading, 12f, bold = true))) + fitter.dp(2f)
        val footerHeight = fitter.height(listOf(ScheduleWidgetText(shown.summary, 12f))) + fitter.dp(6f)
        val item = shown.primary
        val compactTime = columnWidth + cardPadding * 2 < 116 * scale
        val time = when {
            item == null -> "查看课表"
            compactTime -> listOf(item.dateLabel, item.time.substringBefore('–')).filter(String::isNotBlank).joinToString(" ")
            else -> listOf(item.dateLabel, item.time).filter(String::isNotBlank).joinToString(" ")
        }
        // 明日模式倒计时到明日第一节课；课中按小节模式则按小节拆分。
        val target = when {
            item == null -> null
            shown.tomorrowMode -> ScheduleWidgetCountdownTarget(item.occurrence.startsAt,
                if (item.occurrence.isExam) "距明日开考" else ScheduleWidgetCountdown.TOMORROW_CLASS)
            item.status == "正在上课" -> ScheduleWidgetCountdown.resolve(state, appearance.segmented)
            else -> ScheduleWidgetCountdown.wholeCourse(state)
        }
        val timerText = target?.label ?: state.countdownLabel.ifBlank { ScheduleWidgetCountdown.TO_CLASS }
        val progress = ScheduleWidgetCountdown.progress(state, target)
        // The host renders the Chronometer text itself; measure its widest shape so scaling stays valid.
        val timerShape = "00:00:00"
        var showHeader = height >= 154 * scale && width >= 150 * scale
        var showFooter = item != null && height >= 232 * scale && width >= 160 * scale
        fun bodyPixels() = fitter.dp((height - padding * 2 - cardPadding * 2).toFloat()) -
            (if (showHeader) headerHeight else 0) - (if (showFooter) footerHeight else 0)
        fun showActionNow() = bodyPixels() >= fitter.dp(44f)
        fun courseFields() = listOf(
            ScheduleWidgetText(timerText, 11f, singleLine = true),
            ScheduleWidgetText(timerShape, 20f, bold = true, margin = 2f, singleLine = true),
            ScheduleWidgetText(item?.name.orEmpty(), 14f, bold = true),
            ScheduleWidgetText(if (showTeacher) item?.course?.teacher?.ifBlank { "教师待定" }.orEmpty() else "", 11f, margin = 2f),
            ScheduleWidgetText(time, 11f, margin = 3f, singleLine = true),
            ScheduleWidgetText(item?.location.orEmpty(), 11f, margin = 2f)
        )
        fun emptyFields() = listOf(ScheduleWidgetText(shown.message.orEmpty(), 14f, bold = true),
            ScheduleWidgetText(if (showActionNow()) state.actionLabel else "", 12f, margin = 4f))
        fun required() = if (item != null) courseFields() else emptyFields()
        // Optional labels yield their space before any required text is made smaller.
        if (!fitter.fits(required(), bodyPixels())) showFooter = false
        if (!fitter.fits(required(), bodyPixels())) showHeader = false
        val bodyHeight = bodyPixels()
        val showAction = item == null && showActionNow()
        val fit = fitter.scale(required(), bodyHeight)
        views.setTextViewText(R.id.widget_heading, shown.heading)
        views.setTextViewText(R.id.widget_date, shown.date)
        views.visible(R.id.widget_header, showHeader)
        views.visible(R.id.widget_date, width >= 260 * scale)
        views.visible(R.id.widget_courses, item != null)
        views.visible(R.id.widget_countdown_box, item != null && target != null)
        views.visible(R.id.widget_countdown_progress, progress != null)
        progress?.let { views.setProgressBar(R.id.widget_countdown_progress, 1000, (it * 1000).toInt().coerceIn(0, 1000), false) }
        views.visible(R.id.widget_empty, item == null)
        views.visible(R.id.widget_footer, showFooter)
        views.setTextViewText(R.id.widget_footer, shown.summary)
        views.setTextViewText(R.id.widget_message, shown.message)
        views.setTextViewText(R.id.widget_action, state.actionLabel)
        views.visible(R.id.widget_action, showAction)
        if (item == null) {
            views.setInt(R.id.widget_message, "setMaxLines", Int.MAX_VALUE)
            views.setTextViewTextSize(R.id.widget_message, android.util.TypedValue.COMPLEX_UNIT_SP, 14f * fit)
            views.setTextViewTextSize(R.id.widget_action, android.util.TypedValue.COMPLEX_UNIT_SP, 12f * fit)
        } else {
            views.setTextViewText(R.id.widget_countdown_label, timerText)
            views.setTextViewTextSize(R.id.widget_countdown_label, android.util.TypedValue.COMPLEX_UNIT_SP, 11f * fit)
            views.setTextViewTextSize(R.id.widget_countdown, android.util.TypedValue.COMPLEX_UNIT_SP, 20f * fit)
            views.setTextViewText(R.id.widget_name, labeledName(item.name, dark))
            views.setTextViewTextSize(R.id.widget_name, android.util.TypedValue.COMPLEX_UNIT_SP, 14f * fit)
            views.setTextViewText(R.id.widget_teacher, item.course.teacher.ifBlank { "教师待定" })
            views.setTextViewTextSize(R.id.widget_teacher, android.util.TypedValue.COMPLEX_UNIT_SP, 11f * fit)
            views.visible(R.id.widget_teacher, showTeacher)
            views.setTextViewText(R.id.widget_time, item.time)
            views.setTextViewTextSize(R.id.widget_time, android.util.TypedValue.COMPLEX_UNIT_SP, 11f * fit)
            views.visible(R.id.widget_time, true)
            views.setTextViewText(R.id.widget_location, item.location)
            views.setTextViewTextSize(R.id.widget_location, android.util.TypedValue.COMPLEX_UNIT_SP, 11f * fit)
            views.visible(R.id.widget_location, true)
            target?.let { deadline ->
                // Chronometer 的 base 必须换算到开机时间轴。目标已经过去时不要再启动宿主计时器：
                // 框架的 Chronometer 越过 base 后会显示 -00:01，而 RemoteViews 没有在两次刷新之间
                // 改写宿主文字的接口，所以这里直接静态渲染 00:00，等边界刷新再切换卡片状态。
                if (deadline.at - System.currentTimeMillis() > 1_000L) {
                    val uptimeBase = deadline.at - System.currentTimeMillis() + SystemClock.elapsedRealtime()
                    views.setChronometer(R.id.widget_countdown, uptimeBase, "%s", true)
                    views.setChronometerCountDown(R.id.widget_countdown, true)
                } else {
                    views.setChronometer(R.id.widget_countdown, SystemClock.elapsedRealtime(), "%s", false)
                    views.setTextViewText(R.id.widget_countdown, "00:00")
                }
            }
        }
        views.setTextColor(R.id.widget_heading, primary)
        views.setTextColor(R.id.widget_message, primary)
        views.setTextColor(R.id.widget_name, primary)
        listOf(R.id.widget_date, R.id.widget_location, R.id.widget_footer, R.id.widget_countdown_label, R.id.widget_teacher)
            .forEach { views.setTextColor(it, secondary) }
        listOf(R.id.widget_action, R.id.widget_time, R.id.widget_countdown).forEach { views.setTextColor(it, accent) }
        val rootIntent = pending(context, state, item?.occurrence)
        views.setOnClickPendingIntent(R.id.widget_root, rootIntent)
        views.setOnClickPendingIntent(R.id.widget_header, rootIntent)
        views.setOnClickPendingIntent(R.id.widget_course, rootIntent)
        views.setOnClickPendingIntent(R.id.widget_empty, pending(context, state, action = state.action))
        views.setOnClickPendingIntent(R.id.widget_action, pending(context, state, action = state.action))
        views.setContentDescription(R.id.widget_course, item?.let {
            "$timerText，${it.name}，${it.course.teacher.ifBlank { "教师待定" }}，${it.time}，${it.location}"
        } ?: "暂无课程，查看完整课表")
        views.setContentDescription(R.id.widget_empty, "${shown.message}，${state.actionLabel}")
        return views
    }

    internal fun timelineItems(state: ScheduleWidgetState, limit: Int): List<ScheduleOccurrence> {
        val today = state.agenda?.today.orEmpty()
        if (today.size <= limit) return today
        val nextIndex = today.indexOfFirst { it.endsAt > state.now }.takeIf { it >= 0 } ?: today.lastIndex
        return today.drop(nextIndex.coerceAtMost((today.size - limit).coerceAtLeast(0))).take(limit)
    }

    private fun timeline(context: Context, state: ScheduleWidgetState, width: Int, height: Int, scale: Float,
                         dark: Boolean, primary: Int, secondary: Int, accent: Int,
                         appearance: ScheduleWidgetAppearance): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.schedule_widget_timeline)
        val shown = display(state, appearance)
        val tomorrowMode = shown.tomorrowMode
        views.setInt(R.id.widget_root, "setBackgroundResource", if (dark) R.drawable.schedule_widget_dark else R.drawable.schedule_widget_light)
        views.setTextViewText(R.id.widget_heading, if (tomorrowMode) "今日课程结束" else "今日时间轴")
        views.setTextViewText(R.id.widget_date, if (tomorrowMode) state.tomorrowDate else state.date)
        views.visible(R.id.widget_date, width >= 280 * scale)
        views.setTextColor(R.id.widget_heading, primary)
        views.setTextColor(R.id.widget_date, secondary)
        views.setTextColor(R.id.widget_footer, secondary)
        views.removeAllViews(R.id.widget_timeline_rows)
        val todayDate = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(state.now))
        val next = state.agenda?.upcoming?.firstOrNull()
        val fitter = ScheduleWidgetTextFitter(context, (width - 42) * context.resources.displayMetrics.density)
        val headerHeight = fitter.height(listOf(ScheduleWidgetText(if (tomorrowMode) "今日课程结束" else "今日时间轴", 12f, bold = true))) + fitter.dp(6f)
        val footerHeight = fitter.height(listOf(ScheduleWidgetText("课表", 12f))) + fitter.dp(6f)
        var showHeader = height >= 100 * scale
        var showFooter = height >= 232 * scale
        val showStatus = width >= 320 * scale
        val tomorrowOccurrences = if (tomorrowMode) state.tomorrow.map { it.occurrence } else emptyList()
        // 段标题行实际是 12sp/14sp 两行文字加卡片内边距；按固定 40dp 预留，字体放大后会算少，
        // 行高合计超过可用高度，最后一行（地点）就会被裁掉。这里按真实文本测量。
        val sectionHeight = if (tomorrowMode) {
            fitter.height(listOf(
                ScheduleWidgetText("今日课程结束", 12f, singleLine = true),
                ScheduleWidgetText("明日课表", 14f, margin = 2f)
            )) + fitter.dp(10f)
        } else 0
        var showSection = tomorrowMode
        fun status(item: ScheduleOccurrence) = when {
            tomorrowMode -> "明天"
            state.now in item.startsAt until item.endsAt -> "进行中"
            next != null && item.course.id == next.course.id && item.startsAt == next.startsAt -> if (item.isExam) "待考试" else "下一节"
            item.endsAt <= state.now -> "已结束"
            else -> if (item.isExam) "待考试" else "待上课"
        }
        fun fields(item: ScheduleOccurrence): List<ScheduleWidgetText> {
            val itemDate = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(item.startsAt))
            val tomorrow = Calendar.getInstance().apply { timeInMillis = state.now; add(Calendar.DATE, 1) }.time
            val dateLabel = when (itemDate) {
                todayDate -> ""
                SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(tomorrow) -> "明天 "
                else -> SimpleDateFormat("M/d ", Locale.CHINA).format(Date(item.startsAt))
            }
            val time = dateLabel + SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(item.startsAt)) +
                if (width >= 250 * scale) "–" + SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(item.endsAt)) else ""
            val room = item.course.location.ifBlank { "教室待定" }
            return listOf(ScheduleWidgetText(time, 12f, singleLine = true),
                ScheduleWidgetText(item.course.name, 14f, bold = true, margin = 2f),
                ScheduleWidgetText(item.course.teacher.ifBlank { "教师待定" }, 12f, margin = 2f),
                ScheduleWidgetText(room, 12f, margin = 2f))
        }
        fun measuredFields(item: ScheduleOccurrence) = fields(item).mapIndexed { index, field ->
            if (index == 0 && showStatus) field.copy(text = "${field.text}  ${status(item)}") else field
        }
        fun available() = fitter.dp((height - 16).toFloat()) - (if (showHeader) headerHeight else 0) -
            (if (showFooter) footerHeight else 0) - (if (showSection) sectionHeight else 0)
        fun rowHeight(item: ScheduleOccurrence) = maxOf(fitter.dp(48f), fitter.height(measuredFields(item)) + fitter.dp(8f))
        fun candidates(limit: Int) = if (tomorrowMode) tomorrowOccurrences.take(limit) else timelineItems(state, limit)
        fun fittingRows(): List<ScheduleOccurrence>? {
            for (limit in 6 downTo 1) {
                val items = candidates(limit)
                if (items.isNotEmpty() && items.sumOf(::rowHeight) <= available() &&
                    items.all { fitter.fits(measuredFields(it), Int.MAX_VALUE) }) return items
            }
            return null
        }
        // Keep normal typography by showing fewer complete rows; only the smallest
        // single-row layout needs type fitting after the optional chrome is removed.
        var fitting = fittingRows()
        if (fitting == null) { showFooter = false; fitting = fittingRows() }
        if (fitting == null) { showHeader = false; fitting = fittingRows() }
        // 小尺寸下如果段标题和课程行仍然放不下，宁可省掉段标题，也不让课程行被裁掉。
        if (fitting == null) { showSection = false; fitting = fittingRows() }
        val rows = fitting ?: candidates(1)
        views.visible(R.id.widget_header, showHeader)
        views.visible(R.id.widget_footer, showFooter)
        if (!tomorrowMode && rows.firstOrNull()?.let { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(it.startsAt)) != todayDate } == true)
            views.setTextViewText(R.id.widget_heading, "接下来的课程")
        if (showSection && rows.isNotEmpty()) views.addView(R.id.widget_timeline_rows, timelineSectionRow(context, dark, primary, secondary))
        views.setOnClickPendingIntent(R.id.widget_root, pending(context, state, action = if (rows.isEmpty() && !tomorrowMode) state.action else ScheduleWidgetAction.Today))
        views.setOnClickPendingIntent(R.id.widget_header, pending(context, state))
        for (item in rows) {
            val row = RemoteViews(context.packageName, R.layout.schedule_widget_timeline_row)
            row.setInt(R.id.widget_course, "setBackgroundResource", if (dark) R.drawable.schedule_widget_card_dark else R.drawable.schedule_widget_card_light)
            val pad = (4 * context.resources.displayMetrics.density).toInt()
            row.setViewPadding(R.id.widget_course, pad, pad, pad, pad)
            val past = item.endsAt <= state.now
            val highlighted = status(item) in listOf("进行中", "下一节")
            val fields = fields(item)
            val rowPixels = if (fitting != null) rowHeight(item) else available()
            val typeFit = fitter.scale(measuredFields(item), rowPixels - fitter.dp(8f))
            listOf(R.id.widget_timeline_time, R.id.widget_name, R.id.widget_teacher, R.id.widget_location).zip(fields).forEach { (id, field) ->
                row.setTextViewText(id, if (id == R.id.widget_name) labeledName(field.text, dark) else field.text)
                row.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_SP, field.size * typeFit)
            }
            row.setTextViewTextSize(R.id.widget_status, android.util.TypedValue.COMPLEX_UNIT_SP, 12f * typeFit)
            row.setTextViewText(R.id.widget_status, status(item))
            row.setTextColor(R.id.widget_timeline_time, if (highlighted) accent else secondary)
            row.setTextColor(R.id.widget_name, if (past) secondary else primary)
            row.setTextColor(R.id.widget_location, secondary)
            row.setTextColor(R.id.widget_teacher, secondary)
            row.setTextColor(R.id.widget_status, if (highlighted) accent else secondary)
            row.setTextColor(R.id.widget_timeline_dot, courseColor(item.course.id))
            row.setInt(R.id.widget_course, "setMinimumHeight", rowPixels.coerceAtLeast(0))
            row.visible(R.id.widget_location, true)
            row.visible(R.id.widget_status, showStatus)
            row.setContentDescription(R.id.widget_course, "${fields[0].text}，${item.course.name}，${item.course.teacher.ifBlank { "教师待定" }}，${item.course.location}，${status(item)}")
            row.setOnClickPendingIntent(R.id.widget_course, if (width >= 64 && height >= 64) pending(context, state, item) else pending(context, state))
            views.addView(R.id.widget_timeline_rows, row)
        }
        views.visible(R.id.widget_timeline_rows, rows.isNotEmpty())
        views.visible(R.id.widget_empty, rows.isEmpty())
        val emptyMessage = if (tomorrowMode) "今日课程结束 · 明日无课" else state.message ?: "今天没有课程"
        views.setTextViewText(R.id.widget_message, emptyMessage)
        views.setTextViewText(R.id.widget_action, state.actionLabel)
        views.visible(R.id.widget_action, height >= 82 * scale)
        views.setTextColor(R.id.widget_message, primary)
        views.setTextColor(R.id.widget_action, accent)
        views.setOnClickPendingIntent(R.id.widget_empty, pending(context, state, action = state.action))
        views.setOnClickPendingIntent(R.id.widget_action, pending(context, state, action = state.action))
        views.setContentDescription(R.id.widget_empty, "$emptyMessage，${state.actionLabel}")
        val total = state.agenda?.today?.size ?: 0
        views.setTextViewText(R.id.widget_footer, when {
            tomorrowMode && state.tomorrow.isNotEmpty() -> "${state.tomorrowSummary} · 点按查看全部"
            tomorrowMode -> "今日课程结束 · 明日无课"
            total > rows.size -> "${state.summary.substringBefore(" · ")} · 点按查看全部"
            else -> state.summary.ifBlank { "点按查看课表" }
        })
        return views
    }

    /** 网格课程卡：课程色淡底。浅色叠在白色上，深色叠在深灰卡片色上，保证文字对比度。 */
    private fun gridTint(color: Int, dark: Boolean): Int {
        val base = if (dark) 0xFF262E3A.toInt() else 0xFFFFFFFF.toInt()
        val ratio = if (dark) 0.24f else 0.11f
        fun channel(shift: Int) = (((color shr shift) and 0xFF) * ratio + ((base shr shift) and 0xFF) * (1 - ratio)).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /**
     * 今日课程网格：头部“M.d 周X · 第N周 / 共N节课”，下方课程卡按时间先填左列、再填右列。
     * 与时间轴一样先减少卡片数量保住常规字号；放不下时依次省掉课程数、周次、头部，最后才缩小文字。
     * 课名、时间与地点始终完整显示，不会被省略号截断。
     */
    private fun grid(context: Context, state: ScheduleWidgetState, width: Int, height: Int, scale: Float,
                     dark: Boolean, primary: Int, secondary: Int, accent: Int,
                     appearance: ScheduleWidgetAppearance): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.schedule_widget_grid)
        val density = context.resources.displayMetrics.density
        val shown = display(state, appearance)
        val tomorrowMode = shown.tomorrowMode
        // 常见 4×2 只有 140–170dp 高：矮尺寸收紧上下留白，让头部加两行卡片完整放下。
        val compactHeight = height < 170 * scale
        val padding = if (width < 200) 8 else 12
        val verticalPadding = if (compactHeight) 8 else 12
        val headerGap = if (compactHeight) 4 else 6
        val cardPadding = if (compactHeight) 5 else 8
        fun px(dp: Int) = (dp * density).toInt()
        views.setViewPadding(R.id.widget_root, px(padding), px(verticalPadding), px(padding), px(verticalPadding))
        views.setViewPadding(R.id.widget_header, 0, 0, 0, px(headerGap))
        views.setInt(R.id.widget_root, "setBackgroundResource", if (dark) R.drawable.schedule_widget_dark else R.drawable.schedule_widget_light)
        views.removeAllViews(R.id.widget_grid_rows)

        // 头部：日期 · 周次（周次未知时省略），右侧为当天课程总数。
        val day = if (tomorrowMode) Calendar.getInstance().apply { timeInMillis = state.now; add(Calendar.DATE, 1) }.timeInMillis else state.now
        val week = if (tomorrowMode) ScheduleDates.weekAt(state.snapshot?.timeBase?.firstWeekDate, day) else state.agenda?.week
        val dateText = (if (tomorrowMode) "明日 " else "") + SimpleDateFormat("M.d E", Locale.CHINA).format(Date(day))
        val headingText = dateText + (week?.let { " · 第${it}周" } ?: "")
        val all = if (tomorrowMode) state.tomorrow.map { it.occurrence } else state.agenda?.today.orEmpty()
        val countText = if (all.isEmpty()) "" else if (all.any { it.isExam }) "共${all.size}项" else "共${all.size}节课"
        val headerFitter = ScheduleWidgetTextFitter(context, (width - padding * 2).coerceAtLeast(1) * density)
        fun headerFits(text: String) = headerFitter.fits(listOf(ScheduleWidgetText(text, 14f, bold = true, singleLine = true)), Int.MAX_VALUE)
        // 课程数（实际 12sp 常规）按 14sp 粗体估算，宽度只会偏大，保证头部一行放下。
        val header = listOf(headingText to countText, headingText to "", dateText to "")
            .distinct().firstOrNull { (heading, count) -> headerFits(if (count.isEmpty()) heading else "$heading\u3000\u3000$count") }
        var showHeader = header != null
        val headerHeight = header?.let { headerFitter.height(listOf(ScheduleWidgetText(it.first, 14f, bold = true))) + headerFitter.dp(headerGap.toFloat()) } ?: 0

        // 与 schedule_widget_grid_gap 的 6dp 分隔一致。
        val gap = 6
        val maxColumns = if (width >= 220 * scale) 2 else 1
        val showTeacher = height >= 220 * scale && maxColumns == 2 && width >= 320 * scale
        fun timeRange(item: ScheduleOccurrence, full: Boolean) = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(item.startsAt)) +
            if (full) " - " + SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(item.endsAt)) else ""

        /**
         * 一张卡：inline 时“时间  地点”同一行；放不下时时间单独一行、地点另起一行完整换行。
         * [height] 为常规字号下的卡片高度，[complete] 表示常规字号下每一行都不超宽。
         */
        class Card(val item: ScheduleOccurrence, val time: String, val inline: Boolean,
                   val fields: List<ScheduleWidgetText>, val height: Int, val complete: Boolean)
        class Plan(val fitter: ScheduleWidgetTextFitter, val rows: List<List<Card?>>, val heights: List<Int>) {
            val total get() = heights.sum() + fitter.dp(gap.toFloat()) * (rows.size - 1).coerceAtLeast(0)
        }
        // 卡片内容只取决于课程和列数：缓存起来，尝试不同卡片数量、去掉头部重试时都不必重新测量。
        val fitters = mutableMapOf<Int, ScheduleWidgetTextFitter>()
        val cards = mutableMapOf<Pair<Int, ScheduleOccurrence>, Card>()
        fun fitter(columns: Int) = fitters.getOrPut(columns) {
            val cardWidth = (width - padding * 2 - gap * (columns - 1)).toFloat() / columns
            // 卡片左右内边距 8dp ×2、色条 3dp、色条与文字间距 7dp。
            ScheduleWidgetTextFitter(context, (cardWidth - 26).coerceAtLeast(1f) * density)
        }
        fun card(item: ScheduleOccurrence, columns: Int): Card = cards.getOrPut(columns to item) {
            val cardFitter = fitter(columns)
            val room = item.course.location.ifBlank { "教室待定" }
            val name = ScheduleWidgetText(item.course.name, 14f, bold = true)
            val teacher = if (showTeacher) ScheduleWidgetText(item.course.teacher.ifBlank { "教师待定" }, 12f, margin = 2f) else null
            val full = timeRange(item, true)
            fun build(time: String, inline: Boolean, fields: List<ScheduleWidgetText>) = Card(item, time, inline, fields,
                cardFitter.height(fields) + cardFitter.dp(cardPadding * 2f), cardFitter.fits(fields, Int.MAX_VALUE))
            // 先试“08:00 - 09:40”，窄一点时去掉连字符两侧空格。时间和地点分开测量：
            // 地点只能用时间右边、隔 5dp 之后剩下的宽度，且必须一行放下；
            // 这一行按两者基线对齐后的实际高度计入卡片（中文教室比数字时间更高）。
            for (time in listOf(full, full.replace(" - ", "-"))) {
                val timeField = ScheduleWidgetText(time, 12f, margin = 2f, singleLine = true,
                    beside = ScheduleWidgetText(room, 12f, singleLine = true), besideGap = px(5))
                if (cardFitter.fits(listOf(timeField), Int.MAX_VALUE))
                    return@getOrPut build(time, true, listOfNotNull(name, teacher, timeField))
            }
            val time = listOf(full, full.replace(" - ", "-"))
                .firstOrNull { cardFitter.fits(listOf(ScheduleWidgetText(it, 12f, singleLine = true)), Int.MAX_VALUE) } ?: timeRange(item, false)
            build(time, false, listOfNotNull(name, teacher,
                ScheduleWidgetText(time, 12f, margin = 2f, singleLine = true), ScheduleWidgetText(room, 12f, margin = 2f)))
        }
        fun plan(items: List<ScheduleOccurrence>): Plan {
            val columns = maxColumns.coerceAtMost(items.size).coerceAtLeast(1)
            val planned = items.map { card(it, columns) }
            val rowCount = (planned.size + columns - 1) / columns
            // 先左列、后右列：上午的课在左，下午的课在右，和课表的阅读顺序一致。
            val rows = (0 until rowCount).map { row -> (0 until columns).map { column -> planned.getOrNull(column * rowCount + row) } }
            // 每行统一用最高那张卡的高度，避免各行课程卡高低不一。
            val rowHeight = planned.maxOf { it.height }
            val heights = rows.map { rowHeight }
            return Plan(fitter(columns), rows, heights)
        }
        fun candidates(limit: Int) = if (tomorrowMode) all.take(limit) else timelineItems(state, limit)
        fun available() = headerFitter.dp((height - verticalPadding * 2).toFloat()) - 2 - (if (showHeader) headerHeight else 0)
        fun fitting(): Plan? {
            for (limit in maxColumns * 4 downTo 1) {
                val items = candidates(limit)
                if (items.isEmpty()) return null
                if (items.size < limit) continue
                val plan = plan(items)
                if (plan.total <= available() && plan.rows.flatten().filterNotNull().all { it.complete }) return plan
            }
            return null
        }
        var fitted = fitting()
        // 没课时不是“放不下”：保留日期与周次头部，下方显示空状态。
        if (fitted == null && showHeader && candidates(1).isNotEmpty()) { showHeader = false; fitted = fitting() }
        // 极小尺寸：只留一张卡，按真实测量缩小字号，仍完整显示课名、时间与地点。
        val result = fitted ?: candidates(1).takeIf { it.isNotEmpty() }?.let(::plan)
        val rows = result?.rows.orEmpty()

        views.visible(R.id.widget_header, showHeader)
        views.setTextViewText(R.id.widget_heading, header?.first.orEmpty())
        views.setTextViewText(R.id.widget_grid_count, header?.second.orEmpty())
        views.visible(R.id.widget_grid_count, !header?.second.isNullOrEmpty())
        views.setTextColor(R.id.widget_heading, primary)
        views.setTextColor(R.id.widget_grid_count, secondary)
        views.setContentDescription(R.id.widget_header, listOfNotNull(header?.first, header?.second?.takeIf { it.isNotEmpty() }).joinToString("，"))
        views.setOnClickPendingIntent(R.id.widget_root, pending(context, state, action = if (rows.isEmpty() && !tomorrowMode) state.action else ScheduleWidgetAction.Today))
        views.setOnClickPendingIntent(R.id.widget_header, pending(context, state))

        if (result != null) {
            val extra = (available() - result.total).coerceAtLeast(0)
            // 多出的高度平均分给每行，但不把卡片撑得过高；剩余空间留在底部。
            val bonus = if (fitted != null) (extra / rows.size).coerceAtMost(result.fitter.dp(20f)) else 0
            rows.forEachIndexed { index, row ->
                val rowViews = RemoteViews(context.packageName, R.layout.schedule_widget_grid_row)
                val rowPixels = if (fitted != null) result.heights[index] + bonus else available()
                for (card in row) {
                    val cardViews = RemoteViews(context.packageName, R.layout.schedule_widget_grid_card)
                    cardViews.setInt(R.id.widget_course, "setMinimumHeight", rowPixels.coerceAtLeast(0))
                    cardViews.setViewPadding(R.id.widget_grid_content, px(8), px(cardPadding), px(8), px(cardPadding))
                    if (card == null) {
                        // 奇数门课时右列最后一格留空，保持左右两列同宽。
                        cardViews.setViewVisibility(R.id.widget_course, View.INVISIBLE)
                        rowViews.addView(R.id.widget_grid_row, cardViews)
                        continue
                    }
                    val item = card.item
                    val color = courseColor(item.course.id)
                    val past = !tomorrowMode && item.endsAt <= state.now
                    cardViews.setInt(R.id.widget_grid_card, "setColorFilter", gridTint(color, dark))
                    cardViews.setInt(R.id.widget_grid_card, "setImageAlpha", if (dark) 225 else 235)
                    cardViews.setInt(R.id.widget_grid_bar, "setColorFilter", color)
                    cardViews.setInt(R.id.widget_grid_bar, "setImageAlpha", if (past) 110 else 255)
                    val typeFit = if (fitted != null) 1f else result.fitter.scale(card.fields, rowPixels - result.fitter.dp(cardPadding * 2f))
                    fun text(id: Int, value: String, size: Float, textColor: Int) {
                        cardViews.setTextViewText(id, if (id == R.id.widget_name) labeledName(value, dark) else value)
                        cardViews.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_SP, size * typeFit)
                        cardViews.setTextColor(id, textColor)
                    }
                    val room = item.course.location.ifBlank { "教室待定" }
                    text(R.id.widget_name, item.course.name, 14f, if (past) secondary else primary)
                    text(R.id.widget_teacher, item.course.teacher.ifBlank { "教师待定" }, 12f, secondary)
                    cardViews.visible(R.id.widget_teacher, showTeacher)
                    text(R.id.widget_location, room, 12f, secondary)
                    if (card.inline) {
                        text(R.id.widget_grid_time, card.time, 12f, secondary)
                        cardViews.visible(R.id.widget_grid_time, true)
                        cardViews.visible(R.id.widget_time, false)
                        cardViews.setViewPadding(R.id.widget_location, px(5), 0, 0, 0)
                    } else {
                        text(R.id.widget_time, card.time, 12f, secondary)
                        cardViews.visible(R.id.widget_time, true)
                        cardViews.visible(R.id.widget_grid_time, false)
                        cardViews.setViewPadding(R.id.widget_location, 0, 0, 0, 0)
                    }
                    val status = when {
                        tomorrowMode -> "明天"
                        state.now in item.startsAt until item.endsAt -> "进行中"
                        past -> "已结束"
                        else -> if (item.isExam) "待考试" else "待上课"
                    }
                    cardViews.setContentDescription(R.id.widget_course,
                        "${item.course.name}，${timeRange(item, true)}，$room，${item.course.teacher.ifBlank { "教师待定" }}，$status")
                    cardViews.setOnClickPendingIntent(R.id.widget_course, pending(context, state, item))
                    rowViews.addView(R.id.widget_grid_row, cardViews)
                }
                views.addView(R.id.widget_grid_rows, rowViews)
            }
        }
        views.visible(R.id.widget_grid_rows, rows.isNotEmpty())
        views.visible(R.id.widget_empty, rows.isEmpty())
        val emptyMessage = if (tomorrowMode) "今日课程结束 · 明日无课" else state.message ?: "今天没有课程"
        views.setTextViewText(R.id.widget_message, emptyMessage)
        views.setTextViewText(R.id.widget_action, state.actionLabel)
        views.visible(R.id.widget_action, height >= 82 * scale)
        views.setTextColor(R.id.widget_message, primary)
        views.setTextColor(R.id.widget_action, accent)
        views.setOnClickPendingIntent(R.id.widget_empty, pending(context, state, action = state.action))
        views.setOnClickPendingIntent(R.id.widget_action, pending(context, state, action = state.action))
        views.setContentDescription(R.id.widget_empty, "$emptyMessage，${state.actionLabel}")
        return views
    }

    /** 明日课表的段标题：让“今日课程结束”在时间轴上始终可见，即使头部被小尺寸隐藏。 */
    private fun timelineSectionRow(context: Context, dark: Boolean, primary: Int, secondary: Int): RemoteViews {
        val row = RemoteViews(context.packageName, R.layout.schedule_widget_timeline_row)
        row.setInt(R.id.widget_course, "setBackgroundResource", if (dark) R.drawable.schedule_widget_card_dark else R.drawable.schedule_widget_card_light)
        val pad = (4 * context.resources.displayMetrics.density).toInt()
        row.setViewPadding(R.id.widget_course, pad, pad, pad, pad)
        row.setTextViewText(R.id.widget_timeline_time, "今日课程结束")
        row.setTextViewTextSize(R.id.widget_timeline_time, android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
        row.setTextColor(R.id.widget_timeline_time, secondary)
        row.setTextViewText(R.id.widget_name, "明日课表")
        row.setTextViewTextSize(R.id.widget_name, android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        row.setTextColor(R.id.widget_name, primary)
        row.visible(R.id.widget_teacher, false)
        row.visible(R.id.widget_location, false)
        row.visible(R.id.widget_status, false)
        row.visible(R.id.widget_timeline_dot, false)
        row.setInt(R.id.widget_course, "setMinimumHeight", 0)
        return row
    }

    private fun applyAppearance(context: Context, views: RemoteViews, appearance: ScheduleWidgetAppearance, dark: Boolean) {
        views.setInt(R.id.widget_root, "setBackgroundResource", 0)
        views.setImageViewBitmap(R.id.widget_background, ScheduleWidgetAppearances.bitmap(context, appearance, dark))
    }

    private fun RemoteViews.visible(id: Int, show: Boolean) = setViewVisibility(id, if (show) View.VISIBLE else View.GONE)
    private fun pending(context: Context, state: ScheduleWidgetState, item: ScheduleOccurrence? = null,
                        action: ScheduleWidgetAction = ScheduleWidgetAction.Today): PendingIntent {
        val snapshot = state.snapshot
        return PendingIntent.getActivity(context, 0, ScheduleWidgetNavigation.intent(context,
            snapshot?.account.orEmpty(), snapshot?.school.orEmpty(), snapshot?.term.orEmpty(), item?.takeUnless { it.isExam }?.course?.id,
            if (item != null && !item.isExam) ScheduleWidgetAction.Course else action, item?.takeUnless { it.isExam }?.startsAt),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
