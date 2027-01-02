package com.tyust.course.study

import org.junit.Assert.*
import org.junit.Test

class AcademicDashboardTest {
    private fun grade(name: String, score: String, credits: String, point: String, year: String = "2024", term: String = "1") =
        AcademicDashboardGrade(name, score, credits, point, year, term)

    @Test fun computesWeightedGpaCreditsAndDistribution() {
        val grades = listOf(
            grade("高数", "92", "4", "4.0"), grade("英语", "78", "2", "2.7"),
            grade("物理", "55", "3", "0"), grade("体育", "优秀", "1", "4.0")
        )
        val dashboard = AcademicDashboardCalculator.compute(grades)
        assertEquals("2.54", AcademicDashboardCalculator.format(dashboard.weightedGpa))
        assertEquals(10.0, dashboard.totalCredits, 1e-9)
        assertEquals(7.0, dashboard.earnedCredits, 1e-9)
        assertEquals(4, dashboard.courseCount)
        assertEquals(1, dashboard.failedCourses)
        assertEquals(AcademicGradeDistribution(2, 0, 1, 0, 1, 0), dashboard.distribution)
        assertEquals(listOf("高数", "英语", "物理", "体育"), grades.map { it.name })
    }

    @Test fun groupsTermsByYearAndTermAndSortsAscending() {
        val grades = listOf(
            grade("a", "80", "2", "3.0", "2025", "1"), grade("b", "90", "2", "4.0", "2024", "2"),
            grade("c", "70", "3", "2.0", "2024", "1", )
        ).mapIndexed { index, g -> if (index == 2) g.copy(year = "2024", term = "1") else g }
        val dashboard = AcademicDashboardCalculator.compute(grades)
        assertEquals(listOf("2024学年 第一学期", "2024学年 第二学期", "2025学年 第一学期"), dashboard.terms.map { it.label })
        assertEquals(2.0, dashboard.terms[0].gpa!!, 1e-9)
        assertEquals(4.0, dashboard.terms[1].gpa!!, 1e-9)
        assertEquals(3.0, dashboard.terms[2].gpa!!, 1e-9)
    }

    @Test fun nonNumericScoresFallBackToGradePointAndPassRules() {
        assertTrue(AcademicDashboardCalculator.passed(grade("p", "合格", "1", "")))
        assertTrue(AcademicDashboardCalculator.passed(grade("q", "", "1", "2.5")))
        assertFalse(AcademicDashboardCalculator.passed(grade("f", "不及格", "1", "0")))
        assertFalse(AcademicDashboardCalculator.passed(grade("u", "", "1", "")))
        val dashboard = AcademicDashboardCalculator.compute(listOf(grade("x", "", "2", "3.0"), grade("y", "待发布", "1", "")))
        assertEquals(2, dashboard.distribution.unknown)
        assertEquals("3.00", AcademicDashboardCalculator.format(dashboard.weightedGpa))
    }

    @Test fun projectionRequiresAveragePointOnNewCredits() {
        val grades = listOf(grade("a", "80", "10", "3.0"))
        val projection = AcademicDashboardCalculator.project(grades, 3.2, 10.0)!!
        assertEquals(3.4, projection.requiredPoint!!, 1e-9)
        assertFalse(projection.achieved); assertFalse(projection.overMax)
        val already = AcademicDashboardCalculator.project(grades, 1.5, 10.0)!!
        assertTrue(already.achieved)
        val hard = AcademicDashboardCalculator.project(grades, 4.0, 1.0)!!
        assertTrue(hard.overMax)
        assertNull(AcademicDashboardCalculator.project(grades, 0.0, 10.0))
        assertNull(AcademicDashboardCalculator.project(grades, 3.0, 0.0))
    }

    @Test fun emptyInputIsSafe() {
        val dashboard = AcademicDashboardCalculator.compute(emptyList())
        assertNull(dashboard.weightedGpa)
        assertEquals(0.0, dashboard.earnedCredits, 1e-9)
        assertTrue(dashboard.terms.isEmpty())
        assertEquals("--", AcademicDashboardCalculator.format(dashboard.weightedGpa))
        assertNotNull(AcademicDashboardCalculator.project(emptyList(), 3.5, 20.0))
    }
}
