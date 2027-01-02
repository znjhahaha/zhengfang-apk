package com.tyust.course.study

import com.tyust.course.academic.AcademicGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeAlertManagerTest {
    private fun grade(name: String, score: String, term: String = "2025-2026-1", id: String = name, credits: String = "2", sectionId: String = "s1") =
        AcademicGrade(name = name, score = score, credits = credits, gradePoint = "3.0", term = term, id = id, sectionId = sectionId)

    @Test fun firstCheckWithoutBaselineTreatsNothingAsNew() {
        val current = listOf(grade("高数", "90"), grade("英语", "80"))
        val known = GradeAlertDiff.keys(current)
        assertTrue(GradeAlertDiff.fresh(known, current).isEmpty())
    }

    @Test fun detectsNewlyReleasedAndUpdatedScores() {
        val old = listOf(grade("高数", "90"), grade("英语", "待发布"))
        val current = listOf(grade("高数", "90"), grade("英语", "85"), grade("物理", "60"))
        val fresh = GradeAlertDiff.fresh(GradeAlertDiff.keys(old), current)
        assertEquals(listOf("英语", "物理"), fresh.map { it.name })
    }

    @Test fun duplicateRowsInCurrentCountOnce() {
        val current = listOf(grade("高数", "90"), grade("高数", "90"))
        val fresh = GradeAlertDiff.fresh(emptySet(), current)
        assertEquals(1, fresh.size)
        assertEquals(1, GradeAlertDiff.keys(current).size)
    }

    @Test fun differentTermOrSectionIsADistinctGrade() {
        val a = grade("高数", "90", term = "2024-2025-2")
        val b = grade("高数", "90", term = "2025-2026-1")
        val c = grade("高数", "90", sectionId = "s2")
        val fresh = GradeAlertDiff.fresh(GradeAlertDiff.keys(listOf(a)), listOf(b, c))
        assertEquals(2, fresh.size)
    }

    @Test fun notificationTextForSingleAndMultiple() {
        assertEquals("新成绩发布" to "高数 92", GradeAlertDiff.notificationText(listOf(grade("高数", "92"))))
        assertEquals("新成绩发布" to "高数 等 2 门课程出分了",
            GradeAlertDiff.notificationText(listOf(grade("高数", "92"), grade("英语", "85"))))
    }
}
