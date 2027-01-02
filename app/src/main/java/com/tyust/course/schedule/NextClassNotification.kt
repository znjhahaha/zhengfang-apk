package com.tyust.course.schedule

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tyust.course.MainActivity
import com.tyust.course.R
import com.tyust.course.academic.plugin.PluginPageRegistry
import com.tyust.course.manager.UserManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone

/** 纯数据描述，便于单元测试；所有系统调用留在 [NextClassNotification] 中。 */
internal data class NextClassNotificationContent(
    val title: String,
    val text: String,
    val subText: String = "",
    /** 倒计时基准时间（上课时间或下课时间）。 */
    val whenAt: Long? = null,
    val chronometer: Boolean = false,
    val countDown: Boolean = false,
    val refreshAt: Long? = null
)

internal object NextClassNotificationContentBuilder {
    fun build(state: ScheduleWidgetState): NextClassNotificationContent? {
        // 未登录或未选择学校时不打扰；登录后的空课表仍可显示「明天」的课。
        if (state.snapshot == null) return null
        val refreshAt = state.agenda?.nextChangeAt
        val primary = state.primary
        if (primary == null) {
            if (!state.allowTomorrow) return null
            val first = state.tomorrow.firstOrNull() ?: return null
            val heading = state.message?.takeIf(String::isNotBlank)
                ?: if (state.heading == "今天无课") "今天无课" else "今日课程已结束"
            return NextClassNotificationContent(
                title = "$heading · 下一节在明天",
                text = listOf("明日 ${first.time} ${first.name}", first.location).filter(String::isNotBlank).joinToString(" · "),
                refreshAt = refreshAt
            )
        }
        val titlePrefix = when (primary.status) {
            "正在上课" -> "正在上课"
            "下一节" -> "下一节"
            "考试中" -> "考试中"
            "待考试" -> "下一场考试"
            else -> primary.status
        }
        val whenAt = state.countdownAt ?: primary.occurrence.startsAt
        val countdown = whenAt > state.now
        val text = listOf(primary.time, primary.location).filter(String::isNotBlank).joinToString(" · ")
        return NextClassNotificationContent(
            title = "$titlePrefix · ${primary.name}",
            text = text,
            subText = if (countdown) state.countdownLabel else "",
            whenAt = whenAt.takeIf { countdown },
            chronometer = countdown,
            countDown = countdown,
            refreshAt = refreshAt
        )
    }
}

/**
 * 下一次必须重新评估通知的时间。通知没有可展示内容（今天、明天都无课）时也要在议程边界
 * （通常是次日零点）或兜底的次日零点重试一次，不能只依赖可能不存在的周期任务。
 */
internal object NextClassNotificationSchedule {
    fun nextCheckAt(state: ScheduleWidgetState?, now: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        state?.agenda?.nextChangeAt?.takeIf { it > now }?.let { return it }
        return Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.DATE, 1)
        }.timeInMillis
    }
}

/**
 * 通知栏常驻的「当前/下一节课」。只读取本地课表缓存，不做网络请求；
 * 上下课边界使用与小组件相同的边界闹钟（内容变化时短暂唤醒设备）。
 */
object NextClassNotification {
    const val ACTION_REFRESH = "com.tyust.course.action.NEXT_CLASS_NOTIFICATION"
    const val CHANNEL = "next_class"
    const val NOTIFICATION_ID = 42_001
    private const val PREFS = "next_class_notification"
    private const val KEY_ENABLED = "enabled"
    private val observed = mutableListOf<Pair<SharedPreferences, SharedPreferences.OnSharedPreferenceChangeListener>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var started = false

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun hasNotificationPermission(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        val runtime = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!runtime || manager == null || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        // 系统设置里单独关闭这个渠道时 notify 会被静默丢弃，必须视为没有权限。
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = manager.getNotificationChannel(CHANNEL)
            if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return true
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        update(context)
    }

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val refresh = Runnable { update(app) }
        for (name in listOf("schedule_cache", "schedule_settings", "course_reminders", "academic_snapshots",
                "course_selector_prefs", PREFS)) {
            val preferences = app.getSharedPreferences(name, Context.MODE_PRIVATE)
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                handler.removeCallbacks(refresh)
                handler.postDelayed(refresh, 100)
            }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            observed += preferences to listener
        }
        scope.launch {
            UserManager.getInstance().sessionState.state.map { it.token.accountStorageKey to it.expired }
                .distinctUntilChanged().collect { update(app) }
        }
        update(app)
    }

    fun update(context: Context) {
        val app = context.applicationContext
        if (!isEnabled(app)) {
            cancelAlarm(app)
            NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
            ScheduleBackgroundRefresh.sync(app)
            return
        }
        // 只要开关是打开的，就先保证周期任务存在：即使此刻没有权限/课表/可展示内容，
        // 后面也会被周期任务和重新授权、回到前台时的 update() 重新评估。
        ScheduleBackgroundRefresh.sync(app)
        if (!hasNotificationPermission(app)) {
            cancelAlarm(app)
            NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
            return
        }
        val now = System.currentTimeMillis()
        val snapshot = ScheduleWidgetUpdater.activeSnapshot(app)
        if (snapshot == null) {
            cancelAlarm(app)
            NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
            return
        }
        val exams = ScheduleWidgetExams.read(app, snapshot)
        val state = ScheduleWidgetState.from(snapshot, now, exams = exams)
        val content = NextClassNotificationContentBuilder.build(state)
        if (content == null) {
            NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
        } else {
            val manager = app.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL, "下一节课常驻通知",
                    NotificationManager.IMPORTANCE_LOW).apply {
                    description = "在通知栏常驻显示当前或下一节课，以及距上课/下课时间"
                    setShowBadge(false)
                })
            }
            val open = Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                data = Uri.Builder().scheme("next-class").authority("open").build()
                putExtra("pageId", PluginPageRegistry.SCHEDULE)
            }
            val contentIntent = PendingIntent.getActivity(app, NOTIFICATION_ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val builder = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_course_reminder)
                .setContentTitle(content.title)
                .setContentText(content.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(content.text))
                .setSubText(content.subText.takeIf(String::isNotBlank))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(content.whenAt != null)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            if (content.whenAt != null) {
                builder.setWhen(content.whenAt)
                if (content.chronometer) {
                    builder.setUsesChronometer(true)
                    if (Build.VERSION.SDK_INT >= 24) builder.setChronometerCountDown(content.countDown)
                }
            }
            try {
                NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, builder.build())
            } catch (_: SecurityException) { /* 权限可能在检查后立刻被收回。 */ }
        }
        cancelAlarm(app)
        // 当前没有可展示内容（比如今天、明天都没课）时，也要在下一个议程边界或次日零点再试一次，
        // 否则通知会一直空着直到用户碰巧再次触发更新。
        val next = content?.refreshAt?.takeIf { it > now } ?: NextClassNotificationSchedule.nextCheckAt(state, now)
        ScheduleWidgetBoundaryAlarm.schedule(app, next, alarm(app), wake = content != null)
    }

    private fun alarmIntent(context: Context) = Intent(context, NextClassNotificationReceiver::class.java)
        .setAction(ACTION_REFRESH)

    private fun alarm(context: Context) = PendingIntent.getBroadcast(context, NOTIFICATION_ID,
        alarmIntent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun cancelAlarm(context: Context) {
        context.getSystemService(android.app.AlarmManager::class.java).cancel(alarm(context))
    }
}

class NextClassNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(NextClassNotification.ACTION_REFRESH, Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_DATE_CHANGED)) return
        UserManager.getInstance().init(context)
        NextClassNotification.update(context)
    }
}
