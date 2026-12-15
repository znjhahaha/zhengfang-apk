package com.tyust.course.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import com.tyust.course.R
import com.tyust.course.manager.AppThemeCoordinator
import com.tyust.course.manager.UserManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

open class ScheduleWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = ScheduleWidgetUpdater.update(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = ScheduleWidgetUpdater.update(context)
    override fun onDeleted(context: Context, ids: IntArray) { ids.forEach { ScheduleWidgetAppearances.delete(context, it) }; ScheduleWidgetUpdater.update(context) }
    override fun onDisabled(context: Context) = ScheduleWidgetUpdater.update(context)
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action in setOf(ScheduleWidgetUpdater.ACTION_REFRESH, Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_DATE_CHANGED)) ScheduleWidgetUpdater.update(context)
    }
}

class ScheduleSingleWidgetProvider : ScheduleWidgetProvider()
class ScheduleTimelineWidgetProvider : ScheduleWidgetProvider()
class ScheduleCountdownWidgetProvider : ScheduleWidgetProvider()
class ScheduleGridWidgetProvider : ScheduleWidgetProvider()

enum class ScheduleWidgetStyle(val title: String, val description: String, val provider: Class<out AppWidgetProvider>) {
    Single("简洁单课", "1×1 · 课名、时间与地点，放大查看更多", ScheduleSingleWidgetProvider::class.java),
    Double("双课程", "2×1 · 两张课程卡，放大补充教师与状态", ScheduleWidgetProvider::class.java),
    Timeline("课程时间轴", "2×2 · 今日时间轴，拉大查看更多课程", ScheduleTimelineWidgetProvider::class.java),
    Countdown("倒计时", "2×1 · 距上课与下课还有多久，实时走动", ScheduleCountdownWidgetProvider::class.java),
    Grid("今日课程", "4×2 · 日期、周次与课程总数，今日课程彩色卡片两列排列", ScheduleGridWidgetProvider::class.java)
}

/** Local cache reads and a wakeup boundary alarm; never performs authentication or network work. */
object ScheduleWidgetUpdater {
    const val ACTION_REFRESH = "com.tyust.course.action.REFRESH_SCHEDULE_WIDGET"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private val observed = mutableListOf<Pair<SharedPreferences, SharedPreferences.OnSharedPreferenceChangeListener>>()

    fun requestPin(context: Context, style: ScheduleWidgetStyle = ScheduleWidgetStyle.Double) {
        val manager = AppWidgetManager.getInstance(context)
        // Vendor launchers can report pin support and then do nothing (their own picker cannot
        // resolve the provider). Never leave the tap silent: fall back to written instructions.
        val accepted = android.os.Build.VERSION.SDK_INT >= 26 && manager.isRequestPinAppWidgetSupported &&
            runCatching { manager.requestPinAppWidget(ComponentName(context, style.provider), null, null) }.getOrDefault(false)
        if (!accepted) com.tyust.course.ui.system.GlassToaster.show("长按桌面，在小组件中添加“${style.title}”")
    }

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val refresh = Runnable { update(app) }
        for (name in listOf("academic_snapshots", "schedule_cache", "schedule_settings", "course_reminders", "course_selector_prefs", "appearance_settings", ScheduleWidgetAppearances.PREFS)) {
            val prefs = app.getSharedPreferences(name, Context.MODE_PRIVATE)
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                handler.removeCallbacks(refresh)
                handler.postDelayed(refresh, 100)
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            observed += prefs to listener
        }
        scope.launch { UserManager.getInstance().sessionState.state.collect { update(app) } }
    }

    internal fun activeSnapshot(context: Context): ScheduleSnapshot? {
        val user = UserManager.getInstance()
        val account = activeScheduleAccount(user) ?: return null
        val school = user.currentSchool ?: return null
        return ScheduleRepository(context).snapshot(account, school.id)
    }

    fun update(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = ScheduleWidgetStyle.entries.flatMap { style ->
            manager.getAppWidgetIds(ComponentName(context, style.provider)).map { it to style }
        }
        if (ids.isEmpty()) { cancel(context); ScheduleBackgroundRefresh.sync(context); return }
        val now = System.currentTimeMillis()
        val snapshot = activeSnapshot(context)
        val courses by lazy { ScheduleWidgetState.from(snapshot, now) }
        val withExams by lazy {
            val records = snapshot?.let { ScheduleWidgetExams.read(context, it) }.orEmpty()
            if (records.isEmpty()) courses else ScheduleWidgetState.from(snapshot, now, exams = records)
        }
        var nextRefresh: Long? = null
        ids.forEach { (id, style) ->
            val appearance = ScheduleWidgetAppearances.read(context, id)
            val state = if (appearance.showExams) withExams else courses
            nextRefresh = listOfNotNull(nextRefresh, state.agenda?.nextChangeAt).minOrNull()
            if (style == ScheduleWidgetStyle.Countdown && appearance.segmented) {
                // 按小节倒计时的目标（课间结束、下一小节上课）可能早于整门课的结束；不一起排闹钟，
                // 边界闹钟会跳过课间，Chronometer 越过 0 后就会显示负数。
                nextRefresh = listOfNotNull(nextRefresh,
                    ScheduleWidgetCountdown.nextRefreshAt(state, segmented = true)).minOrNull()
            }
            val options = manager.getAppWidgetOptions(id)
            manager.updateAppWidget(id, ScheduleWidgetRenderer.responsiveViews(context, state, options, style, appearance))
        }
        cancel(context)
        nextRefresh?.let { at ->
            // 边界允许短暂唤醒设备：否则上下课后组件不刷新，倒计时会变成负数。
            ScheduleWidgetBoundaryAlarm.schedule(context, at.coerceAtLeast(now + 1_000), alarm(context), wake = true)
        }
        ScheduleBackgroundRefresh.sync(context)
    }

    private fun alarm(context: Context) = PendingIntent.getBroadcast(context, 0,
        Intent(context, ScheduleWidgetProvider::class.java).setAction(ACTION_REFRESH),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun cancel(context: Context) { context.getSystemService(AlarmManager::class.java).cancel(alarm(context)) }
}
