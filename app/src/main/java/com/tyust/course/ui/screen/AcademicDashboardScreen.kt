package com.tyust.course.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tyust.course.study.AcademicDashboard
import com.tyust.course.study.AcademicDashboardCalculator
import com.tyust.course.study.AcademicDashboardGrade
import com.tyust.course.study.GpaProjection
import com.tyust.course.ui.system.GlassCircleButton
import com.tyust.course.ui.system.PagePadding
import com.tyust.course.ui.system.SectionSpacing
import com.tyust.course.ui.system.SystemCard
import com.tyust.course.ui.system.SystemSectionHeader
import com.tyust.course.ui.system.SystemStatStrip
import com.tyust.course.ui.system.SystemTopBar

/** 学业看板：基于已加载的总体成绩做本地统计与绩点目标模拟，不发起网络请求。 */
@Composable
fun AcademicDashboardScreen(grades: List<GradeItemUi>, onClose: () -> Unit) {
    val mapped = remember(grades) {
        grades.map { AcademicDashboardGrade(it.courseName, it.grade, it.credits, it.gpa, it.year, it.term) }
    }
    val dashboard = remember(mapped) { AcademicDashboardCalculator.compute(mapped) }
    val scrollState = rememberScrollState()
    val headerCollapse = remember { androidx.compose.runtime.derivedStateOf { (scrollState.value / 96f).coerceIn(0f, 1f) } }
    var targetText by rememberSaveable { mutableStateOf("3.5") }
    var creditsText by rememberSaveable { mutableStateOf("20") }
    val target = targetText.trim().toDoubleOrNull()
    val newCredits = creditsText.trim().toDoubleOrNull()
    val projection = remember(mapped, target, newCredits) {
        if (target == null || newCredits == null) null else AcademicDashboardCalculator.project(mapped, target, newCredits)
    }
    Column(Modifier.fillMaxSize()) {
        SystemTopBar(
            title = "学业看板",
            subtitle = "绩点趋势与目标模拟",
            collapseFraction = headerCollapse.value,
            navigationIcon = {
                GlassCircleButton(onClick = onClose, icon = Icons.Default.Close,
                    contentDescription = "关闭", size = 34.dp)
            }
        )
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scrollState)
                .padding(horizontal = PagePadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(SectionSpacing)
        ) {
            if (grades.isEmpty()) {
                SystemSectionHeader(title = "学业看板", subtitle = "暂无成绩数据，请先在成绩页刷新总体成绩")
            } else {
                SystemCard {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("总览", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        SystemStatStrip(items = listOf(
                            "加权绩点" to AcademicDashboardCalculator.format(dashboard.weightedGpa),
                            "已获学分" to formatCredits(dashboard.earnedCredits),
                            "课程数" to dashboard.courseCount.toString(),
                            "挂科" to dashboard.failedCourses.toString()
                        ))
                    }
                }
                DistributionCard(dashboard)
                TermTrendCard(dashboard)
                SimulationCard(
                    dashboard = dashboard, targetText = targetText, creditsText = creditsText,
                    onTargetChange = { value -> targetText = value.filter { it.isDigit() || it == '.' }.take(5) },
                    onCreditsChange = { value -> creditsText = value.filter { it.isDigit() || it == '.' }.take(5) },
                    projection = projection
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun formatCredits(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(java.util.Locale.ROOT, "%.1f", value)

@Composable
private fun DistributionCard(dashboard: AcademicDashboard) {
    val d = dashboard.distribution
    val total = (d.excellent + d.good + d.medium + d.pass + d.fail).coerceAtLeast(1)
    SystemCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("成绩分布", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            listOf("优秀" to d.excellent, "良好" to d.good, "中等" to d.medium, "及格" to d.pass, "不及格" to d.fail)
                .forEach { (label, count) ->
                    BarRow(label, count.toString(), count.toFloat() / total)
                }
            if (d.unknown > 0) {
                Text("另有 ${d.unknown} 门非数值成绩（如合格/优秀等等级制）未计入分布",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TermTrendCard(dashboard: AcademicDashboard) {
    SystemCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("学期绩点趋势", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (dashboard.terms.isEmpty()) {
                Text("暂无分学期数据", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val maxGpa = maxOf(4.0, dashboard.terms.mapNotNull { it.gpa }.maxOrNull() ?: 0.0)
                dashboard.terms.forEach { term ->
                    BarRow(term.label, AcademicDashboardCalculator.format(term.gpa),
                        ((term.gpa ?: 0.0) / maxGpa).toFloat().coerceIn(0f, 1f))
                }
            }
        }
    }
}

@Composable
private fun SimulationCard(
    dashboard: AcademicDashboard, targetText: String, creditsText: String,
    onTargetChange: (String) -> Unit, onCreditsChange: (String) -> Unit, projection: GpaProjection?
) {
    SystemCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("目标绩点模拟", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("按已修课程学分加权估算：新增若干学分后，要把累计绩点拉到目标值，新课程平均需要多少绩点。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(targetText, onTargetChange, label = { Text("目标绩点") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f))
                OutlinedTextField(creditsText, onCreditsChange, label = { Text("计划新增学分") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f))
            }
            val result = when {
                projection == null -> "请输入有效的目标绩点与新增学分"
                projection.achieved -> "已达成：即使新课程平均绩点为 0，也能保持目标绩点 ${AcademicDashboardCalculator.format(projection.targetGpa)}。"
                projection.overMax -> "需要新课程平均绩点 ${AcademicDashboardCalculator.format(projection.requiredPoint)}，超过常见 4.0 单科满绩，目标偏高。"
                else -> "需要新课程平均绩点 ${AcademicDashboardCalculator.format(projection.requiredPoint)}（新增 ${formatCredits(projection.newCredits)} 学分）。"
            }
            Text(result, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text("当前已修 ${formatCredits(dashboard.totalCredits)} 学分，加权绩点 ${AcademicDashboardCalculator.format(dashboard.weightedGpa)}。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BarRow(label: String, value: String, fraction: Float) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(112.dp), maxLines = 2)
        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp)
                .clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.primary))
        }
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
            modifier = Modifier.width(40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}
