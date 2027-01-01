package com.tyust.course.schedule

import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.TimeZone

class NextClassNotificationTest {
    private val zone = TimeZone.getTimeZone("Asia/Shanghai")
    private val base = ScheduleTimeBase("2026-09-07", mapOf(1 to "08:00", 2 to "09:00"),
        mapOf(1 to "08:45", 2 to "09:45"))
    private fun time(value: String) = SimpleDateFormat("yyyy-MM-dd HH:mm").apply { timeZone = zone }.parse(value)!!.time
    private fun course(id: String, day: Int = 1, period: Int = 1) =
        ScheduleCourseRecord(id, "高等数学", "张老师", "A101", day, period, period, "1-16周")
    private fun snapshot(courses: List<ScheduleCourseRecord>) =
        ScheduleSnapshot("acc", "school", "2026-2027-1", courses, base, 0L, true)
    private fun content(now: String, courses: List<ScheduleCourseRecord>, exams: List<com.tyust.course.study.ExamRecord> = emptyList()) =
        NextClassNotificationContentBuilder.build(
            ScheduleWidgetState.from(snapshot(courses), time(now), zone, exams))

    @Test fun beforeClassShowsNextCourseWithCountdownToStart() {
        val result = content("2026-09-07 07:30", listOf(course("a")))!!
        assertEquals("下一节 · 高等数学", result.title)
        assertEquals("08:00–08:45 · A101", result.text)
        assertEquals("距上课", result.subText)
        assertEquals(time("2026-09-07 08:00"), result.whenAt)
        assertTrue(result.chronometer && result.countDown)
        assertEquals(time("2026-09-07 08:00"), result.refreshAt)
    }

    @Test fun duringClassShowsCurrentCourseAndCountdownToEnd() {
        val result = content("2026-09-07 08:10", listOf(course("a")))!!
        assertEquals("正在上课 · 高等数学", result.title)
        assertEquals("距下课", result.subText)
        assertEquals(time("2026-09-07 08:45"), result.whenAt)
        assertEquals(time("2026-09-07 08:45"), result.refreshAt)
    }

    @Test fun afterClassesPointsAtTomorrowsFirstCourse() {
        val result = content("2026-09-07 12:00", listOf(course("a", day = 1), course("b", day = 2)))!!
        assertEquals("今日课程已结束 · 下一节在明天", result.title)
        assertEquals("明日 08:00–08:45 高等数学 · A101", result.text)
        assertNull(result.whenAt)
        assertFalse(result.chronometer)
        assertEquals(time("2026-09-08 00:00"), result.refreshAt)
    }

    @Test fun emptyDayWithoutTomorrowCoursesHidesNotification() {
        val result = content("2026-09-07 12:00", listOf(course("a", day = 1)))
        assertNull(result)
    }

    @Test fun loggedOutStateNeverShowsNotification() {
        val state = ScheduleWidgetState.from(null, time("2026-09-07 07:30"), zone)
        assertNull(NextClassNotificationContentBuilder.build(state))
    }

    @Test fun missingCalendarNeverShowsNotification() {
        val broken = snapshot(listOf(course("a"))).copy(timeBase = base.copy(firstWeekDate = ""))
        val state = ScheduleWidgetState.from(broken, time("2026-09-07 07:30"), zone)
        assertNull(NextClassNotificationContentBuilder.build(state))
    }
}
