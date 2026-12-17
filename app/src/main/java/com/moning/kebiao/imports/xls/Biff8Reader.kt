package com.moning.kebiao.imports.xls

import com.moning.kebiao.imports.sheet.SheetGrid
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 极简 BIFF8（Excel 97-2003 .xls）工作表读取器。
 *
 * 只实现课表导入需要的东西：SST 共享字符串表、字符串/数字单元格、合并区域。
 * 公式单元格取缓存值（若可解析）。
 *
 * 它是 [SheetGrid] 的一个实现：解析层（`TemplateParser`）只认那张抽出来的网格，
 * 不再直接依赖这个类，所以 .xlsx 与网页表格能走同一套模板解析。
 */
internal class Biff8Reader(private val stream: ByteArray) : SheetGrid {

    private companion object {
        const val REC_BOF = 0x0809
        const val REC_CONTINUE = 0x003C
        const val REC_BOUNDSHEET = 0x0085
        const val REC_SST = 0x00FC
        const val REC_LABELSST = 0x00FD
        const val REC_NUMBER = 0x0203
        const val REC_RK = 0x027E
        const val REC_LABEL = 0x0204
        const val REC_FORMULA = 0x0006
        const val REC_MERGEDCELLS = 0x00E5
        const val REC_BOOLERR = 0x0205
    }

    /** 单元格表：key = (row shl 16) or col */
    val cells = HashMap<Int, String>()
    val mergedRegions = ArrayList<IntArray>()   // [r1, r2, c1, c2]
    val sheetNames = ArrayList<String>()

    init {
        val sst = ArrayList<String>()
        var pos = 0
        while (pos + 4 <= stream.size) {
            val rtype = u16(pos)
            val rlen = u16(pos + 2)
            val dataStart = pos + 4
            val dataEnd = minOf(dataStart + rlen, stream.size)
            val conts = ArrayList<ByteArray>()
            var next = dataStart + rlen
            // 合并紧跟其后的 CONTINUE 记录（SST / 大字符串需要）
            while (next + 4 <= stream.size && u16(next) == REC_CONTINUE) {
                val clen = u16(next + 2)
                val cs = next + 4
                conts.add(stream.copyOfRange(cs, minOf(cs + clen, stream.size)))
                next = cs + clen
            }
            val data = stream.copyOfRange(dataStart, dataEnd)

            when (rtype) {
                REC_SST -> {
                    // 只取第一个 SST（多表共用一张表）
                    if (sst.isEmpty()) sst.addAll(parseSst(data, conts))
                }
                REC_BOUNDSHEET -> {
                    val cch = data[6].toInt() and 0xFF
                    val flags = data[7].toInt() and 0xFF
                    val name = if (flags and 0x01 != 0) {
                        String(data, 8, minOf(cch * 2, data.size - 8), Charsets.UTF_16LE)
                    } else {
                        String(data, 8, minOf(cch, data.size - 8), Charsets.ISO_8859_1)
                    }
                    sheetNames.add(name)
                }
                REC_LABELSST -> {
                    val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    val idx = bb.getInt(6)
                    cells[key(r, c)] = sst.getOrElse(idx) { "" }
                }
                REC_NUMBER -> {
                    val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    val v = bb.getDouble(6)
                    cells[key(r, c)] = formatNumber(v)
                }
                REC_RK -> {
                    val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    val v = rkToDouble(bb.getInt(6))
                    cells[key(r, c)] = formatNumber(v)
                }
                REC_LABEL -> {
                    val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    val cch = bb.getShort(6).toInt() and 0xFFFF
                    cells[key(r, c)] = String(data, 8, minOf(cch, data.size - 8), Charsets.ISO_8859_1)
                }
                REC_BOOLERR -> {
                    val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    val isErr = data[6].toInt() != 0
                    val v = data[7].toInt() and 0xFF
                    cells[key(r, c)] = if (isErr) "" else if (v != 0) "TRUE" else "FALSE"
                }
                REC_MERGEDCELLS -> {
                    val count = u16At(data, 0)
                    var i = 0
                    while (i < count && 2 + i * 8 + 8 <= data.size) {
                        val bb = ByteBuffer.wrap(data, 2 + i * 8, 8).order(ByteOrder.LITTLE_ENDIAN)
                        val r1 = bb.getShort(0).toInt() and 0xFFFF
                        val r2 = bb.getShort(2).toInt() and 0xFFFF
                        val c1 = bb.getShort(4).toInt() and 0xFFFF
                        val c2 = bb.getShort(6).toInt() and 0xFFFF
                        mergedRegions.add(intArrayOf(r1, r2, c1, c2))
                        i++
                    }
                }
                REC_FORMULA -> {
                    // 取缓存结果：若为字符串则接 STRING 记录（这里只处理数字/布尔）
                    val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    val b6 = data[6].toInt() and 0xFF
                    val b7 = data[7].toInt() and 0xFF
                    val b8 = data[8].toInt() and 0xFF
                    val b9 = data[9].toInt() and 0xFF
                    if (b6 == 0xFF && b7 == 0xFF && b8 == 0xFF && b9 == 0xFF) {
                        // 字符串公式，值在后面的 STRING 记录里，这里留空
                    } else if (b6 == 0xFF && b7 == 0xFF) {
                        cells[key(r, c)] = if (b8 != 0) "TRUE" else "FALSE"
                    } else {
                        val v = bb.getDouble(6)
                        cells[key(r, c)] = formatNumber(v)
                    }
                }
            }
            pos = next
        }
    }

