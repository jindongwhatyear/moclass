package com.moning.kebiao.imports.html

import com.moning.kebiao.imports.ImportException
import com.moning.kebiao.imports.sheet.MapSheetGrid
import com.moning.kebiao.imports.sheet.SheetGrid
import java.nio.charset.Charset

/**
 * 读"网页表格"。
 *
 * 国内教务系统很常见的一种导出：文件名是 `.xls`，内容却是一坨 HTML `<table>`
 * （服务端直接拼字符串输出，浏览器另存为就带上了 .xls 后缀）。
 * 这种文件用 OLE2/BIFF8 解析器读只会得到一句"这不是 Excel 文件"，但内容其实完全可解。
 *
 * 两个刻意的取舍：
 * - **跨行（`rowspan`）向下展开**：网页课表常把"第一大节"这类标签写成跨 2 行的单元格，
 *   不展开的话下面那一行的课会因为找不到大节标签而整行丢掉。
 *   这确实和"合并区不复制值"的约定不一致 —— 因为 HTML 的合并语义与 Excel 不同，
 *   在 HTML 里那个值本来就"属于"被跨的每一行；xls/xlsx 是同一种文件的两种存法，才必须行为一致。
 * - **跨列（`colspan`）不展开**：横向复制会凭空造出别的星期的课
 *   （去重是按 (课名,教师,地点,星期,周次) 分组的，跨列复制出来的课星期不同，合并不掉）。
 *
 * 另外 HTML 里的实体（`&nbsp;` `&#10;`）和 `<br>` 都会先还原成换行，因为课表单元格是靠换行分字段的。
 */
object HtmlTableReader {

    private val IC = RegexOption.IGNORE_CASE
    private val DOT = RegexOption.DOT_MATCHES_ALL

    /** 头 4 KB 里出现 `<table` 或 `<html` 就当网页处理（只做 ASCII 判断，不受编码影响） */
    fun looksLike(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1).lowercase()
        return head.contains("<table") || head.contains("<html")
    }

    /** 一个文件里可能有好几张表（页头一张、课表一张），取**非空格子最多**的那张 */
    fun read(bytes: ByteArray): SheetGrid {
        val html = decode(bytes)
        val tables = Regex("<table\\b[^>]*>(.*?)</table\\s*>", setOf(IC, DOT))
            .findAll(html).map { it.groupValues[1] }.toList()
        if (tables.isEmpty()) throw ImportException("这个网页文件里没有 <table> 表格，不像是课表")
        var best: SheetGrid? = null
        for (t in tables) {
            val g = parseTable(t)
            if (g.cellCount == 0) continue
            if (best == null || g.cellCount > best.cellCount) best = g
        }
        return best ?: throw ImportException("这个网页文件里的表格是空的")
    }

    // ------------------------------------------------------------ 表格 → 网格

    private class Cell(val text: String, val colspan: Int, val rowspan: Int)

    private class Carry(var remaining: Int, val colspan: Int, val text: String)

    private fun parseTable(body: String): SheetGrid {
        val rows = Regex("<tr\\b[^>]*>(.*?)</tr\\s*>", setOf(IC, DOT))
            .findAll(body).map { it.groupValues[1] }.toList()
        val perRow = rows.map { row ->
            Regex("<(t[dh])\\b([^>]*)>(.*?)</\\1\\s*>", setOf(IC, DOT))
                .findAll(row).map { m ->
                    val attrs = m.groupValues[2]
                    Cell(
                        text = cellText(m.groupValues[3]),
                        colspan = attr(attrs, "colspan"),
                        rowspan = attr(attrs, "rowspan"),
                    )
                }.toList()
        }

        val b = MapSheetGrid.Builder()
        val carry = LinkedHashMap<Int, Carry>()
        for (r in perRow.indices) {
            val occupied = HashSet<Int>()

            // 1) 还在生效的跨行格子，先铺到本行
            for ((c, e) in carry) {
                if (e.remaining <= 0) continue
                for (k in c until c + e.colspan) occupied.add(k)
                b.put(r, c, e.text)
            }

            // 2) 本行自己的格子，跳过被占住的列
            var col = 0
            for (cell in perRow[r]) {
                while (occupied.contains(col)) col++
                val cs = cell.colspan.coerceAtLeast(1)
                for (k in col until col + cs) occupied.add(k)
                b.put(r, col, cell.text)          // 跨列：只写第一格
                // remaining 记的是"包括本行在内还占几行"：本行结尾统一递减，
                // 所以下一行看到的是 rowspan-1（**不能**在这里直接写 rowspan-1，会被本行的递减再吃掉一个）
                if (cell.rowspan > 1) carry[col] = Carry(cell.rowspan, cs, cell.text)
                col += cs
            }

            // 3) 跨行计数递减，用完就清掉
            val it = carry.entries.iterator()
            while (it.hasNext()) {
                val e = it.next().value
                e.remaining--
                if (e.remaining <= 0) it.remove()
            }
        }
        return b.build()
    }

    // ------------------------------------------------------------ 单元格文本

    private fun cellText(html: String): String {
        var s = Regex("<br\\s*/?>", IC).replace(html, "\n")
        s = Regex("</(p|div|li)\\s*>", IC).replace(s, "\n")
        s = Regex("<[^>]*>").replace(s, "")
        s = unescape(s).replace('\u00A0', ' ').replace("\r\n", "\n").replace('\r', '\n')

        // 逐行去空白；连续空行压成一个（空行是"一格多课"的分隔符，不能全删）
        val out = ArrayList<String>()
        var blank = false
        for (line in s.split('\n')) {
            val t = line.trim()
            if (t.isEmpty()) {
                if (!blank && out.isNotEmpty()) out.add("")
                blank = true
            } else {
                out.add(t)
                blank = false
            }
        }
        while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.lastIndex)   // 结尾的空行（`…<br></td>`）丢掉
        return out.joinToString("\n")
    }

    private fun attr(attrs: String, name: String): Int =
        Regex("\\b$name\\s*=\\s*[\"']?(\\d+)", IC).find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 1

    private fun unescape(s: String): String {
        var r = s
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
        r = Regex("&#x([0-9A-Fa-f]+);").replace(r) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: ""
        }
        r = Regex("&#(\\d+);").replace(r) { m ->
            m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: ""
        }
        return r.replace("&amp;", "&")   // 必须最后做，否则 &amp;lt; 会被二次解码
    }

    // ------------------------------------------------------------ 编码

    /**
     * 教务系统的 HTML 有不少是 GB2312/GBK。先认 `<meta charset=...>`，
     * 认不出就按 UTF-8 试，出现替换字符（U+FFFD）再退回 GBK。
     */
    private fun decode(bytes: ByteArray): String {
        val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
        val declared = Regex("charset\\s*=\\s*[\"']?([\\w:-]+)", IC).find(head)?.groupValues?.get(1)
        if (declared != null) {
            runCatching { Charset.forName(declared.trim()) }.getOrNull()
                ?.let { return stripBom(String(bytes, it)) }
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        if (!utf8.contains('\uFFFD')) return stripBom(utf8)
        return stripBom(runCatching { String(bytes, Charset.forName("GBK")) }.getOrDefault(utf8))
    }

    private fun stripBom(s: String): String = if (s.startsWith("\uFEFF")) s.substring(1) else s
}
