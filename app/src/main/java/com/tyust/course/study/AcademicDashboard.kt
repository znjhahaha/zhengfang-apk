package com.tyust.course.study

import java.util.Locale

data class AcademicDashboardGrade(
    val name: String, val score: String, val credits: String, val gradePoint: String,
    val year: String = "", val term: String = ""
)

data class AcademicTermGpa(
    val label: String, val gpa: Double?, val credits: Double, val courseCount: Int, val failed: Int
)

data class AcademicGradeDistribution(
    val excellent: Int, val good: Int, val medium: Int, val pass: Int, val fail: Int, val unknown: Int
)

data class AcademicDashboard(
    val weightedGpa: Double?, val totalCredits: Double, val earnedCredits: Double,
    val courseCount: Int, val failedCourses: Int, val terms: List<AcademicTermGpa>,
    val distribution: AcademicGradeDistribution
)

data class GpaProjection(
    val currentCredits: Double, val currentQualityPoints: Double,
    val targetGpa: Double, val newCredits: Double,
    val requiredPoint: Double?
) {
    val achieved by lazy { requiredPoint != null && requiredPoint <= 0.0 }
    val overMax by lazy { requiredPoint != null && requiredPoint > DEFAULT_MAX_POINT + 1e-9 }
    companion object { const val DEFAULT_MAX_POINT = 4.0 }
}

/** 学业看板与绩点模拟的纯计算，不依赖界面与网络。 */
object AcademicDashboardCalculator {
    fun score(value: String): Double? = value.trim().toDoubleOrNull() ?: when (value.trim()) {
        "优秀", "优" -> 95.0; "良好", "良" -> 85.0; "中等", "中" -> 75.0
        "及格", "合格", "通过" -> 60.0; "不及格", "不合格", "未通过" -> 0.0; else -> null
    }

    private fun credit(value: String): Double? = value.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

    private fun point(value: String): Double? = value.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

    fun passed(grade: AcademicDashboardGrade): Boolean {
        score(grade.score)?.let { return it >= 60.0 }
        return point(grade.gradePoint)?.let { it > 0.0 } ?: false
    }

    private fun termLabel(grade: AcademicDashboardGrade): String {
        val year = grade.year.trim()
        val term = grade.term.trim()
        if (year.isBlank() && term.isBlank()) return "未分学期"
        val yearText = year.takeIf(String::isNotBlank)?.let { if (it.contains("学年")) it else "${it}学年" }.orEmpty()
        val termText = when (term) {
            "1", "第一学期", "1学期" -> "第一学期"
            "2", "第二学期", "2学期" -> "第二学期"
            "3", "第三学期", "3学期" -> "第三学期"
            else -> term
        }
        return listOf(yearText, termText).filter(String::isNotBlank).joinToString(" ")
    }

    private fun termSortKey(grade: AcademicDashboardGrade): String {
        val year = grade.year.trim().padStart(4, '0')
        val term = when (grade.term.trim()) {
            "1", "第一学期" -> "1"; "2", "第二学期" -> "2"; "3", "第三学期" -> "3"
            else -> grade.term.trim().padStart(2, '0')
        }
        return "$year|$term"
    }

    fun compute(grades: List<AcademicDashboardGrade>): AcademicDashboard {
        val graded = grades.mapNotNull { grade ->
            val credit = credit(grade.credits) ?: return@mapNotNull null
            val point = point(grade.gradePoint) ?: return@mapNotNull null
            credit to point
        }
        val totalCredits = graded.sumOf { it.first }
        val weighted = if (totalCredits > 0) graded.sumOf { it.first * it.second } / totalCredits else null
        val earned = grades.filter(::passed).mapNotNull { credit(it.credits) }.sum()
        val failedCourses = grades.count { grade ->
            val score = score(grade.score)
            if (score != null) score < 60.0 else (point(grade.gradePoint)?.let { it == 0.0 } ?: false)
        }
        val scores = grades.mapNotNull { score(it.score) }
        val distribution = AcademicGradeDistribution(
            excellent = scores.count { it >= 90 }, good = scores.count { it >= 80 && it < 90 },
            medium = scores.count { it >= 70 && it < 80 }, pass = scores.count { it >= 60 && it < 70 },
            fail = scores.count { it < 60 }, unknown = grades.count { score(it.score) == null }
        )
        val terms = grades.groupBy { termSortKey(it) }.toSortedMap().map { (_, items) ->
            val relevant = items.mapNotNull { grade ->
                val credit = credit(grade.credits) ?: return@mapNotNull null
                val point = point(grade.gradePoint) ?: return@mapNotNull null
                credit to point
            }
            val credits = relevant.sumOf { it.first }
            AcademicTermGpa(
                label = termLabel(items.first()),
                gpa = if (credits > 0) relevant.sumOf { it.first * it.second } / credits else null,
                credits = credits, courseCount = items.size,
                failed = items.count { grade ->
                    val score = score(grade.score)
                    if (score != null) score < 60.0 else (point(grade.gradePoint)?.let { it == 0.0 } ?: false)
                }
            )
        }
        return AcademicDashboard(weighted, totalCredits, earned, grades.size, failedCourses, terms, distribution)
    }

    /** 目标绩点模拟：已有成绩按学分加权，新课程假设共 [newCredits] 学分。 */
    fun project(grades: List<AcademicDashboardGrade>, targetGpa: Double, newCredits: Double): GpaProjection? {
        if (!targetGpa.isFinite() || targetGpa <= 0.0 || !newCredits.isFinite() || newCredits <= 0.0) return null
        val graded = grades.mapNotNull { grade ->
            val credit = credit(grade.credits) ?: return@mapNotNull null
            val point = point(grade.gradePoint) ?: return@mapNotNull null
            credit to point
        }
        val credits = graded.sumOf { it.first }
        val points = graded.sumOf { it.first * it.second }
        val required = (targetGpa * (credits + newCredits) - points) / newCredits
        return GpaProjection(credits, points, targetGpa, newCredits, required)
    }

    fun format(value: Double?, empty: String = "--"): String =
        if (value == null || !value.isFinite()) empty else String.format(Locale.ROOT, "%.2f", value)
}
