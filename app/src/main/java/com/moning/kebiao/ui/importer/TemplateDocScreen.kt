package com.moning.kebiao.ui.importer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.moning.kebiao.imports.template.TemplateBrief
import com.moning.kebiao.ui.SectionCard
import com.moning.kebiao.ui.SectionLine
import com.moning.kebiao.ui.SettingRow

/**
 * 导入页里内嵌的「模板说明」。
 *
 * 两条路子给人用：
 * - 想自己调 → 看下面的字段格式（和导出给 AI 的那份是**同一段文字**，不会两边跑偏）
 * - 想让 AI 干 → 一个按钮导出一份自包含的说明（含**这张表实际长什么样**），丢给 AI 就能拿到模板 JSON
 *
 * 界面里不放"复制骨架"以外的编辑功能：模板 JSON 的导入在「导入模板」页（右上角 +）。
 */
@Composable
internal fun TemplateDocContent(
    fileName: String,
    /** 有没有已经读出来的网格；没有就没法导出"含真实表格"的那份 */
    hasGrid: Boolean,
    /** 当前在用模板的 JSON；没有模板（App 不预置了）时传 null */
    currentJson: String?,
    onCopySpec: () -> Unit,
    onCopyBrief: () -> Unit,
    onExportBrief: () -> Unit,
    /** 生成文件 + 拉起系统分享（选了手机上装的 AI App 就能直接跳过去） */
    onShareBrief: () -> Unit = {},
) {
    // 注意：这里**不能**再套 verticalScroll —— 现在由外层页面（模板管理）负责滚，
    // 两层竖直滚动会让 Compose 抛 "measured with an infinity maximum height constraints" 并闪退。
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
    ) {
        SectionCard("怎么让 AI 帮你写模板") {
            Text(
                "模板的门槛全在「那几段正则」上，而这正好是 AI 擅长的 —— 但它得先知道「模板长什么样」和「这张表实际长什么样」。",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            listOf(
                "1. 在上面「模板说明 → 选一张课表文件」里选一次教务导出的文件（说明里会带上它的真实内容）",
                "2. 点下面「导出给 AI 的说明」，得到一个 .md 文件（也可以直接「分享给 AI」）",
                "3. 把整个文件丢给 AI，让它输出一份模板 JSON",
                "4. 回到本页「导入模板」把 JSON 粘进来，再去导入页选它",
            ).forEach {
                Text(
                    it,
                    Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                "⚠️ 导出的说明里含你的课表内容（姓名、课名、教室）——它是你自己的文件，但别发到不该发的地方。",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            if (!hasGrid) {
                Text(
                    "现在还没有读进任何文件，所以只能看/复制「纯格式说明」（不含表格）。",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onExportBrief,
                    enabled = hasGrid,
                    modifier = Modifier.weight(1f),
                ) { Text("导出给 AI 的说明") }
                OutlinedButton(
                    onClick = onCopyBrief,
                    enabled = hasGrid,
                    modifier = Modifier.weight(1f),
                ) { Text("复制给 AI 的说明") }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            ) {
                OutlinedButton(
                    onClick = onShareBrief,
                    enabled = hasGrid,
                    modifier = Modifier.weight(1f),
                ) { Text("分享给 AI") }
            }
            SectionLine()
            SettingRow(
                "复制纯格式说明",
                "只有字段格式，不含你的课表内容",
                onClick = onCopySpec,
            )
        }

        if (hasGrid) {
            Text(
                "要导出的说明里已经包含：任务描述 + 字段格式 + 当前模板 JSON + **「$fileName」的真实表格** + 当前识别结果 + 输出要求。",
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (currentJson != null) {
            SectionCard("参考模板：这份 JSON 可以照着改") {
                Text(
                    "写模板最省事的办法就是照它改。下面这段可以直接复制。",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CodeBlock(currentJson)
            }
        } else {
            SectionCard("还没有模板") {
                Text(
                    "App 不预置任何学校模板。按上面那四步让 AI 写一份，拿到 JSON 后去「导入模板」右上角 + 粘进来，" +
                        "再回导入页选它即可。\n\n" +
                        "在那之前，这一页仍可以先看看字段格式（下面那节），导出/复制按钮要等选过一次文件才有内容。",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SectionCard("字段格式（和导出文件里是同一段）") {
            Text(
                TemplateBrief.spec,
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** 等宽代码块：横向可滚，长 JSON 不会把界面撑破 */
@Composable
private fun CodeBlock(code: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .horizontalScroll(rememberScrollState()),
    ) {
        Text(
            code,
            Modifier
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                .padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}
