package com.moning.kebiao.ui.importer

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moning.kebiao.data.ImportUndo
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.data.model.Period
import com.moning.kebiao.imports.ImportException
import com.moning.kebiao.imports.ImportedTimetable
import com.moning.kebiao.imports.SemesterMapper
import com.moning.kebiao.imports.sheet.SheetGrid
import com.moning.kebiao.imports.sheet.SheetSource
import com.moning.kebiao.imports.sheet.toRows
import com.moning.kebiao.imports.template.ParseDiagnosis
import com.moning.kebiao.imports.template.TemplateBrief
import com.moning.kebiao.imports.template.TemplateParser
import com.moning.kebiao.imports.template.TemplateStore
import com.moning.kebiao.notify.ReminderScheduler
import com.moning.kebiao.schedule.formatClock
import com.moning.kebiao.ui.PageTopBar
import com.moning.kebiao.ui.SectionCard
import com.moning.kebiao.ui.SectionLine
import com.moning.kebiao.ui.SettingRow
import com.moning.kebiao.ui.Stepper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 导入方式 */
private enum class ImportMode { REPLACE_CURRENT, AS_NEW_SEMESTER }

/** 可读的文件名 */
private fun Context.displayName(uri: Uri): String =
    runCatching {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "已选择的文件"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    onBack: () -> Unit,
    /** App 现在不内置任何模板，所以"还没有模板"时要能直接去「导入模板」页 */
    onOpenTemplates: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val repository = remember { Repository(app) }
    val store = remember { TemplateStore(app) }
    /** 用户可能在「调模板」里刚存了一份新模板，所以 registry 要是状态、存完能刷新 */
    var registry by remember { mutableStateOf(store.registry()) }
    /** 进页面时一个模板都没有 → 弹窗指出路（选文件之前就说，别等报错） */
    var noTemplateDialog by remember { mutableStateOf(registry.all().isEmpty()) }

    var fileName by remember { mutableStateOf("") }
    var rawBytes by remember { mutableStateOf<ByteArray?>(null) }
    var parsed by remember { mutableStateOf<ImportedTimetable?>(null) }
    /** 读出来一次就留着：诊断视图要摊开它，换模板重解析也不用再解一遍容器 */
    var grid by remember { mutableStateOf<SheetGrid?>(null) }
    /** 最近一次解析的体检报告（成功也有，失败时最关键） */
    var diagnosis by remember { mutableStateOf<ParseDiagnosis?>(null) }
    var templateId by remember { mutableStateOf(registry.all().firstOrNull()?.id ?: "") }
    var templateMenu by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var autoDetected by remember { mutableStateOf(false) }
    /** 向导当前步：1 选文件 / 2 核对 / 3 导入方式 */
    var step by remember { mutableStateOf(1) }
    /** 「更多设置」是否展开（开学日期与节数默认收起） */
    var showAdvanced by remember { mutableStateOf(false) }
    /** 是否正在"用这份文件调模板"（P4 的可视化模板编辑器） */
    var tuning by remember { mutableStateOf(false) }
    /** 是否正在看内嵌的「模板说明」（导出的给 AI 的说明也在这里发起） */
    /** 导入成功后的门数（非 null 就是"刚导完"，弹窗给撤销/完成） */
    var importedCount by remember { mutableStateOf<Int?>(null) }
    var canUndo by remember { mutableStateOf(false) }
    val undoFile = remember { ImportUndo.file(app) }

    var firstMonday by remember { mutableStateOf(SemesterMapper.defaultFirstMonday()) }
    var datePicker by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(ImportMode.REPLACE_CURRENT) }
    var semesterName by remember { mutableStateOf("") }
    var morningCount by remember { mutableStateOf(2) }
    var afternoonCount by remember { mutableStateOf(2) }
    var eveningCount by remember { mutableStateOf(3) }

    val template = registry.byId(templateId)

    /** 把一次解析结果落到界面上（成功与失败都走这里，免得两处漏字段） */
    fun applyOutcome(g: SheetGrid, d: ParseDiagnosis) {
        grid = g
        diagnosis = d
        val r = d.timetable
        if (r == null) {
            parsed = null
            error = d.error ?: "没有解析到任何课程"
        } else {
            parsed = r
            // 解出来了就直接进第 2 步核对页（选完文件、或调好模板回来，都走这里）
            step = 2
            semesterName = SemesterMapper.suggestSemesterName(r)
            val (m, a, e) = SemesterMapper.guessParts(r.periods)
            morningCount = m
            afternoonCount = a
            eveningCount = e
        }
    }

    /** 读文件失败时清干净：不要留着上一份文件的诊断误导用户 */
    fun clearFile(message: String) {
        parsed = null
        diagnosis = null
        grid = null
        error = message
    }

    // 解析：选好文件或换模板后重跑
    fun parse() {
        val bytes = rawBytes ?: return
        val t = template ?: return
        busy = true
        error = ""
        scope.launch {
            val opened = withContext(Dispatchers.Default) { runCatching { SheetSource.open(fileName, bytes) } }
            val g = opened.getOrNull()
            if (g == null) {
                val e = opened.exceptionOrNull()
                busy = false
                clearFile((e as? ImportException)?.message ?: e?.message ?: "读不出这个文件")
                return@launch
            }
            val d = withContext(Dispatchers.Default) { TemplateParser.diagnose(g, t) }
            busy = false
            applyOutcome(g, d)
        }
    }

    val clipboard = LocalClipboardManager.current

    /** 拼一份可以整篇丢给 AI 的说明（含真实表格，这是 AI 能写出模板的关键） */
    fun buildBrief(): String? {
        val g = grid ?: return null
        return TemplateBrief.build(
            fileName = fileName.ifBlank { "课表文件" },
            grid = g,
            current = template,
            diagnosis = diagnosis,
        )
    }

    fun copyToClipboard(text: String, what: String) {
        clipboard.setText(AnnotatedString(text))
        Toast.makeText(app, "已复制$what", Toast.LENGTH_SHORT).show()
    }

    /** 真正落库：底部按钮调用它 */
    fun doImport() {
        val timetable = parsed ?: return
        val total = morningCount + afternoonCount + eveningCount
        if (total <= 0) {
            Toast.makeText(app, "节数不能为 0", Toast.LENGTH_SHORT).show()
            return
        }
        busy = true
        scope.launch {
            // 导入是破坏性的（「替换当前学期」会清掉现有课表），先把现场存一份，
            // 成功之后才有资格给「撤销」。
            val before = repository.loadSnapshotNow()
            before?.let { ImportUndo.save(undoFile, it.semester, it.courses) }

            val ok = runCatching {
                val periods: List<Period> = SemesterMapper.toPeriods(timetable, total)
                val semester = SemesterMapper.toSemester(
                    timetable = timetable,
                    firstMonday = firstMonday,
                    periods = periods,
                    name = if (mode == ImportMode.AS_NEW_SEMESTER) semesterName else timetable.termName,
                    morning = morningCount,
                    afternoon = afternoonCount,
                    evening = eveningCount,
                    weekendEnabled = timetable.courses.any { it.dayOfWeek >= 6 },
                )
                val courses = SemesterMapper.toCourses(timetable)
                when (mode) {
                    ImportMode.REPLACE_CURRENT -> repository.applyImport(semester, courses)
                    ImportMode.AS_NEW_SEMESTER -> {
                        val newId = repository.importAsNewSemester(semester, courses)
                        // 撤销时要把这个新建的学期删掉
                        ImportUndo.markCreated(undoFile, newId)
                    }
                }
                SettingsStore.current
            }.onFailure {
                Toast.makeText(app, "导入失败：${it.message}", Toast.LENGTH_LONG).show()
            }
            busy = false
            if (ok.isSuccess) {
                ReminderScheduler.reschedule(app)
                importedCount = timetable.courses.size
                canUndo = before != null && ImportUndo.available(undoFile)
            } else {
                ImportUndo.clear(undoFile)   // 没导成，别留一份快照误导用户
            }
        }
    }

    /**
     * 撤销上一次导入。
     *
     * 「导入为新学期」要先删掉新建的那个学期；然后把导入前的学期内容原样写回去并切为当前。
     * 快照是**一次性**的：`take()` 读完即删，撤销只有一次机会。
     */
    fun undoImport() {
        val point = ImportUndo.take(undoFile) ?: return
        busy = true
        scope.launch {
            val ok = runCatching {
                point.createdSemesterId?.let { repository.deleteSemester(it) }
                repository.saveSemester(point.semester)
                repository.replaceCourses(point.semester.id, point.courses)
                repository.setActiveSemester(point.semester.id)
                SettingsStore.current
            }.onFailure {
                Toast.makeText(app, "撤销失败：${it.message}", Toast.LENGTH_LONG).show()
            }
            busy = false
            if (ok.isSuccess) {
                ReminderScheduler.reschedule(app)
                Toast.makeText(app, "已撤销，课表恢复成导入前", Toast.LENGTH_SHORT).show()
                onBack()
            }
        }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            error = ""
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            busy = false
            if (bytes == null || bytes.isEmpty()) {
                clearFile("读取文件失败")
                return@launch
            }
            fileName = context.displayName(uri)
            rawBytes = bytes
            // 容器只解一次，后面换模板、自动识别、诊断都复用这张网格
            val g = withContext(Dispatchers.Default) { runCatching { SheetSource.open(fileName, bytes) }.getOrNull() }
            if (g == null) {
                clearFile("读不出这个文件：既不是 Excel，也不像网页表格")
                return@launch
            }
            // 先按当前模板解析；失败则自动试一遍所有模板
            val t = template
            var d = t?.let { TemplateParser.diagnose(g, it) }
            if (d?.timetable == null) {
                val hit = withContext(Dispatchers.Default) {
                    registry.autoDetect(fileName, bytes) { _, tt -> TemplateParser.parseGrid(g, tt) }
                }
                if (hit != null) {
                    templateId = hit.first.id
                    autoDetected = true
                    d = withContext(Dispatchers.Default) { TemplateParser.diagnose(g, hit.first) }
                }
            }
            if (d != null && d.timetable != null) {
                applyOutcome(g, d)
                step = 2
            } else {
                autoDetected = false
                // 关键：**一个模板都没有时也要把网格留住**。
                // 这份网格是"导出一份说明给 AI"的全部价值所在 —— 早先这里走 clearFile()
                // 把 grid 一起清掉，导致"App 不预置模板 + 用户还没建模板"这个默认状态下
                // 根本导不出说明（踩过）。
                grid = g
                diagnosis = d
                parsed = null
                error = "没有模板能解析这个文件。可以到「导入模板」里为你的学校新建一个，" +
                    "或者导出一份说明让 AI 帮你写。"
            }
        }
    }

    val exportBrief = rememberLauncherForActivityResult(
        // 用 text/markdown，系统文件管理器才会保留 .md 后缀（text/plain 会被补成 .md.txt）
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val text = buildBrief()
        if (text == null) {
            Toast.makeText(app, "先选一次课表文件，说明里才能带上真实表格", Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                        ?: error("无法写入")
                }.isSuccess
            }
            Toast.makeText(
                app,
                if (ok) "已导出，整个文件丢给 AI 即可" else "导出失败",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    LaunchedEffect(templateId) {
        if (rawBytes != null) parse()
    }

    Scaffold(
        topBar = {
            if (tuning) {
                PageTopBar("用这份文件调模板", onBack = { tuning = false })
            } else {
                PageTopBar("从教务系统导入", onBack = onBack)
            }
        },
        bottomBar = {
            if (tuning) return@Scaffold
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (step > 1) {
                        OutlinedButton(
                            onClick = { step-- },
                            modifier = Modifier.weight(1f),
                        ) { Text("上一步") }
                    }
                    if (step < 3) {
                        Button(
                            onClick = { step++ },
                            enabled = parsed != null && !busy,
                            modifier = Modifier.weight(1f),
                        ) { Text(if (step == 1) "下一步 · 核对" else "下一步 · 导入方式") }
                    } else {
                        Button(
                            onClick = { doImport() },
                            enabled = parsed != null && !busy,
                            modifier = Modifier.weight(1f),
                        ) { Text(if (busy) "导入中…" else "开始导入") }
                    }
                }
            }
        },
    ) { padding ->
        // 「一个模板都没有」是**选文件之前**就该说清楚的事：先弹窗给出路，别等用户挑完文件才报错
        // （见 docs/设置逻辑方案.md §3.5）。这条只在进页面时判一次，取消后不再骚扰。
        if (noTemplateDialog) {
            AlertDialog(
                onDismissRequest = { noTemplateDialog = false },
                title = { Text("还没有导入模板") },
                text = {
                    Text(
                        "每所学校的课表格式都不一样，需要先有一份「模板」才能解析。\n\n" +
                            "可以让 AI 帮你写一份，也可以用手上的文件现场调。",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        noTemplateDialog = false
                        onOpenTemplates()
                    }) { Text("去模板管理") }
                },
                dismissButton = {
                    TextButton(onClick = { noTemplateDialog = false }) { Text("取消") }
                },
            )
        }

        val tunerGrid = grid
        if (tuning && tunerGrid != null && template != null) {
            Column(Modifier.padding(padding).fillMaxSize()) {
                TemplateTuner(
                    grid = tunerGrid,
                    initial = template,
                    store = store,
                    onClose = { tuning = false },
                    onSaved = { saved ->
                        // 刷新仓库让新模板可见；换 templateId 会触发 LaunchedEffect 重新解析。
                        // 这里不能直接调 parse() —— 那个闭包里的 template 还是旧的那份。
                        registry = store.registry()
                        templateId = saved.id
                        tuning = false
                    },
                )
            }
            return@Scaffold
        }

        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
        ) {
            StepBar(step) { step = it }

            // ── 第 1 步：选文件
            if (step == 1) {
                SectionCard("选择导出的课表文件") {
                    SettingRow(
                        "选择文件",
                        if (fileName.isBlank()) "支持 .xls、.xlsx，以及后缀是 .xls 的网页表格" else fileName,
                        onClick = { pickFile.launch(arrayOf("application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "*/*")) },
                    )
                    SectionLine()
                    if (registry.all().isEmpty()) {
                        // App 不预置任何学校模板：说清楚下一步该干什么，别让用户对着"未选择"发呆
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text("还没有任何模板", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "App 不预置学校模板。写模板最省事的办法是让 AI 写：到「模板管理」里选一张课表文件，" +
                                    "导出说明丢给 AI；拿回 JSON 后在同一页粘进去。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = onOpenTemplates,
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                            ) { Text("去模板管理") }
                        }
                        SectionLine()
                    }
                    // 模板：自动识别优先；识别不出来时用户才需要手动换
                    if (registry.all().isNotEmpty()) Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("导入模板", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (autoDetected) "已自动识别：${template?.displayName ?: "-"}"
                                else template?.displayName ?: "未选择",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(onClick = { templateMenu = true }, enabled = registry.all().size > 1) {
                            Text("更换")
                        }
                        DropdownMenu(expanded = templateMenu, onDismissRequest = { templateMenu = false }) {
                            registry.all().forEach { t ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(t.displayName)
                                            if (t.note.isNotBlank()) {
                                                Text(t.note, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    },
                                    onClick = { templateId = t.id; templateMenu = false },
                                )
                            }
                        }
                    }
                }

                if (busy) {
                    Row(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) { CircularProgressIndicator() }
                }

                if (error.isNotBlank()) {
                    Card(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    ) {
                        Text(
                            error,
                            Modifier.padding(14.dp),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                // 失败时把体检报告留在第 1 步：看完就知道该改哪里。
                // 一个模板都没有时 diagnosis 是 null，但**原始表格仍然要摊开** ——
                // 那是"导出一份说明给 AI"唯一的数据来源。
                val d = diagnosis
                val g = grid
                if (parsed == null && (d != null || g != null)) {
                    if (d != null) DiagnosisCard(d)
                    if (g != null) {
                        RawTableCard(g)
                        if (template != null) {
                            OutlinedButton(
                                onClick = { tuning = true },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            ) { Text("用这份文件调模板") }
                        }
                        Button(
                            onClick = { exportBrief.launch("课表模板-给AI.md") },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        ) { Text("导出一份说明给 AI") }
                        Text(
                            "说明里含这张表的真实内容（格子原文" +
                                (if (d != null) "、当前识别结果" else "") +
                                "），AI 照着就能写出模板；也会写明它该输出什么。",
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val r = parsed

            // ── 第 2 步：核对
            if (step == 2 && r != null) {
                SectionCard("确认解析结果") {
                    InfoRow("学校", r.school)
                    if (r.student.isNotBlank()) InfoRow("学生", r.student)
                    if (r.termName.isNotBlank()) InfoRow("学期", r.termName)
                    if (r.className.isNotBlank()) InfoRow("班级", r.className)
                    if (r.department.isNotBlank()) InfoRow("院系", r.department)
                    InfoRow("课程数", "${r.courses.size} 门")
                    InfoRow("节次", "${r.periods.size} 小节")
                }

                if (r.warnings.isNotEmpty()) {
                    Card(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text("需要注意", fontWeight = FontWeight.Medium)
                            r.warnings.forEach {
                                Text("· $it", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                SectionCard("课程预览") {
                    TimetableThumbnail(r)
                    SectionLine()
                    r.courses.take(12).forEach { c ->
                        InfoRow(
                            "${dayName(c.dayOfWeek)} 第${c.startUnit}-${c.endUnit}节",
                            "${c.name}${if (c.location.isNotBlank()) " · ${c.location}" else ""}" +
                                "   ${weekText(c.startWeek, c.endWeek, c.parity.name)}",
                        )
                    }
                    if (r.courses.size > 12) {
                        InfoRow("", "…… 还有 ${r.courses.size - 12} 门")
                    }
                }
            }

            // ── 第 3 步：导入方式
            if (step == 3 && r != null) {
                SectionCard("导入方式") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = mode == ImportMode.REPLACE_CURRENT,
                            onClick = { mode = ImportMode.REPLACE_CURRENT },
                            label = { Text("替换当前学期") },
                        )
                        FilterChip(
                            selected = mode == ImportMode.AS_NEW_SEMESTER,
                            onClick = { mode = ImportMode.AS_NEW_SEMESTER },
                            label = { Text("导入为新学期") },
                        )
                    }
                    Text(
                        when (mode) {
                            ImportMode.REPLACE_CURRENT -> "会清空当前学期的课程与作息，再写入这份课表。"
                            ImportMode.AS_NEW_SEMESTER -> "新建一个学期并切为当前学期，原来那份课表保留不变。"
                        },
                        Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (mode == ImportMode.AS_NEW_SEMESTER) {
                        OutlinedTextField(
                            value = semesterName,
                            onValueChange = { semesterName = it },
                            label = { Text("新学期名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        )
                    }
                }

                SectionCard("更多设置") {
                    Text(
                        "开学日期与节数已按文件解析结果推断，通常不用改。",
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SettingRow(
                        "开学日期与作息",
                        "第 1 周周一 ${firstMonday.ifBlank { "未选择" }} · ${morningCount}+${afternoonCount}+${eveningCount} 节",
                        onClick = { showAdvanced = !showAdvanced },
                    )
                    if (showAdvanced) {
                        SettingRow(
                            "第 1 周周一",
                            firstMonday.ifBlank { "未选择" },
                            onClick = { datePicker = true },
                        )
                        SectionLine()
                        Stepper(
                            label = "上午节数",
                            value = morningCount,
                            range = 0..8,
                            onValueChange = { morningCount = it },
                            suffix = "节",
                        )
                        SectionLine()
                        Stepper(
                            label = "下午节数",
                            value = afternoonCount,
                            range = 0..8,
                            onValueChange = { afternoonCount = it },
                            suffix = "节",
                        )
                        SectionLine()
                        Stepper(
                            label = "晚上节数",
                            value = eveningCount,
                            range = 0..6,
                            onValueChange = { eveningCount = it },
                            suffix = "节",
                        )
                        if (morningCount + afternoonCount + eveningCount != r.periods.size) {
                            Text(
                                "当前合计 ${morningCount + afternoonCount + eveningCount} 节，文件里是 ${r.periods.size} 节——不一致会导致部分课程找不到时间，建议调成一致",
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
    val doneCount = importedCount
    if (doneCount != null) {
        AlertDialog(
            onDismissRequest = { importedCount = null; onBack() },
            title = { Text("已导入 $doneCount 门课程") },
            text = {
                Text(
                    if (canUndo) "导入前的课表已经自动存了一份，点「撤销」可以完全退回去。"
                    else "导入完成。",
                )
            },
            confirmButton = {
                if (canUndo) {
                    TextButton(onClick = { importedCount = null; undoImport() }) { Text("撤销") }
                }
            },
            dismissButton = {
                TextButton(onClick = { importedCount = null; onBack() }) { Text("完成") }
            },
        )
    }

    if (datePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = runCatching {
                LocalDate.parse(firstMonday).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull(),
        )
        DatePickerDialog(
            onDismissRequest = { datePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        firstMonday = Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate().toString()
                    }
                    datePicker = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { datePicker = false }) { Text("取消") } },
        ) { DatePicker(state = state) }
    }
}

/** 向导顶部的三步指示器：点一下就能跳回已走过的步骤 */
@Composable
private fun StepBar(step: Int, onPick: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf("选文件", "核对", "导入方式").forEachIndexed { i, name ->
            val n = i + 1
            FilterChip(
                selected = n == step,
                onClick = { onPick(n) },
                label = { Text("$n $name") },
            )
        }
    }
}

/** 缩略图配色：按课名取色，同一门课每次颜色都一样 */
private val PREVIEW_COLORS = listOf(
    Color(0xFF5B8DEF), Color(0xFFE0803C), Color(0xFF3FAE7A), Color(0xFFB05BC9),
    Color(0xFFD05A6E), Color(0xFF3F9FB0), Color(0xFF8C7AE6), Color(0xFFC9A227),
)

private fun previewColor(name: String): Color {
    val h = name.hashCode()
    return PREVIEW_COLORS[(if (h < 0) -(h + 1) else h) % PREVIEW_COLORS.size]
}

/**
 * 缩略周课表：把解出来的课按「星期 × 节次」画一遍。
 *
 * 读 12 行「周一 第1-2节 机器学习」远不如看一眼格子来得快 —— 这一步是给用户
 * "这确实是我想导的那份课表"的最后一眼。
 *
 * 有意**不做单双周过滤**：缩略图只回答"课落在哪几天哪几节"，
 * 真按周次过滤反而会让"第 3 周才开始的课"凭空消失。图下面写明了这一点。
 */
@Composable
private fun TimetableThumbnail(t: ImportedTimetable) {
    val days = (1..7).filter { d -> t.courses.any { it.dayOfWeek == d } }
    val maxUnit = t.courses.maxOfOrNull { it.endUnit } ?: return
    if (days.isEmpty()) return
    val rowH = 24.dp
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = THUMB_HEAD_WIDTH)) {
            days.forEach { d ->
                Text(
                    dayName(d),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(rowH * maxUnit)) {
            // 底：节次号 + 格子
            Column(Modifier.fillMaxSize()) {
                repeat(maxUnit) { i ->
                    Row(Modifier.fillMaxWidth().height(rowH)) {
                        Text(
                            "${i + 1}",
                            Modifier.width(THUMB_HEAD_WIDTH),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        days.forEach { _ ->
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            )
                        }
                    }
                }
            }
            // 上：课程块（列宽权重与底图一致，所以对得齐）
            Row(Modifier.fillMaxSize()) {
                Spacer(Modifier.width(THUMB_HEAD_WIDTH))
                days.forEach { d ->
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        t.courses.filter { it.dayOfWeek == d }.forEach { c ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(rowH * (c.endUnit - c.startUnit + 1) - 2.dp)
                                    .offset(y = rowH * (c.startUnit - 1) + 1.dp)
                                    .background(previewColor(c.name), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 3.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    c.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            "缩略图只按星期与节次画，不含单双周过滤。",
            Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

@Composable
internal fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (label.isNotBlank()) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
        }
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun dayName(day: Int): String =
    listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日").getOrElse(day - 1) { "周$day" }

private fun weekText(start: Int, end: Int, parity: String): String {
    val base = if (start == end) "$start 周" else "$start-$end 周"
    return when (parity) {
        "ODD" -> "$base 单周"
        "EVEN" -> "$base 双周"
        else -> base
    }
}

/** 供别处复用：把作息渲染成一行摘要 */
fun periodsSummary(periods: List<Period>): String =
    if (periods.isEmpty()) "未设置" else "${formatClock(periods.first().start)} - ${formatClock(periods.last().end)}"

/** 诊断表格最多铺几行，纯粹为了别把界面撑爆（列宽在 TemplateTuner.kt 里，两处共用） */
private const val MAX_DIAG_ROWS = 60

/** 缩略图左侧节次号那一条的宽度 */
private val THUMB_HEAD_WIDTH = 22.dp

/**
 * 体检报告：模板认为表头/数据在哪一行、App 真正读到了什么。
 *
 * 模板不匹配时，这张卡是用户唯一能自己看出问题在哪的地方 ——
 * 只报一句"没有解析到任何课程"，用户既没法排查，也没法改模板。
 */
@Composable
private fun DiagnosisCard(d: ParseDiagnosis) {
    SectionCard("体检报告 · ${d.templateName}") {
        Text(
            if (d.timetable == null) {
                "这份文件没解析出课程。下面每一行都是 App 真正读到的东西，和原始表格对一下，就大概知道模板哪里不对了。"
            } else {
                "解析成功。下面是这次用到的行与列。"
            },
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        InfoRow("标题行", "第 ${d.titleRow + 1} 行：${d.titleText.ifBlank { "（空）" }}")
        InfoRow("校名匹配", if (d.titleMatched) "成功" else "失败 —— 模板的标题规则与这一行对不上")
        InfoRow("信息行", "第 ${d.metaRow + 1} 行：${d.metaText.ifBlank { "（空）" }}")
        InfoRow(
            "星期表头",
            "第 ${d.dayHeaderRow + 1} 行：" + if (d.dayColumns.isEmpty()) {
                "一列都没认出星期（模板的「星期表头行」很可能指错了行）"
            } else {
                d.dayColumns.entries.joinToString("，") { "${columnName(it.key)}=${it.value}" }
            },
        )
        InfoRow(
            "数据行",
            if (d.dataRowTo >= 0) {
                "第 ${d.dataRowFrom + 1} ~ ${d.dataRowTo + 1} 行（模板写死）"
            } else {
                "从第 ${d.dataRowFrom + 1} 行起，自动扫到第 ${d.lastRowScanned + 1} 行"
            },
        )
        InfoRow("大节标签列", "${columnName(d.majorLabelColumn)} 列")
        InfoRow("认出的大节", if (d.sections.isEmpty()) "一行都没有" else "${d.sections.size} 行")
        d.sections.take(6).forEach { s ->
            val detail = if (s.units.isEmpty()) "节次没认出来" else "节次 ${s.units.joinToString(",")}"
            InfoRow("· 第 ${s.row + 1} 行", "${s.text} → $detail")
        }
        if (d.sections.size > 6) InfoRow("", "…… 还有 ${d.sections.size - 6} 行")
        InfoRow("切出课程块", "${d.blocks} 块")
        InfoRow("结果", d.timetable?.let { "${it.courses.size} 门课程" } ?: (d.error ?: "没有解析到任何课程"))
    }
}

/** 把读到的网格原样铺开，让用户自己对照体检报告里的行号与列名 */
@Composable
private fun RawTableCard(grid: SheetGrid) {
    val columns = remember(grid) { grid.toRows().maxOfOrNull { it.size } ?: 0 }
    val rows = remember(grid) { minOf(grid.lastRow + 1, MAX_DIAG_ROWS) }
    SectionCard("读到的原始表格") {
        Text(
            "$columns 列 × 前 $rows 行（左上角是 A1）。体检报告里的「A 列」「第 3 行」就是下面这几个格子。",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SheetTableView(grid, marks = null, maxRows = MAX_DIAG_ROWS)
    }
}
