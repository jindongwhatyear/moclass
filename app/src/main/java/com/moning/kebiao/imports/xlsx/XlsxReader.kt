package com.moning.kebiao.imports.xlsx

import com.moning.kebiao.imports.ImportException
import com.moning.kebiao.imports.sheet.MapSheetGrid
import com.moning.kebiao.imports.sheet.SheetGrid
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 读 Excel 2007 以上（.xlsx）。
 *
 * .xlsx 本质是个 ZIP，里面几张 XML：
 * `xl/workbook.xml`（工作表清单）→ `xl/_rels/workbook.xml.rels`（rId 到文件）→
 * `xl/worksheets/sheetN.xml`（单元格），字符串默认放在 `xl/sharedStrings.xml` 里用下标引用。
 *
 * 几个实现上的选择：
 * - 用 `javax.xml.parsers` 而不是 Android 的 `android.util.Xml`：后者在 JVM 单测里不存在，
 *   而这一层正是最该被单测覆盖的地方。
 * - **不解析数字格式**：xlsx 里日期/时间存的是序列号（`45500` 这种）。课表单元格几乎全是文本，
 *   真遇到数字单元格就原样当字符串交出去，模板按文本匹配即可（文档里也写明了）。
 * - **合并区域只记录不复制值**，和 BIFF8 reader 保持一致：横向复制会凭空造出别的星期的课。
 */
object XlsxReader {

    private const val CONTENT_TYPES = "[Content_Types].xml"
    private const val WORKBOOK = "xl/workbook.xml"
    private const val WORKBOOK_RELS = "xl/_rels/workbook.xml.rels"
    private const val SHARED_STRINGS = "xl/sharedStrings.xml"

    /** ZIP 魔数（`PK\x03\x04`），且包里确实写着 `[Content_Types].xml`（ZIP 头里文件名是明文，直接搜字节即可） */
    fun looksLike(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        if (bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) return false
        if (bytes[2] != 3.toByte() || bytes[3] != 4.toByte()) return false
        return indexOfAscii(bytes, CONTENT_TYPES) >= 0
    }

    fun read(bytes: ByteArray): SheetGrid {
        val entries = unzip(bytes)
        val shared = entries[SHARED_STRINGS]?.let { parseSharedStrings(it) } ?: emptyList()
        val sheetPath = firstSheetPath(entries)
        val sheetXml = entries[sheetPath]
            ?: throw ImportException("这不是有效的 .xlsx：里面没有工作表（找的是 $sheetPath）")
        val builder = MapSheetGrid.Builder()
        readSheet(sheetXml, shared, builder)
        val grid = builder.build()
        if (grid.cellCount == 0) throw ImportException("这个 .xlsx 的第一张工作表是空的")
        return grid
    }

