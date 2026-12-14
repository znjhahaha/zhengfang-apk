package com.tyust.course.schedule

import android.content.Context
import com.tyust.course.academic.AcademicGatewayFactory
import com.tyust.course.academic.plugin.AcademicProviderRegistry
import com.tyust.course.manager.UserManager
import com.tyust.course.study.AcademicDataScope
import com.tyust.course.study.AcademicSnapshotStore
import com.tyust.course.study.ExamRecord
import com.tyust.course.study.ExamRecords
import java.util.Calendar
import java.util.TimeZone

internal object ScheduleWidgetExams {
    fun read(context: Context, snapshot: ScheduleSnapshot): List<ExamRecord> {
        val user = UserManager.getInstance()
        val school = user.currentSchool?.takeIf { it.id == snapshot.school } ?: return emptyList()
        if (snapshot.account != activeScheduleAccount(user)) return emptyList()
        val scope = if (AcademicGatewayFactory.supports(school)) {
            val grades = AcademicProviderRegistry.operationProvider(school, "study.grades")
            val format = grades?.manifest?.json?.optJSONObject("studyOptions")?.optString("gradeTermFormat").orEmpty()
            AcademicDataScope.forStudy(snapshot.account, school, format)
        } else AcademicDataScope.forSchool(snapshot.account, school, "legacy", "academic-year-semester")
        val store = AcademicSnapshotStore.from(context, user.sessionState)
        val automatic = runCatching {
            store.read(scope, "exams", snapshot.term)?.data?.let(ExamRecords::fromJson)
        }.getOrNull().orEmpty()
        return ExamRecords.merge(automatic, store.manual(scope, snapshot.term))
    }

    private val date = Regex("""(?<!\d)(\d{4})[-年/.](\d{1,2})[-月/.](\d{1,2})日?(?!\d)""")
    private val range = Regex("""(?<!\d)(\d{1,2})[:：](\d{2})\s*[-~～—–至到]\s*(\d{1,2})[:：](\d{2})(?!\d)""")

    // Exams have absolute times. Never expand them into weekly courses or course reminders.
    fun occurrence(record: ExamRecord, zone: TimeZone): ScheduleOccurrence? {
        val exam = record.exam
        val day = date.findAll(exam.examTime).singleOrNull() ?: return null
        val times = range.findAll(exam.examTime).singleOrNull() ?: return null
        val (year, month, d) = day.destructured
        val (h1, m1, h2, m2) = times.destructured
        val calendar = Calendar.getInstance(zone).apply { clear(); isLenient = false }
        fun instant(hour: String, minute: String): Long? = runCatching {
            calendar.set(year.toInt(), month.toInt() - 1, d.toInt(), hour.toInt(), minute.toInt())
            calendar.timeInMillis
        }.getOrNull()
        val start = instant(h1, m1) ?: return null
        val end = instant(h2, m2) ?: return null
        if (end <= start) return null
        val course = ScheduleCourseRecord("exam:" + record.id, "【考试】" + exam.courseName.ifBlank { exam.examName },
            exam.teacher, exam.location.ifBlank { "考场待定" }, (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1, 0, 0, "")
        return ScheduleOccurrence(course, start, end, isExam = true)
    }

    fun merge(agenda: ScheduleAgenda, relevant: List<ScheduleOccurrence>, now: Long, tomorrowStart: Long): ScheduleAgenda {
        if (relevant.isEmpty()) return agenda
        val order = compareBy<ScheduleOccurrence> { it.startsAt }.thenByDescending { it.isExam }
        val today = (agenda.today + relevant.filter { it.startsAt < tomorrowStart }).sortedWith(order)
        val current = today.filter { now in it.startsAt until it.endsAt }.sortedByDescending { it.isExam }
        val upcoming = (agenda.upcoming + relevant.filter { it.startsAt > now }).sortedWith(order)
        val boundary = (current.map { it.endsAt } + listOfNotNull(upcoming.firstOrNull()?.startsAt, agenda.nextChangeAt)).min()
        return agenda.copy(today = today, current = current, upcoming = upcoming, next = upcoming.firstOrNull(),
            nextChangeAt = boundary)
    }
}
