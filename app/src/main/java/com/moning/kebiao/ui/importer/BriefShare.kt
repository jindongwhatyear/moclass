package com.moning.kebiao.ui.importer

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * 把一段文字**生成文件后**交给系统分享面板 —— 和"在本地分享一个文件"是同一个流程
 * （用户 2026-10-09 定的，见 `docs/设置逻辑方案.md` §3.8）。
 *
 * 为什么不是直接 `EXTRA_TEXT`：说明有 6~8 KB，塞进 Intent 里会撞上 Binder 的 1MB 事务限制，
 * 而且很多 App 收到超长文本会截断；落成 `.md` 文件后，AI App 拿到的是一份完整文档，还能存下来。
 */
internal object BriefShare {

    private const val DIR = "share"
    private const val MIME = "text/markdown"

    /** 写文件 + 拉起分享；返回 false 表示没找到任何能接收的 App（会兜底提示用"导出"） */
    fun share(context: Context, fileName: String, text: String, chooserTitle: String = "把说明发给 AI"): Boolean {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        // 同名覆盖：每次都生成最新的那份，避免分享面板里堆一串旧文件
        val file = File(dir, fileName)
        file.writeText(text, Charsets.UTF_8)

        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull() ?: return false

        val send = Intent(Intent.ACTION_SEND).apply {
            type = MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }
}
