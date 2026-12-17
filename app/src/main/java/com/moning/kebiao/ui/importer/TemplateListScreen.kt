package com.moning.kebiao.ui.importer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.moning.kebiao.imports.sheet.SheetGrid
import com.moning.kebiao.imports.sheet.SheetSource
import com.moning.kebiao.imports.template.ImportTemplate
import com.moning.kebiao.imports.template.TemplateBrief
import com.moning.kebiao.imports.template.TemplateStore
import com.moning.kebiao.data.model.colorAt
import com.moning.kebiao.ui.GroupLine
import com.moning.kebiao.ui.LeadingIcon
import com.moning.kebiao.ui.NavChevron
import com.moning.kebiao.ui.PageTopBar
import com.moning.kebiao.ui.SettingRow
import com.moning.kebiao.ui.SettingsGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 模板管理：**跟模板有关的一切都在这一页**。
 *
 * 2026-10-09 从「导入页里塞一个导入模板入口」整合过来（用户要求）：
 *
 * | 组 | 干什么 |
 * |---|---|
 * | 模板 | 看/导出/删除已装的模板 |
 * | 导入模板 | 粘贴 AI 给的 JSON，或者从文件导入之前导出的 `.json` |
 * | 模板说明 | 原来在导入页里的那份说明（四步流程、字段格式、给 AI 的说明导出/复制/分享）|
 *
 * 说明里的"导出给 AI"需要**一张真实表格**才有价值，所以这一页自带"选一张课表文件"：
 * 以前那个动作在导入页，现在模板相关的事在这里一次做完，不用来回跳。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TemplateListScreen(
    onBack: () -> Unit,
    /** 空态里给一条出路：去导入一次课表，顺手导出一份说明让 AI 写模板 */
    onOpenImport: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val store = remember { TemplateStore(app) }
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) }
    var showPaste by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf<ImportTemplate?>(null) }
    var pendingExport by remember { mutableStateOf<ImportTemplate?>(null) }

    // 模板说明要用的"真实表格"：在这一页直接选一张课表文件
    var sheetName by remember { mutableStateOf("") }
    var sheetGrid by remember { mutableStateOf<SheetGrid?>(null) }

    val registry = remember(version) { store.registry() }
    val myTemplates = registry.userTemplates()

    /** 给 AI 的说明；没选文件时是 null（按钮保持灰的） */
    fun buildBrief(): String? {
        val grid = sheetGrid ?: return null
        return TemplateBrief.build(
            fileName = sheetName.ifBlank { "课表文件" },
            grid = grid,
            current = myTemplates.firstOrNull(),
            diagnosis = null,
        )
    }

    fun copyToClipboard(text: String, what: String) {
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(what, text))
        Toast.makeText(app, "已复制$what", Toast.LENGTH_SHORT).show()
    }

    // ── 选一张课表文件（只为了生成给 AI 的说明，不导入任何东西）
    val pickSheet = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val name = context.pickedName(uri)
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                Toast.makeText(app, "读不出这个文件", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val grid = withContext(Dispatchers.Default) {
                runCatching { SheetSource.open(name, bytes) }.getOrNull()
            }
            if (grid == null) {
                Toast.makeText(app, "认不出这个文件的格式（支持 .xls / .xlsx / 后缀是 .xls 的网页表格）", Toast.LENGTH_LONG).show()
            } else {
                sheetName = name
                sheetGrid = grid
                Toast.makeText(app, "已读入 $name，可以导出给 AI 了", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ── 导出给 AI 的说明
    val exportBrief = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val text = buildBrief()
        if (text == null) {
            Toast.makeText(app, "先选一张课表文件", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { os -> os.write(text.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
            }
            Toast.makeText(app, if (ok) "已导出说明" else "导出失败", Toast.LENGTH_SHORT).show()
        }
    }

    // ── 导出某个模板为 .json
    val exportTemplate = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val t = pendingExport ?: return@rememberLauncherForActivityResult
        pendingExport = null
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(store.toJson(t).toByteArray(Charsets.UTF_8))
                    }
                }.isSuccess
            }
            Toast.makeText(app, if (ok) "模板已导出" else "导出失败", Toast.LENGTH_SHORT).show()
        }
    }

    // ── 从 .json 文件导入模板
    val importTemplateFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                    .getOrNull()?.toString(Charsets.UTF_8)
            }
            if (text.isNullOrBlank()) {
                Toast.makeText(app, "读不出这个文件", Toast.LENGTH_SHORT).show()
                return@launch
            }
            saveTemplate(store, text, app) {
                version++
                Toast.makeText(app, "已导入模板", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        topBar = {
            PageTopBar("模板管理", onBack) {
                IconButton(onClick = { showPaste = true }) {
                    Icon(Icons.Filled.Add, contentDescription = "粘贴 JSON 导入模板")
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            SettingsGroup("模板") {
                if (myTemplates.isEmpty()) {
                    SettingRow(
                        label = "还没有模板",
                        hint = "在下面「导入模板」里粘贴 AI 给的 JSON，或者先从文件导入一份",
                        leading = { LeadingIcon(Icons.AutoMirrored.Filled.Article, colorAt(1)) },
                    )
                    GroupLine()
                    SettingRow(
                        label = "去导入一次课表",
                        hint = "顺便导出一份带真实表格的说明，丢给 AI 让它写模板",
                        leading = { LeadingIcon(Icons.Filled.FileDownload, colorAt(0)) },
                        trailing = NavChevron,
                        onClick = onOpenImport,
                    )
                } else {
                    myTemplates.forEachIndexed { index, t ->
                        SettingRow(
                            label = t.displayName.ifBlank { t.id },
                            hint = t.note.ifBlank { t.id },
                            leading = { LeadingIcon(Icons.Filled.School, colorAt(index)) },
                            trailing = NavChevron,
                            onClick = { detail = t },
                        )
                        if (index != myTemplates.lastIndex) GroupLine()
                    }
                }
            }

            SettingsGroup("导入模板") {
                SettingRow(
                    label = "粘贴 JSON",
                    hint = "把 AI 给你的模板 JSON 贴进来",
                    leading = { LeadingIcon(Icons.Filled.Add, colorAt(2)) },
                    trailing = NavChevron,
                    onClick = { showPaste = true },
                )
                GroupLine()
                SettingRow(
                    label = "从文件导入",
                    hint = "选一个之前导出的 .json 模板文件",
                    leading = { LeadingIcon(Icons.Filled.FileUpload, colorAt(4)) },
                    trailing = NavChevron,
                    onClick = { importTemplateFile.launch(arrayOf("application/json", "*/*")) },
                )
            }

            SettingsGroup("模板说明") {
                SettingRow(
                    label = "选一张课表文件",
                    hint = if (sheetGrid == null) {
                        "导出的说明里会带上这张表的真实内容（不选也能看格式）"
                    } else {
                        "已读入，下面导出的说明会带上它的内容"
                    },
                    value = sheetName.ifBlank { "未选择" },
                    leading = { LeadingIcon(Icons.Filled.FileOpen, colorAt(3)) },
                    trailing = NavChevron,
                    onClick = {
                        pickSheet.launch(
                            arrayOf(
                                "application/vnd.ms-excel",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "*/*",
                            ),
                        )
                    },
                )
            }

            // 四步流程 / 字段格式 / 导出·复制·分享给 AI；原来是导入页里的那一份
            TemplateDocContent(
                fileName = sheetName.ifBlank { "课表文件" },
                hasGrid = sheetGrid != null,
                currentJson = myTemplates.firstOrNull()?.let { TemplateBrief.encode(it) },
                onCopySpec = { copyToClipboard(TemplateBrief.spec, "格式说明") },
                onCopyBrief = {
                    val text = buildBrief()
                    if (text == null) {
                        Toast.makeText(app, "先选一张课表文件", Toast.LENGTH_SHORT).show()
                    } else {
                        copyToClipboard(text, "给 AI 的说明")
                    }
                },
                onExportBrief = { exportBrief.launch("课表模板-给AI.md") },
                onShareBrief = {
                    val text = buildBrief()
                    if (text == null) {
                        Toast.makeText(app, "先选一张课表文件", Toast.LENGTH_SHORT).show()
                    } else if (!BriefShare.share(context, "课表模板-给AI.md", text)) {
                        Toast.makeText(app, "没有找到能接收的 App，可以改用「导出给 AI 的说明」", Toast.LENGTH_LONG).show()
                    }
                },
            )
        }
    }

    // ── 粘贴 JSON
    if (showPaste) {
        AlertDialog(
            onDismissRequest = { showPaste = false },
            title = { Text("粘贴模板 JSON") },
            text = {
                OutlinedTextField(
                    value = pasteText,
                    onValueChange = { pasteText = it },
                    label = { Text("模板 JSON") },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    saveTemplate(store, pasteText, app) { t ->
                        version++
                        showPaste = false
                        pasteText = ""
                        Toast.makeText(app, "已导入模板：${t.displayName}", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("导入") }
            },
            dismissButton = { TextButton(onClick = { showPaste = false }) { Text("取消") } },
        )
    }

    // ── 某个模板的操作面板
    detail?.let { t ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(t.displayName.ifBlank { t.id }) },
            text = {
                Column {
                    SettingRow("模板 id", value = t.id)
                    GroupLine()
                    SettingRow("导出 JSON", "导出后可以发给别人，或在别的设备上导入", onClick = {
                        detail = null
                        pendingExport = t
                        exportTemplate.launch("${t.id}.json")
                    })
                    GroupLine()
                    SettingRow("删除", "删掉这份模板；导入页会重新自动识别", onClick = {
                        store.delete(t.id)
                        version++
                        detail = null
                        Toast.makeText(app, "已删除", Toast.LENGTH_SHORT).show()
                    })
                }
            },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("关闭") } },
        )
    }
}

/** 解析并保存一段模板 JSON；成功回调拿到模板本身 */
private fun saveTemplate(
    store: TemplateStore,
    text: String,
    app: Context,
    onSaved: (ImportTemplate) -> Unit,
) {
    runCatching { store.fromJson(text) }
        .onSuccess { t ->
            store.save(t)
                .onSuccess { onSaved(t) }
                .onFailure { Toast.makeText(app, "保存失败：${it.message}", Toast.LENGTH_LONG).show() }
        }
        .onFailure { Toast.makeText(app, "JSON 解析失败：${it.message}", Toast.LENGTH_LONG).show() }
}

/** 可读的文件名 */
internal fun Context.pickedName(uri: Uri): String =
    runCatching {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "已选择的文件"