    private fun key(r: Int, c: Int) = (r shl 16) or c

    override fun cell(row: Int, col: Int): String = cells[key(row, col)] ?: ""

    override val cellCount: Int get() = cells.size

    override val lastRow: Int by lazy { cells.keys.maxOfOrNull { it shr 16 } ?: -1 }

    override val lastCol: Int by lazy { cells.keys.maxOfOrNull { it and 0xFFFF } ?: -1 }

    /** 只作诊断：合并区里的值只存在锚点那一格，本 reader 不做复制 */
    override val mergedCells: List<IntArray> get() = mergedRegions

    fun isMergedAnchor(row: Int, col: Int): Boolean {
        for (m in mergedRegions) if (m[0] == row && m[2] == col) return true
        return false
    }

    private fun u16(pos: Int): Int =
        (stream[pos].toInt() and 0xFF) or ((stream[pos + 1].toInt() and 0xFF) shl 8)

    private fun u16At(b: ByteArray, pos: Int): Int =
        (b[pos].toInt() and 0xFF) or ((b[pos + 1].toInt() and 0xFF) shl 8)

    private fun formatNumber(v: Double): String =
        if (v == Math.floor(v) && !v.isInfinite() && Math.abs(v) < 1e15) v.toLong().toString()
        else v.toString()

    private fun rkToDouble(rk: Int): Double {
        val isInt = (rk and 0x02) != 0
        var v = if (isInt) {
            (rk shr 2).toDouble()      // 算术右移保留符号，正是需要的
        } else {
            val bits = (rk.toLong() and 0xFFFFFFFCL) shl 32
            Double.fromBits(bits)
        }
        if (rk and 0x01 != 0) v /= 100.0
        return v
    }

    // ---------------------------------------------------------------- SST

    /**
     * 解析共享字符串表。
     *
     * 坑：一个字符串可能跨越多个 CONTINUE 记录，每段开头的第一个字节是**新的 option 标志**
     * （表示该段是高字节还是压缩），不能当成字符数据。这里把各段拆成字节游标，
     * 换段时按 BIFF8 规则重新读取 option。
     */
    private fun parseSst(data: ByteArray, conts: List<ByteArray>): List<String> {
        if (data.size < 8) return emptyList()
        val unique = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
        val chunks = ArrayList<ByteArray>(1 + conts.size)
        chunks.add(data.copyOfRange(8, data.size))
        chunks.addAll(conts)

        var ci = 0      // 当前段
        var p = 0       // 段内偏移
        var highByte = false

        fun chunk() = chunks[ci]

        /** 当前段读完则切到下一段，并读取段首的 option 字节 */
        fun ensure(): Boolean {
            while (p >= chunk().size) {
                if (ci + 1 >= chunks.size) return false
                ci++
                p = 0
                if (p < chunk().size) {
                    highByte = (chunk()[p].toInt() and 0x01) != 0
                    p++
                }
            }
            return true
        }

        fun byte(): Int {
            if (!ensure()) return -1
            return chunk()[p++].toInt() and 0xFF
        }

        fun skip(n: Int) {
            var left = n
            while (left > 0) {
                if (!ensure()) return
                val avail = chunk().size - p
                val t = minOf(left, avail)
                p += t
                left -= t
            }
        }

        val result = ArrayList<String>(minOf(unique, 2048))
        var i = 0
        while (i < unique) {
            i++
            val b0 = byte(); if (b0 < 0) break
            val b1 = byte(); if (b1 < 0) break
            val cch = b0 or (b1 shl 8)
            val opt = byte(); if (opt < 0) break
            val rich = (opt and 0x08) != 0
            val ext = (opt and 0x04) != 0
            highByte = (opt and 0x01) != 0
            var nrun = 0
            var cbext = 0
            if (rich) {
                val r0 = byte(); val r1 = byte()
                if (r0 < 0 || r1 < 0) break
                nrun = r0 or (r1 shl 8)
            }
            if (ext) {
                val e0 = byte(); val e1 = byte(); val e2 = byte(); val e3 = byte()
                if (e0 < 0 || e1 < 0 || e2 < 0 || e3 < 0) break
                cbext = e0 or (e1 shl 8) or (e2 shl 16) or (e3 shl 24)
            }
            val sb = StringBuilder(cch)
            var need = cch
            while (need > 0) {
                if (!ensure()) break
                if (highByte) {
                    if (chunk().size - p < 2) {
                        // 只剩半个字符，切段（下一段会带自己的 option）
                        p = chunk().size
                        continue
                    }
                    val lo = chunk()[p].toInt() and 0xFF
                    val hi = chunk()[p + 1].toInt() and 0xFF
                    sb.append(((hi shl 8) or lo).toChar())
                    p += 2
                } else {
                    sb.append((chunk()[p].toInt() and 0xFF).toChar())
                    p++
                }
                need--
            }
            if (rich && nrun > 0) skip(nrun * 4)
            if (ext && cbext > 0) skip(cbext)
            result.add(sb.toString())
        }
        return result
    }

    private fun bytesToString(b: ByteArray, from: Int): String {
        val sb = StringBuilder(maxOf(0, b.size - from))
        var i = from
        while (i < b.size) {
            sb.append((b[i].toInt() and 0xFF).toChar())
            i++
        }
        return sb.toString()
    }
}
