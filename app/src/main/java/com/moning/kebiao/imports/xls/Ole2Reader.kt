package com.moning.kebiao.imports.xls

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 最小可用的 OLE2 / CFB（复合文档）读取器，只读，够取 `Workbook` 流即可。
 *
 * 为什么自己写：教务系统导出的 `.xls` 是 BIFF8 二进制格式，Android 上没有现成解析库，
 * 而引入 Apache POI 会让 APK 膨胀十几 MB。课表文件很小（十几 KB），自己解足够。
 */
internal class Ole2Reader(private val data: ByteArray) {

    companion object {
        private const val FREESECT = 0xFFFFFFFFL
        private const val ENDOFCHAIN = 0xFFFFFFFEL
        private const val SIGNATURE = "D0CF11E0A1B11AE1"

        fun looksLikeOle2(data: ByteArray): Boolean {
            if (data.size < 8) return false
            val hex = buildString {
                for (i in 0 until 8) append("%02X".format(data[i]))
            }
            return hex == SIGNATURE
        }
    }

    private val sectorSize: Int
    private val miniSectorSize = 64
    private val miniCutoff: Int
    private val fat = ArrayList<Long>()
    private val miniFat = ArrayList<Long>()
    private val entries = ArrayList<DirEntry>()
    private val miniStream: ByteArray

    private data class DirEntry(val name: String, val type: Int, val start: Long, val size: Long)

    init {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val sectorShift = buf.getShort(0x1E).toInt() and 0xFFFF
        require(sectorShift == 9 || sectorShift == 12) { "异常的扇区大小 log2=$sectorShift" }
        sectorSize = 1 shl sectorShift
        miniCutoff = buf.getInt(0x38)

        val numFat = buf.getInt(0x2C)
        val dirStart = buf.getInt(0x30).toLong() and 0xFFFFFFFFL
        val miniFatStart = buf.getInt(0x3C).toLong() and 0xFFFFFFFFL
        val numMiniFat = buf.getInt(0x40)
        val difatStart = buf.getInt(0x44).toLong() and 0xFFFFFFFFL
        val numDifat = buf.getInt(0x48)

        // DIFAT：头部 109 项，不够再沿 DIFAT 扇区链取
        val difat = ArrayList<Long>()
        for (i in 0 until 109) difat.add(buf.getInt(0x4C + i * 4).toLong() and 0xFFFFFFFFL)
        var sect = difatStart
        val perSector = sectorSize / 4 - 1
        var guard = 0
        while (sect != FREESECT && sect != ENDOFCHAIN && guard < numDifat + 1) {
            guard++
            val off = sectorOffset(sect)
            val sb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until perSector) {
                difat.add(sb.getInt(off + i * 4).toLong() and 0xFFFFFFFFL)
            }
            sect = sb.getInt(off + perSector * 4).toLong() and 0xFFFFFFFFL
        }

        for (i in 0 until numFat) {
            val s = if (i < difat.size) difat[i] else FREESECT
            if (s == FREESECT || s == ENDOFCHAIN) continue
            val off = sectorOffset(s)
            val sb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            for (j in 0 until sectorSize / 4) {
                fat.add(sb.getInt(off + j * 4).toLong() and 0xFFFFFFFFL)
            }
        }

        var ms = miniFatStart
        guard = 0
        while (ms != FREESECT && ms != ENDOFCHAIN && guard < numMiniFat + 1) {
            guard++
            val off = sectorOffset(ms)
            val sb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            for (j in 0 until sectorSize / 4) {
                miniFat.add(sb.getInt(off + j * 4).toLong() and 0xFFFFFFFFL)
            }
            ms = if (ms < fat.size) fat[ms.toInt()] else ENDOFCHAIN
        }

        readDirectory(dirStart)
        val root = entries.firstOrNull() ?: error("复合文档缺少根条目")
        miniStream = readChain(root.start, root.size, mini = false)
    }

    private fun sectorOffset(sect: Long): Int = 512 + (sect * sectorSize).toInt()

    private fun readChain(start: Long, size: Long, mini: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val table = if (mini) miniFat else fat
        val ssz = if (mini) miniSectorSize else sectorSize
        var sect = start
        var guard = 0
        while (sect != FREESECT && sect != ENDOFCHAIN && guard < 1_000_000) {
            guard++
            if (mini) {
                val off = (sect * ssz).toInt()
                if (off >= miniStream.size) break
                out.write(miniStream, off, minOf(ssz, miniStream.size - off))
            } else {
                val off = sectorOffset(sect)
                if (off >= data.size) break
                out.write(data, off, minOf(ssz, data.size - off))
            }
            if (sect >= table.size) break
            sect = table[sect.toInt()]
        }
        val bytes = out.toByteArray()
        return if (size in 1..bytes.size.toLong()) bytes.copyOf(size.toInt()) else bytes
    }

    private fun readDirectory(start: Long) {
        val raw = readChain(start, 0, mini = false)
        var i = 0
        while (i + 128 <= raw.size) {
            // 注意：这里刻意用「绝对数组索引」而不是 ByteBuffer.wrap(raw, i, 128) + getInt(off)。
            // 后者在本文件这种跨多扇区的链上读出的 start/size 是错的（实测拿到 0xFFFFFFFE / 0），
            // 排查花了很久；绝对索引与手工验证过的读法一致，稳妥。
            fun u16(off: Int): Int =
                (raw[i + off].toInt() and 0xFF) or ((raw[i + off + 1].toInt() and 0xFF) shl 8)

            fun i32(off: Int): Long =
                (raw[i + off].toLong() and 0xFF) or
                    ((raw[i + off + 1].toLong() and 0xFF) shl 8) or
                    ((raw[i + off + 2].toLong() and 0xFF) shl 16) or
                    ((raw[i + off + 3].toLong() and 0xFF) shl 24)

            fun i64(off: Int): Long {
                var v = 0L
                for (b in 0 until 8) v = v or ((raw[i + off + b].toLong() and 0xFF) shl (8 * b))
                return v
            }

            // CFB 目录条目的 name 是定长 64 字节 UTF-16 字段，nameLen 为字节数且**含结尾 NUL**。
            // 实测 "Workbook" 的 nameLen=18（9 个 UTF-16 单元）。
            val nameLenBytes = u16(0x40)
            val nameBytes = maxOf(0, nameLenBytes - 2)
            val name = if (nameBytes > 0) {
                String(raw, i, nameBytes, Charsets.UTF_16LE).trimEnd('\u0000')
            } else {
                ""
            }
            val type = raw[i + 0x42].toInt() and 0xFF
            entries.add(DirEntry(name, type, i32(0x74), i64(0x78)))
            i += 128
        }
    }

    /** 列出所有流名（诊断用） */
    fun streamNames(): List<String> = entries.filter { it.type == 2 }.map { it.name }

    /** 诊断用：流名 + 起始扇区 + 大小 */
    fun debugEntryInfo(): String =
        entries.joinToString("; ") { "${it.type}:${it.name}:start=${it.start}:size=${it.size}" } +
            " | miniCutoff=$miniCutoff sectorSize=$sectorSize fatSize=${fat.size}"

    /** 取出指定名字的流内容 */
    fun stream(name: String): ByteArray {
        val e = entries.firstOrNull { it.name == name && it.type == 2 }
            ?: error("找不到流: $name（现有：${streamNames()}）")
        return if (e.size < miniCutoff) {
            readChain(e.start, e.size, mini = true)
        } else {
            readChain(e.start, e.size, mini = false)
        }
    }
}
