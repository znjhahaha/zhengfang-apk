package com.tyust.course.schedule

import com.tyust.course.study.ExamRecord
import com.tyust.course.ui.screen.ExamItemUi
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class ScheduleWidgetExamsTest {
    private val zone = TimeZone.getTimeZone("Asia/Shanghai")
    private fun at(clock: String) = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
        .apply { timeZone = zone }.parse("2026-06-15 $clock")!!.time
    private val snapshot = ScheduleSnapshot("a", "s", "term",
        listOf(ScheduleCourseRecord("1", "课程", "", "A", 1, 1, 1, "1")),
        ScheduleTimeBase("2026-06-15", mapOf(1 to "10:00"), mapOf(1 to "11:00")), 1, true)
    private fun exam(time: String) = ExamRecord.manual("term", ExamItemUi("数学", time, "B", "", "", ""))
    private val exams = listOf(exam("2026年6月15日（周一） 9：00～10：30"), exam("2026-06-16 08:00-09:00"))

    @Test fun examsUseRealBoundariesAndNeverSplitIntoPeriods() {
        assertEquals("课程", ScheduleWidgetState.from(snapshot, at("08:00"), zone).title)
        val before = ScheduleWidgetState.from(snapshot, at("08:00"), zone, exams)
        assertEquals("【考试】数学", before.title)
        assertEquals("课程", before.secondary?.name)
        assertEquals("距开考", before.countdownLabel)
        assertEquals(at("09:00"), before.agenda?.nextChangeAt)
        val during = ScheduleWidgetState.from(snapshot, at("10:05"), zone, exams)
        assertEquals("考试中", during.primary?.status)
        assertEquals(at("10:30"), ScheduleWidgetCountdown.resolve(during, true, zone)?.at)
        assertEquals("课程", ScheduleWidgetState.from(snapshot, at("10:30"), zone, exams).title)
    }

    @Test fun absoluteDatesAlsoWorkWithoutCourseCalendar() {
        val state = ScheduleWidgetState.from(snapshot.copy(courses = emptyList(), hasCache = false,
            timeBase = ScheduleTimeBase()), at("12:00"), zone, exams)
        assertTrue(state.allowTomorrow)
        assertEquals("【考试】数学", state.tomorrow.single().name)
        assertEquals("B", state.tomorrow.single().location)
    }

    @Test fun invalidTimesAndOtherTermsAreIgnored() {
        val invalid = listOf("2026-02-30 08:00-09:00", "2026-06-15 08:00", "待定",
            "2026-06-15 09:00-08:00", "2026-06-15 25:00-26:00")
        invalid.forEach { assertNull(ScheduleWidgetExams.occurrence(exam(it), zone)) }
        val state = ScheduleWidgetState.from(snapshot, at("08:00"), zone, exams.map { it.copy(termId = "other") })
        assertEquals("课程", state.title)
        assertTrue(state.tomorrow.isEmpty())
    }
}
