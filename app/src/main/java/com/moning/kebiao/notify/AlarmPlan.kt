package com.moning.kebiao.notify

import com.moning.kebiao.data.model.Course
import com.moning.kebiao.data.model.ScheduledClass
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 「闹钟排期」的一份快照，落在 **device-protected storage**（DE 盘）。
 *
 * 为什么需要它（踩过的坑，别删）：
 * 1. **闹钟不跨重启**：重启后必须重新登记，而重新登记原本要读 Room（在 CE 盘）。
 * 2. **CE 盘要等首次解锁**：开机到首次解锁之间（Direct Boot 阶段）读不到 Room / DataStore，
 *    于是「重启后没解锁」这段时间的提醒全丢。
 * 3. 所以每次排完闹钟顺手把**排期本身**写进 DE 盘：开机直启时照着它重建，
 *    连课程名/教室一起塞进 PendingIntent 的 extras，连数据库都不用碰。
 *
 * 注意：这里存的是课名/教室等**明文**（DE 盘只用设备密钥加密，不跟用户锁屏密码绑定）。
 * 与原来只存"闹钟编号"相比多了课程信息，属于为了让直启可用而接受的取舍。
 */
@Serializable
data class PlannedAlarm(
    /** [AlarmKind] 的名字：BEFORE_CLASS / AFTER_CLASS / WINDOW_OPEN / WINDOW_CLOSE */
    val kind: String,
    /** 触发时刻（epoch millis），换时区后由正常重排纠正 */
    val atMillis: Long,
    /** 提前量：-1 表示"跟随全局设置"（与 `Course.leadMinutes == null` 对应） */
    val lead: Int = -1,
    /** 课程快照；窗口类闹钟（只要拉起倒计时）没有课程，为 null */
    val name: String? = null,
    val teacher: String = "",
    val location: String = "",
    val date: String = "",
    val dayOfWeek: Int = 0,
    val startUnit: Int = 0,
    val endUnit: Int = 0,
    val startMinutes: Int = 0,
    val endMinutes: Int = 0,
    val courseId: Long = 0,
) {
    /** 还原成可直接投递的课；窗口类闹钟（[name] 为 null）返回 null */
    fun toScheduledClass(): ScheduledClass? {
        val courseName = name ?: return null
        return ScheduledClass(
            course = Course(
                id = courseId,
                semesterId = 0,
                name = courseName,
                teacher = teacher,
                location = location,
                dayOfWeek = dayOfWeek,
                startUnit = startUnit,
                endUnit = endUnit,
                leadMinutes = lead.takeIf { it >= 0 },
            ),
            date = date,
            week = 0,
            dayOfWeek = dayOfWeek,
            startUnit = startUnit,
            endUnit = endUnit,
            startMinutes = startMinutes,
            endMinutes = endMinutes,
        )
    }
}

object AlarmPlan {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(PlannedAlarm.serializer())

    fun encode(plans: List<PlannedAlarm>): String =
        runCatching { json.encodeToString(serializer, plans) }.getOrDefault("[]")

    fun decode(raw: String?): List<PlannedAlarm> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }
}
