package com.tyust.course.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.tyust.course.academic.plugin.*
import com.tyust.course.manager.UserManager
import com.tyust.course.model.SchoolConfig
import com.tyust.course.ui.system.*
import kotlinx.coroutines.*

private data class PendingSchoolInstall(val pkg: PluginPackage, val school: SchoolConfig, val token: Long)

/**
 * 搜索学校对话框。搜索结果只保留「插件名 / 学校名 / 安装按钮」三个元素，
 * 学校网址只在确认安装时显示，供用户核对自己的教务系统地址。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SchoolSearchDialog(schools: List<SchoolConfig>, onDismiss: () -> Unit,
    onSelected: (SchoolConfig) -> Unit, onAdded: () -> Unit, onAddManually: (String) -> Unit,
    onManage: () -> Unit) {
    val scope = rememberCoroutineScope()
    val gate = remember { SchoolSearchSession() }
    var job by remember { mutableStateOf<Job?>(null) }
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var verified by remember { mutableStateOf(false) }
    var remote by remember { mutableStateOf<List<SchoolSearchProvider>>(emptyList()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PendingSchoolInstall?>(null) }
    val installed = remember(reload, busy) {
        AcademicProviderRegistry.knownPackages()
            .filter { it.manifest.isAcademic && (it.official || AcademicProviderRegistry.isBuiltinSchoolPackage(it)) }
            .map { SchoolSearchProvider(it.manifest.id, it.manifest.name, it.manifest.version,
                AcademicProviderRegistry.school(it), installed = true) }
    }
    val rows = remember(query, schools, remote, installed) { PluginSchoolSearch.merge(query, schools, remote, installed) }
    fun cancel() { gate.cancel(); job?.cancel(); job = null; busy = false; pending = null }
    fun dismiss() { cancel(); onDismiss() }
    fun manual(name: String) { cancel(); onAddManually(name) }
    fun submit() {
        if (PluginSchoolSearch.shouldOfferAdd(query, true, verified && !loading, rows)) manual(query.trim())
    }
    DisposableEffect(Unit) { onDispose { gate.cancel(); job?.cancel() } }
    LaunchedEffect(reload) {
        loading = true; verified = false; problem = null
        try { remote = AcademicProviderRegistry.catalog().schoolEntries(); verified = true }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { problem = "无法加载已验证的学校目录：${error.message ?: "请检查网络后重试"}" }
        finally { loading = false }
    }
    fun bind(pkg: PluginPackage, requested: SchoolConfig, token: Long) {
        if (!gate.current(token)) return
        check(AcademicProviderRegistry.isCurrentPackage(pkg.manifest.id, pkg.digest)) { "适配版本已改变，请重新选择" }
        val manager = UserManager.getInstance()
        val existing = PluginSchoolSearch.existing(manager.supportedSchools, requested)
        val target = existing ?: AcademicProviderRegistry.school(pkg)
        check(AcademicProviderRegistry.matches(pkg, target)) { "适配不支持已保存的自定义地址，请保留原配置或手动添加学校" }
        // No suspension between the final session check and these small local writes.
        if (!gate.current(token)) return
        val bound = AcademicProviderRegistry.bindSchool(pkg, target)
        gate.finish(token); busy = false; onSelected(bound); onAdded()
    }
    fun activate(item: PendingSchoolInstall, approved: Boolean) {
        job = scope.launch {
            try {
                if (!gate.current(item.token)) return@launch
                val pkg = withContext(Dispatchers.IO) { AcademicProviderRegistry.packages().activateStaged(item.pkg.manifest.id, approved, item.pkg.digest) }
                ensureActive()
                if (!gate.current(item.token)) return@launch
                AcademicProviderRegistry.reload()
                pending = null
                if (pkg == null) { problem = "适配已暂存，相关任务结束后请重新选择；学校尚未切换"; gate.finish(item.token); busy = false }
                else bind(pkg, item.school, item.token)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (gate.current(item.token)) { problem = error.message; cancel() } }
        }
    }
    fun choose(row: SchoolSearchResult, provider: SchoolSearchProvider) {
        val token = gate.begin() ?: return
        busy = true; problem = null
        job = scope.launch {
            try {
                // 内置学校适配（随 App 提供）没有签名，和在线签名包一样可直接选用。
                val current = AcademicProviderRegistry.knownPackage(provider.id)
                    ?.takeIf { it.official || AcademicProviderRegistry.isBuiltinSchoolPackage(it) }
                if (current != null) { bind(current, row.school, token); return@launch }
                val candidate = AcademicProviderRegistry.catalog().update(provider.id, stageOnly = true)
                ensureActive()
                if (!gate.current(token)) return@launch
                check(candidate.manifest.version == provider.version) { "目录版本已更新，请刷新后重新选择" }
                val item = PendingSchoolInstall(candidate, row.school, token)
                if (PluginUpdatePolicy.expanded(null, candidate.manifest).isNotEmpty()) pending = item
                else activate(item, false)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (gate.current(token)) { problem = "安装未完成：${error.message.orEmpty()}"; cancel() } }
        }
    }
    SystemDialog(onDismissRequest = ::dismiss, title = { Text("搜索学校") },
        confirmButton = { SystemDialogButton(primary = true, onClick = ::dismiss) { Text("关闭") } }) {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassTextField(query, { cancel(); query = it }, Modifier.fillMaxWidth(), placeholder = "输入学校名称",
                leadingIcon = Icons.Default.Search, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SystemActionButton("搜索", ::submit, icon = Icons.Default.Search, enabled = query.isNotBlank() && !busy)
                SystemActionButton("手动添加", { manual(query.trim()) }, icon = Icons.Default.Add)
                SystemActionButton("管理学校", { cancel(); onManage() }, icon = Icons.Default.Settings)
            }
            if (loading) Text("正在查询学校适配，本地学校仍可选择…", style = MaterialTheme.typography.bodySmall)
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (!loading && !verified) SystemActionButton("重试目录查询", { reload++ })
            if (busy) Text("正在处理适配；可关闭面板取消学校切换。", style = MaterialTheme.typography.bodySmall)
            if (rows.isEmpty() && verified && !loading) Text("没有匹配学校，点击搜索可添加。")
            rows.forEach { row ->
                val hasConfigured = row.configured
                val hasBuiltin = row.builtin && !row.configured
                val total = (if (hasConfigured) 1 else 0) + (if (hasBuiltin) 1 else 0) + row.providers.size
                var index = 0
                InsetGroupedSection {
                    if (hasConfigured) {
                        val current = index
                        InsetGroupedRow(title = row.school.name, subtitle = "使用已配置学校",
                            enabled = !busy, showDivider = current < total - 1,
                            onClick = { cancel(); onSelected(row.school) },
                            trailing = {
                                SystemDialogButton(onClick = { cancel(); onSelected(row.school) }, enabled = !busy) { Text("使用") }
                            })
                        index++
                    }
                    if (hasBuiltin) {
                        val current = index
                        val useBuiltin = {
                            cancel()
                            val manager = UserManager.getInstance()
                            val existing = PluginSchoolSearch.existing(manager.supportedSchools, row.school)
                            val target = existing ?: row.school
                            if (existing == null) manager.addCustomSchool(target)
                            onAdded(); onSelected(target)
                        }
                        InsetGroupedRow(title = row.school.name, subtitle = "使用内置适配",
                            enabled = !busy, showDivider = current < total - 1,
                            onClick = useBuiltin,
                            trailing = { SystemDialogButton(onClick = useBuiltin, enabled = !busy) { Text("使用") } })
                        index++
                    }
                    row.providers.forEach { provider ->
                        val current = index
                        val available = provider.installed || provider.incompatibleReason == null
                        val label = when { !available -> "不兼容"; provider.installed -> "选择"; else -> "安装" }
                        InsetGroupedRow(title = provider.name, subtitle = row.school.name,
                            enabled = !busy && available, showDivider = current < total - 1,
                            onClick = { choose(row, provider) },
                            trailing = {
                                SystemDialogButton(onClick = { choose(row, provider) }, enabled = !busy && available) { Text(label) }
                            })
                        index++
                    }
                }
            }
        }
    }
    pending?.let { item -> SystemDialog(onDismissRequest = { cancel() }, title = { Text("安装 ${item.pkg.manifest.name}") },
        confirmButton = { SystemDialogButton(primary = true, onClick = { pending = null; activate(item, true) }) { Text("确认安装") } },
        dismissButton = { SystemDialogButton(onClick = { cancel() }) { Text("取消") } }) {
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("版本 ${item.pkg.manifest.version}")
            Text("权限：" + item.pkg.manifest.permissions.joinToString("、").ifBlank { "无额外权限" })
            val endpoint = PluginSchoolMatcher.endpoint(item.school)?.toString().orEmpty()
            if (endpoint.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text("学校教务系统网址", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(endpoint, style = MaterialTheme.typography.bodyMedium)
                Text("请确认你们学校的教务系统是否是这个网址", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
    } }
}
