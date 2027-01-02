package com.tyust.course.schedule

import org.junit.Assert.*
import org.junit.Test
import java.util.TimeZone

class TimetableShareCardTest {
    private val zone = TimeZone.getTimeZone("Asia/Shanghai")
    private val base = ScheduleTimeBase("2026-09-07", mapOf(1 to "08:00", 2 to "09:00", 3 to "10:00"),
        mapOf(1 to "08:45", 2 to "09:45", 3 to "10:45"))
    private fun course(id: String, day: Int = 1, start: Int = 1, end: Int = start, weeks: String = "1-16周",
                       name: String = "高等数学", teacher: String = "张老师", location: String = "A101") =
        ScheduleCourseRecord(id, name, teacher, location, day, start, end, weeks)

    @Test fun buildsCurrentWeekCardInAnchorDayOrder() {
        val model = TimetableShareCardBuilder.build(listOf(course("a")), base, 1, "示例大学", zone)!!
        assertEquals("第 1 周课表", model.title)
        assertEquals("示例大学 · 共 1 节", model.subtitle)
        assertEquals(listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日"), model.days.map { it.label })
        assertEquals(1, model.blocks.size)
        val block = model.blocks.single()
        assertEquals(1, block.day); assertEquals(1, block.startPeriod); assertEquals("高等数学", block.name)
        assertTrue(block.colorIndex in 0..7)
        assertEquals(3, model.periods.size)
        assertEquals("08:00", model.periods.first().start)
    }

    @Test fun filtersOddWeekCoursesAndWeekendWhenHidden() {
        val courses = listOf(course("odd", weeks = "1-16周(单)"), course("sat", day = 6))
        val week2 = TimetableShareCardBuilder.build(courses, base, 2, zone = zone, showWeekend = false)!!
        assertTrue(week2.blocks.isEmpty())
        assertEquals(listOf("周一", "周二", "周三", "周四", "周五"), week2.days.map { it.label })
        val week1 = TimetableShareCardBuilder.build(courses, base, 1, zone = zone, showWeekend = true)!!
        assertEquals(setOf("odd", "sat"), week1.blocks.map { it.id }.toSet())
        assertTrue(TimetableShareCardBuilder.build(courses, base, 1, zone = zone, showWeekend = false)!!.blocks.none { it.day >= 6 })
    }

    @Test fun respectsAdjustmentsAndMergesOverlappingLanesData() {
        val moved = base.copy(adjustments = ScheduleAdjustments(days = listOf(
            ScheduleDayOverride(date = "2026-09-07", teachingDate = "", note = "停课"),
            ScheduleDayOverride(date = "2026-09-08", teachingDate = "2026-09-07", note = "测试"))))
        val model = TimetableShareCardBuilder.build(listOf(course("a")), moved, 1, zone = zone)!!
        assertEquals(2, model.blocks.single().day)
    }

    @Test fun invalidCalendarOrWeekReturnsNull() {
        assertNull(TimetableShareCardBuilder.build(listOf(course("a")), base.copy(firstWeekDate = ""), 1, zone = zone))
        assertNull(TimetableShareCardBuilder.build(listOf(course("a")), base, 0, zone = zone))
        assertNull(TimetableShareCardBuilder.build(listOf(course("a")), null, 1, zone = zone))
    }

    @Test fun longCourseNamesWrapInFullInsteadOfTruncating() {
        val measure: (String) -> Float = { it.length * 10f }
        val name = "毛泽东思想和中国特色社会主义理论体系概论"
        val lines = TimetableShareCardText.wrap(name, 50f, measure)
        assertEquals(name, lines.joinToString(""))
        assertTrue(lines.size >= 4)
        assertTrue(lines.all { it.isNotEmpty() && measure(it) <= 50f })
    }

    @Test fun wrapPrefersSpacesAndKeepsAllText() {
        val measure: (String) -> Float = { it.length * 10f }
        val text = "Advanced Mathematics"
        val lines = TimetableShareCardText.wrap(text, 110f, measure)
        assertEquals(listOf("Advanced", "Mathematics"), lines)
        assertEquals(text, lines.joinToString(" "))
        assertEquals(listOf("短名"), TimetableShareCardText.wrap("短名", 100f, measure))
        assertEquals(emptyList<String>(), TimetableShareCardText.wrap("", 100f, measure))
    }

    @Test fun ellipsizeOnlyWhenTooWide() {
        val measure: (String) -> Float = { it.length * 10f }
        assertEquals("高等数学", TimetableShareCardText.ellipsize("高等数学", 40f, measure))
        val shortened = TimetableShareCardText.ellipsize("高等数学", 30f, measure)
        assertTrue(shortened.endsWith("…"))
        assertTrue(measure(shortened) <= 30f)
    }
}
