package com.moning.kebiao.imports.sheet

import com.moning.kebiao.imports.ImportException
import com.moning.kebiao.imports.html.HtmlTableReader
import com.moning.kebiao.imports.xls.Biff8Reader
import com.moning.kebiao.imports.xls.Ole2Reader
import com.moning.kebiao.imports.xlsx.XlsxReader

/** 认得出来的文件形态 */
enum class SheetFormat(val label: String) {
    XLS("Excel 97-2003（.xls）"),
    XLSX("Excel 2007 以上（.xlsx）"),
    HTML("网页表格（HTML）"),
}

/**
 * 打开课表文件：**嗅探格式 → 交给对应的 reader → 得到一张 [SheetGrid]**。
 *
 * 上层（模板解析、导入页、诊断视图）只调这里，不再关心文件到底是哪种格式。
 * 嗅探顺序有讲究：先按**魔数**排（OLE2 / ZIP 都是硬特征），最后才看像不像 HTML，
 * 免得一个内容是 HTML 的 .xls 被别的分支抢走。
 */
object SheetSource {

    /** 认格式；认不出来返回 null（不抛异常，供导入页做提示用） */
    fun sniff(bytes: ByteArray): SheetFormat? = when {
        bytes.isEmpty() -> null
        Ole2Reader.looksLikeOle2(bytes) -> SheetFormat.XLS
        XlsxReader.looksLike(bytes) -> SheetFormat.XLSX
        HtmlTableReader.looksLike(bytes) -> SheetFormat.HTML
        else -> null
    }

    /**
     * 打开并返回网格。
     *
     * @param fileName 只用于报错信息（"认不出 xxx.xls 是什么格式"），不影响解析
     */
    fun open(fileName: String, bytes: ByteArray): SheetGrid {
        if (bytes.isEmpty()) throw ImportException("文件是空的")
        return when (sniff(bytes)) {
            SheetFormat.XLS -> openBiff8(bytes)
            SheetFormat.XLSX -> XlsxReader.read(bytes)
            SheetFormat.HTML -> HtmlTableReader.read(bytes)
            null -> throw ImportException(
                "认不出「$fileName」是什么格式（支持 .xls、.xlsx，以及后缀是 .xls 但内容是网页表格的文件）。" +
                    "如果这是你们学校专用的导出格式，可以到「导入模板」里为它新建一个模板。"
            )
        }
    }

    private fun openBiff8(bytes: ByteArray): SheetGrid {
        val ole = try {
            Ole2Reader(bytes)
        } catch (e: Exception) {
            throw ImportException("解析 Excel 容器失败：${e.message}", e)
        }
        val wb = try {
            ole.stream("Workbook")
        } catch (e: Exception) {
            throw ImportException("文件里没有 Workbook 流，可能不是课表文件", e)
        }
        return Biff8Reader(wb)
    }
}