    // ------------------------------------------------------------ ZIP

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    if (e.isDirectory) continue
                    if (!wanted(e.name)) continue
                    // ZipInputStream 读到条目末尾会返回 -1，所以 readBytes() 只吃这一个条目
                    out[e.name] = zin.readBytes()
                }
            }
        } catch (e: Exception) {
            throw ImportException("解压 .xlsx 失败：${e.message}", e)
        }
        return out
    }

    private fun wanted(name: String): Boolean = when {
        name == WORKBOOK || name == WORKBOOK_RELS || name == SHARED_STRINGS -> true
        name.startsWith("xl/worksheets/") && name.endsWith(".xml") -> true
        else -> false
    }

    // ------------------------------------------------------------ 工作表定位

    private fun firstSheetPath(entries: Map<String, ByteArray>): String {
        val wb = entries[WORKBOOK]?.let { runCatching { parseXml(it) }.getOrNull() }
        if (wb != null) {
            val sheets = wb.getElementsByTagName("sheet")
            val first = sheets.item(0) as? Element
            val rid = first?.getAttribute("r:id")?.takeIf { it.isNotBlank() }
                ?: first?.getAttribute("id")?.takeIf { it.isNotBlank() }
            if (rid != null) {
                val rels = entries[WORKBOOK_RELS]?.let { runCatching { parseXml(it) }.getOrNull() }
                val list = rels?.getElementsByTagName("Relationship")
                val target = if (list == null) null else (0 until list.length)
                    .mapNotNull { list.item(it) as? Element }
                    .firstOrNull { it.getAttribute("Id") == rid }
                    ?.getAttribute("Target")
                    ?.takeIf { it.isNotBlank() }
                if (target != null) {
                    val p = normalizeTarget(target)
                    if (entries.containsKey(p)) return p
                }
            }
        }
        return entries.keys
            .filter { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }
            .minOrNull()
            ?: "xl/worksheets/sheet1.xml"
    }

    /** `Target` 可能是绝对路径（`/xl/worksheets/sheet1.xml`）或相对 `xl/` 的路径 */
    private fun normalizeTarget(t: String): String {
        val s = t.removePrefix("/")
        return if (s.startsWith("xl/")) s else "xl/$s"
    }

    // ------------------------------------------------------------ 单元格

    private fun readSheet(xml: ByteArray, shared: List<String>, b: MapSheetGrid.Builder) {
        val doc = parseXml(xml)

        val rows = doc.getElementsByTagName("row")
        for (i in 0 until rows.length) {
            val rowEl = rows.item(i) as? Element ?: continue
            val rowIdx = rowEl.getAttribute("r").trim().toIntOrNull()?.minus(1) ?: i
            var seq = 0
            val children = rowEl.childNodes
            for (j in 0 until children.length) {
                val c = children.item(j) as? Element ?: continue
                if (c.tagName != "c") continue
                val ref = c.getAttribute("r")
                val col = if (ref.isNotBlank()) colOf(ref) else seq
                seq = col + 1
                val text = valueOf(c, shared)
                if (text.isNotEmpty()) b.put(rowIdx, col, text)
            }
        }

        val merges = doc.getElementsByTagName("mergeCell")
        for (i in 0 until merges.length) {
            val e = merges.item(i) as? Element ?: continue
            val parts = e.getAttribute("ref").split(":")
            if (parts.size != 2) continue
            val a = rowColOf(parts[0]) ?: continue
            val z = rowColOf(parts[1]) ?: continue
            b.merge(a[0], z[0], a[1], z[1])
        }
    }

    private fun valueOf(c: Element, shared: List<String>): String {
        val raw = when (c.getAttribute("t")) {
            "s" -> {
                val idx = firstChildText(c, "v")?.trim()?.toIntOrNull() ?: return ""
                shared.getOrNull(idx).orEmpty()
            }
            "inlineStr" -> c.getElementsByTagName("is").item(0)?.textContent.orEmpty()
            "str" -> firstChildText(c, "v").orEmpty()
            "b" -> if (firstChildText(c, "v")?.trim() == "1") "TRUE" else "FALSE"
            else -> firstChildText(c, "v").orEmpty()
        }
        return raw.replace("\r\n", "\n").replace('\r', '\n')
    }

    private fun firstChildText(parent: Element, tag: String): String? {
        val list = parent.getElementsByTagName(tag)
        if (list.length == 0) return null
        return list.item(0).textContent
    }

    private fun parseSharedStrings(xml: ByteArray): List<String> {
        val doc = parseXml(xml)
        val list = doc.getElementsByTagName("si")
        return (0 until list.length).map {
            list.item(it).textContent.replace("\r\n", "\n").replace('\r', '\n')
        }
    }

    // ------------------------------------------------------------ 小工具

    /** `B3` → 列号 1；越界/纯数字返回 -1 */
    private fun colOf(ref: String): Int {
        var n = 0
        for (ch in ref) {
            val u = ch.uppercaseChar()
            if (u < 'A' || u > 'Z') break
            n = n * 26 + (u - 'A' + 1)
        }
        return n - 1
    }

    /** `B3` → `[2, 1]`（0 起的行、列） */
    private fun rowColOf(ref: String): IntArray? {
        val m = Regex("^([A-Za-z]+)(\\d+)$").find(ref.trim()) ?: return null
        val row = m.groupValues[2].toIntOrNull() ?: return null
        return intArrayOf(row - 1, colOf(m.groupValues[1]))
    }

    private fun indexOfAscii(hay: ByteArray, needle: String): Int {
        val n = needle.toByteArray(Charsets.US_ASCII)
        outer@ for (i in 0..hay.size - n.size) {
            for (j in n.indices) if (hay[i + j] != n[j]) continue@outer
            return i
        }
        return -1
    }

    private fun parseXml(data: ByteArray): org.w3c.dom.Document {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = false
        runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        return f.newDocumentBuilder().parse(ByteArrayInputStream(data))
    }
}
