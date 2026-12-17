package com.moning.kebiao.data

import android.content.Context
import com.moning.kebiao.data.model.Semester
import java.io.File

/**
 * 一次性迁移：把「当前课表」上的作息提到全局设置（v1.9.0 / 2026-10-09）。
 *
 * 为什么要迁：以前节数、每节时间、时长都挂在 `Semester` 上，于是"换一份课表"会连作息一起换掉。
 * 现在这些是全局的（见 `docs/设置逻辑方案.md`），但老数据里它们只存在于学期行上，
 * 所以升级后要把**当前课表**那份搬上来。
 *
 * 两个刻意的做法：
 * 1. **迁移前先存一份整库备份**（`filesDir/migrate-1.9.0-backup.json`，用的就是
 *    「数据与关于 → 导出」那套 JSON）。理由：如果用户有多个学期且作息各不相同，
 *    全局只能留一份 —— 其余那份就只能在备份里找回来了。
 * 2. **纯逻辑与 Android 分开**：`migrate(config, from)` 是纯函数，可以在 JVM 单测里
 *    造"两个学期作息不同"的数据来验证；[runOnce] 只负责读库、写文件、打标记。
 *
 * 幂等：`AppSettings.scheduleMigrated` 打过标记就直接返回，重复启动不会反复搬。
 */
object ScheduleMigration {

    private const val BACKUP_NAME = "migrate-1.9.0-backup.json"

    /**
     * 纯逻辑：给定现有全局设置与"当前课表"（**未叠加全局作息的那份原始数据**），
     * 算出迁移后的全局设置。
     *
     * 课表没有作息（老数据异常/空表）时原样返回，只把标记打上。
     */
    fun migrate(config: AppSettings, from: Semester?): AppSettings {
        if (from == null || from.periods.isEmpty()) return config.copy(scheduleMigrated = true)
        val (lesson, hasBreak, gap) = inferLessonAndBreak(from.periods)
        return config.copy(
            morningCount = from.morningCount,
            afternoonCount = from.afternoonCount,
            eveningCount = from.eveningCount,
            periodsJson = encodePeriods(from.periods),
            lessonMinutes = lesson,
            hasBreak = hasBreak,
            breakMinutes = gap,
            // 每周起始日保持默认（周一）：老版本没有这个设置，等于一直按周一排
            weekStartsOn = 1,
            scheduleMigrated = true,
        )
    }

    /** 迁移备份文件（设置页会显示它，方便用户回滚） */
    fun backupFile(context: Context): File = File(context.filesDir, BACKUP_NAME)

    fun hasBackup(context: Context): Boolean = backupFile(context).exists()

    /**
     * Android 侧：读当前课表 → [migrate] → 存备份 → 写回设置。
     *
     * 必须在 `SettingsStore.init(context)` 之后、且在任何"叠加全局作息"的读库之前调用
     * （`KeBiaoApp` 里紧跟在 `ensureSeeded()` 后面）。
     */
    suspend fun runOnce(context: Context, repository: Repository) {
        if (SettingsStore.current.scheduleMigrated) return

        // 读**原始**学期行：activeSemester() 已经被全局作息叠加过，拿它迁移等于拿默认值迁移
        val raw = runCatching { repository.activeSemesterRaw() }.getOrNull()
        if (raw != null && raw.periods.isNotEmpty()) {
            runCatching {
                val snapshot = Snapshot(raw, repository.coursesOf(raw.id))
                backupFile(context).writeText(Backup.encode(snapshot))
            }
        }
        SettingsStore.update { migrate(it, raw) }
    }
}
