package com.tyust.course.study

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tyust.course.MainActivity
import com.tyust.course.R
import com.tyust.course.academic.AcademicGrade
import com.tyust.course.academic.AcademicStudyBridge
import com.tyust.course.academic.plugin.AcademicProviderRegistry
import com.tyust.course.manager.UserManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray

/** 纯计算部分：成绩身份指纹与新增判定，便于单元测试。 */
internal object GradeAlertDiff {
    fun key(grade: AcademicGrade): String = listOf(
        grade.term.trim(), grade.id.trim().ifBlank { grade.code.trim() }, grade.sectionId.trim(),
        grade.name.trim(), grade.credits.trim(), grade.score.trim()
    ).joinToString("|")

    fun keys(grades: List<AcademicGrade>): Set<String> = grades.mapTo(LinkedHashSet(), ::key)

    fun fresh(known: Set<String>, current: List<AcademicGrade>): List<AcademicGrade> {
        val seen = HashSet<String>()
        return current.filter { grade ->
            val key = key(grade)
            key !in known && seen.add(key)
        }
    }

    /** 通知文案：(标题, 正文)。 */
    fun notificationText(fresh: List<AcademicGrade>): Pair<String, String> {
        val first = fresh.first()
        val detail = listOfNotNull(first.name.takeIf(String::isNotBlank),
            first.score.takeIf(String::isNotBlank)).joinToString(" ")
        return if (fresh.size == 1) "新成绩发布" to detail.ifBlank { "有一门课程出分了" }
        else "新成绩发布" to "${first.name.ifBlank { "课程" }} 等 ${fresh.size} 门课程出分了"
    }
}

/**
 * 新成绩发布提醒：后台定期通过已安装的教务适配器刷新总体成绩，与上次已知成绩比对，
 * 出现新成绩或成绩更新时发本地通知。只在本机比对，不转存凭据。
 */
object GradeAlertManager {
    const val JOB_ID = 480_034
    const val INTERVAL = 6 * 60 * 60_000L
    const val CHANNEL = "grade_alerts"
    const val NOTIFICATION_ID = 42_101
    private const val PREFS = "grade_alerts"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_KNOWN_PREFIX = "known_"
    private val gate = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun knownKey(account: String) = KEY_KNOWN_PREFIX + AcademicDataScope.accountPrefix(account).take(24)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun hasNotificationPermission(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        val runtime = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return runtime && NotificationManagerCompat.from(context).areNotificationsEnabled() && manager != null
    }

    private fun readKnown(preferences: SharedPreferences, account: String): Set<String>? {
        val raw = preferences.getString(knownKey(account), null) ?: return null
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapTo(LinkedHashSet()) { array.getString(it) }
        }.getOrNull()
    }

    private fun writeKnown(preferences: SharedPreferences, account: String, keys: Set<String>) {
        preferences.edit().putString(knownKey(account), JSONArray(keys.toList()).toString()).apply()
    }

    /** 用户已在成绩页看到这些成绩：记为已知，后台任务不再重复提醒。 */
    fun recordSeen(context: Context, account: String, grades: List<AcademicGrade>) {
        if (account.isBlank() || grades.isEmpty()) return
        val preferences = prefs(context.applicationContext)
        val known = readKnown(preferences, account).orEmpty()
        val merged = LinkedHashSet(known) + GradeAlertDiff.keys(grades)
        writeKnown(preferences, account, merged)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        prefs(app).edit().putBoolean(KEY_ENABLED, enabled).commit()
        sync(app)
        if (enabled) scope.launch { runCatching { check(app) } }
        else NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
    }

    /** 启动时按开关恢复周期任务。 */
    fun start(context: Context) {
        UserManager.getInstance().init(context)
        if (isEnabled(context)) schedule(context.applicationContext) else cancel(context.applicationContext)
    }

    fun sync(context: Context) {
        val app = context.applicationContext
        if (isEnabled(app)) {
            schedule(app)
            scope.launch { runCatching { check(app) } }
        } else cancel(app)
    }

    private fun schedule(app: Context) {
        val jobs = app.getSystemService(JobScheduler::class.java)
        val component = ComponentName(app, GradeAlertJobService::class.java)
        val existing = jobs.getPendingJob(JOB_ID)
        if (existing?.service == component && existing.isPersisted && existing.intervalMillis == INTERVAL) return
        jobs.schedule(JobInfo.Builder(JOB_ID, component).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true).setPeriodic(INTERVAL).build())
    }

    private fun cancel(app: Context) {
        app.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
    }

    /** 读取当前账号的总体成绩并与已知集合比对；返回是否成功完成一次检查。 */
    suspend fun check(context: Context): Boolean = gate.withLock {
        val app = context.applicationContext
        if (!isEnabled(app)) return@withLock false
        val user = UserManager.getInstance()
        val school = user.currentSchool ?: return@withLock false
        if (!user.isLoggedIn || user.isDemoMode) return@withLock false
        val account = user.currentAccountStorageKey
        val token = user.sessionState.token
        if (account.isBlank() || token.accountStorageKey != account || user.sessionState.state.value.expired) return@withLock false
        if (!AcademicProviderRegistry.hasCapability(school, "study.grades")) return@withLock false
        val report = try {
            AcademicStudyBridge.reader(school, account, token).grades()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withLock false
        }
        val preferences = prefs(app)
        val known = readKnown(preferences, account)
        val fresh = if (known == null) emptyList() else GradeAlertDiff.fresh(known, report.grades)
        val merged = LinkedHashSet(known.orEmpty()) + GradeAlertDiff.keys(report.grades)
        writeKnown(preferences, account, merged)
        runCatching {
            val termFormat = AcademicProviderRegistry.operationProvider(school, "study.grades")
                ?.manifest?.json?.optJSONObject("studyOptions")?.optString("gradeTermFormat").orEmpty()
            val scope = AcademicDataScope.forStudy(account, school, termFormat)
            AcademicSnapshotStore.from(app, user.sessionState)
                .save(scope, "overall", "", StudyDataJson.report(report), token)
        }
        if (fresh.isNotEmpty() && hasNotificationPermission(app)) notify(app, fresh)
        true
    }

    private fun notify(context: Context, fresh: List<AcademicGrade>) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "新成绩提醒",
                NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "教务系统发布新成绩时通知"
            })
        }
        val (title, text) = GradeAlertDiff.notificationText(fresh)
        val open = Intent(app, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = Uri.Builder().scheme("grade-alert").authority("open").build()
            putExtra("pageId", "app.grades")
        }
        val contentIntent = PendingIntent.getActivity(app, NOTIFICATION_ID, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_course_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setWhen(System.currentTimeMillis())
        if (fresh.size > 1) builder.setSubText("共 ${fresh.size} 门")
        try {
            NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) { /* 权限可能在检查后立刻被收回。 */ }
    }
}

class GradeAlertJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        UserManager.getInstance().init(this)
        job = scope.launch {
            val failed = runCatching { GradeAlertManager.check(this@GradeAlertJobService) }.isFailure
            jobFinished(params, failed)
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { job?.cancel(); return true }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
