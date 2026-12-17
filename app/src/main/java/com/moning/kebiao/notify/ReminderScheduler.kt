package com.moning.kebiao.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import androidx.core.content.getSystemService
import com.moning.kebiao.data.AppSettings
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.data.model.ScheduledClass
import com.moning.kebiao.schedule.DndSegment
import com.moning.kebiao.schedule.buildDndSegments
import com.moning.kebiao.schedule.parseDate
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

enum class AlarmKind {
    BEFORE_CLASS,
    AFTER_CLASS,
    WINDOW_OPEN,
    WINDOW_CLOSE,

    /** 进入一段上课时间：开免打扰 */
    DND_ON,

    /** 一段上课时间结束：关免打扰 */
    DND_OFF,
}

fun ScheduledClass.putInto(bundle: Bundle) {
    bundle.putString("name", course.name)
    bundle.putString("teacher", course.teacher)
    bundle.putString("location", course.location)
    bundle.putString("date", date)
    bundle.putInt("dayOfWeek", dayOfWeek)
    bundle.putInt("startUnit", startUnit)
    bundle.putInt("endUnit", endUnit)
    bundle.putInt("startMinutes", startMinutes)
    bundle.putInt("endMinutes", endMinutes)
    bundle.putLong("courseId", course.id)
    bundle.putInt("lead", course.leadMinutes ?: -1)
}

fun scheduledFrom(bundle: Bundle): ScheduledClass? {
    val name = bundle.getString("name") ?: return null
    val courseId = bundle.getLong("courseId")
    val date = bundle.getString("date") ?: return null
    val startUnit = bundle.getInt("startUnit")
    val endUnit = bundle.getInt("endUnit")
    return ScheduledClass(
        course = com.moning.kebiao.data.model.Course(
            id = courseId,
            semesterId = 0,
            name = name,
            teacher = bundle.getString("teacher").orEmpty(),
            location = bundle.getString("location").orEmpty(),
            dayOfWeek = bundle.getInt("dayOfWeek"),
            startUnit = startUnit,
            endUnit = endUnit,
            leadMinutes = bundle.getInt("lead").takeIf { it >= 0 },
        ),
        date = date,
        week = 0,
        dayOfWeek = bundle.getInt("dayOfWeek"),
        startUnit = startUnit,
        endUnit = endUnit,
        startMinutes = bundle.getInt("startMinutes"),
        endMinutes = bundle.getInt("endMinutes"),
    )
}

/**
 * 「提醒自检」页要看的一组状态。
 *
 * ⚠️ 判据是**"排期里最早的闹钟早该响了，却没有任何闹钟响过的记录"**，
 * 而不是"PendingIntent 还在不在"——实测（2026-09-23，Redmi 2602BRT18C）：
 * `am force-stop` 之后 `dumpsys alarm` 里本应用 0 个闹钟，但 `PendingIntent.getBroadcast(FLAG_NO_CREATE)`
 * 仍能探测到 23/24，用它是**测不出被清理的**。
 */
data class ReminderHealth(
    /** 排期里本来打算登记的闹钟数 */
    val plannedCount: Int,
    /** 排期里最近一次的触发时刻；-1 表示没有 */
    val nextAtMillis: Long,
    /** 上一次真的收到闹钟投递的时刻；-1 表示没有记录 */
    val lastFiredAtMillis: Long,
    /** 现在这次体检是否判定"闹钟已经被系统清掉" */
    val currentlyLost: Boolean,
    /** 按排期推算，这段时间里可能漏掉的提醒条数 */
    val lostCount: Int,
    /** 上一次判定被清掉的时刻；-1 表示没有过 */
    val lastLossAtMillis: Long,
    /** 上一次判定被清掉时，推算漏掉的条数 */
    val lastLossCount: Int,
    /**
     * 上一次丢的那些提醒时刻，形如 `10-13 08:35、10-13 09:50`；空串表示没记过。
     *
     * 2026-10-13 加：以前只记了条数和时间点，**没记是哪几个**，而且界面只在"此刻还在丢"时
     * 才提示 —— 排期一重建（App 下次启动）提示就消失了。真机上用户就是因此什么都看不到：
     * 早上两条提醒压根没响，但打开 App 时提示已经变回"N 个待提醒"。
     */
    val lastLossDetail: String,
    val notificationsAllowed: Boolean,
    val exactAlarmsAllowed: Boolean,
    val batteryIgnored: Boolean,
) {
    val hasPlan: Boolean get() = plannedCount > 0

    /** 记录过被清理（不一定还在丢） */
    val wasLost: Boolean get() = lastLossAtMillis > 0
}

object ReminderScheduler {
    private const val TAG = "KeBiaoAlarm"
    private const val PREFS = "kebiao_alarms"
    private const val KEY_CODES = "codes"
    private const val KEY_PLAN = "plan"
    private const val KEY_NEXT_AT = "nextAt"
    private const val KEY_MIGRATED = "ceMigrated"
    private const val KEY_LAST_FIRED_AT = "lastFiredAt"
    private const val KEY_LAST_LOSS_AT = "lastLossAt"
    private const val KEY_LAST_LOSS_COUNT = "lastLossCount"
    private const val KEY_LAST_LOSS_DETAIL = "lastLossDetail"

    /**
     * 判定"该响却没响"的宽限期。
     *
     * 为什么需要：闹钟在 Doze、省电策略下本来就可能晚几分钟到十几分钟，
     * 卡得太紧会把正常延迟误判成"被清理"。
     */
    private const val LOSS_GRACE_MS = 30 * 60 * 1000L

    fun canExact(context: Context): Boolean {
        val am = context.getSystemService<AlarmManager>() ?: return false
        return runCatching { am.canScheduleExactAlarms() }.getOrDefault(true)
    }

    /**
     * 排期与闹钟编号一律放 **device-protected storage**。
     *
     * 为什么不放默认（CE）存储：开机到首次解锁之间读不到 CE 盘，
     * 而"重启 + 没解锁"恰恰是最需要把闹钟重新登记上的时刻（见 [PlannedAlarm]）。
     */
    private fun devicePrefs(context: Context): SharedPreferences =
        context.applicationContext.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 重排未来若干天的全部提醒；任何数据/设置变化后调用（需要能读数据库，即必须已解锁）
     *
     * @param fromSystemEvent true 表示这次重排是**开机 / 覆盖安装**这类系统事件触发的。
     *   这些事件本来就会清掉闹钟（闹钟不跨重启），属于预期内，不能算成"被用户清理了"，
     *   所以跳过 [recordLossIfAny]。
     */
    suspend fun reschedule(context: Context, fromSystemEvent: Boolean = false) {
        // 提醒总开关关着：把闹钟全撤掉、倒计时也停掉，只留免打扰对账
        // （免打扰是"上课自动静音"，跟提醒开关不是一回事，用户关提醒不等于要一直静音 ——
        //  见 docs/上课自动免打扰.md）
        if (!SettingsStore.current.reminderMasterEnabled) {
            cancelAll(context)
            CountdownService.stop(context)
            runCatching {
                ClassDnd.reconcile(
                    context,
                    ReminderScheduler.dndSegmentsNow(context),
                    LocalDateTime.now(),
                    why = "提醒总开关关闭",
                )
            }
            return
        }
        val snapshot = Repository(context).loadSnapshotNow()
        if (snapshot == null) {
            cancelAll(context)
            CountdownService.stop(context)
            // 课表读不出来也要把免打扰对账掉：算不出"该不该静音"就等于不该静音，
            // 这一分支早先直接 return，于是"没有学期 / 数据库读失败"时手机一直静音退不出来。
            ClassDnd.reconcile(context, emptyList(), LocalDateTime.now(), why = "无快照")
            return
        }
        // 重排会把"丢了闹钟"这件事抹平，所以先记一笔，自检页才看得出"上次被清理过"
        if (!fromSystemEvent) recordLossIfAny(context)
        val settings = SettingsStore.current
        val engine = snapshot.engine
        val now = LocalDateTime.now()
        val planned = ArrayList<Pending>()
        // 假期模式命中的那几天当作没有课：提醒、倒计时窗口、免打扰全都不排
        val upcoming = engine.upcoming(now, count = 16, horizonDays = 6)
            .filterNot { settings.isHoliday(parseDate(it.date)) }

        for (clazz in upcoming) {
            val day = parseDate(clazz.date)
            val start = engine.atMinute(day, clazz.startMinutes)
            val end = engine.atMinute(day, clazz.endMinutes)
            val lead = clazz.course.leadOrDefault(settings.leadMinutes)
            val beforeAt = start.minusMinutes(lead.toLong())
            if (beforeAt.isAfter(now)) {
                planned += Pending(AlarmKind.BEFORE_CLASS, beforeAt, clazz, lead)
            }
            if (settings.notifyAfterClass && end.isAfter(now)) {
                planned += Pending(AlarmKind.AFTER_CLASS, end, clazz, lead)
            }
        }

        if (settings.countdownEnabled) {
            // 每节课各配一对「显示窗口/收起窗口」闹钟，课间长空隙也不会漏掉下午与晚自习
            planned += upcoming.flatMap { clazz ->
                val day = parseDate(clazz.date)
                val openAt = engine.atMinute(day, clazz.startMinutes)
                    .minusMinutes(settings.countdownLeadMinutes.toLong())
                val closeAt = engine.atMinute(day, clazz.endMinutes).plusMinutes(5)
                buildList {
                    if (openAt.isAfter(now)) add(Pending(AlarmKind.WINDOW_OPEN, openAt, clazz, 0))
                    if (closeAt.isAfter(now)) add(Pending(AlarmKind.WINDOW_CLOSE, closeAt, clazz, 0))
                }
            }
        }

        // 上课免打扰：按"合并后的连续上课段"开/关。课间不退出，午休/晚饭会退出。
        ClassDnd.setEnabled(context, settings.dndEnabled)
        // 开关状态变了，系统侧那条规则也要跟着启用/禁用 —— 否则功能关掉以后系统仍会按
        // "上次的期望状态"静音，而被强停过的 App 又没机会纠正它（真机 bug：免打扰没退出）
        ClassDnd.syncRuleEnabled(context)
        val dndSegments = dndSegmentsFor(settings, engine, now.toLocalDate())
        dndSegments.forEach { seg ->
            val onAt = seg.date.atStartOfDay().plusMinutes(seg.startMinutes.toLong())
            val offAt = seg.date.atStartOfDay().plusMinutes(seg.endMinutes.toLong())
            if (onAt.isAfter(now)) planned += Pending(AlarmKind.DND_ON, onAt, null, 0)
            if (offAt.isAfter(now)) planned += Pending(AlarmKind.DND_OFF, offAt, null, 0)
        }

        commit(context, planned)
        CountdownService.sync(context)
        // 排完立刻对账一次：可能此刻正在上课中间（改了课表、刚重启、刚解锁）
        ClassDnd.reconcile(context, dndSegments, now, why = "重排")
    }

    /** 未来 7 天内应当免打扰的连续时间段；功能关闭或不支持时为空 */
    suspend fun dndSegmentsNow(context: Context): List<DndSegment> {
        val settings = SettingsStore.current
        if (!settings.dndEnabled || !ClassDnd.supported) return emptyList()
        val engine = Repository(context).loadSnapshotNow()?.engine ?: return emptyList()
        return dndSegmentsFor(settings, engine, LocalDate.now())
    }

    /**
     * 免打扰区间的唯一算法入口：排闹钟和闹钟回来对账必须走同一份逻辑，
     * 否则两边对不上就会出现"闹钟说该关、对账说还在上课"这种抖来抖去的问题。
     * 假期模式命中的那天整日跳过。
     */
    private fun dndSegmentsFor(
        settings: AppSettings,
        engine: com.moning.kebiao.schedule.ScheduleEngine,
        from: LocalDate,
    ): List<DndSegment> {
        if (!settings.dndEnabled || !ClassDnd.supported) return emptyList()
        return (0..6).flatMap { offset ->
            val day = from.plusDays(offset.toLong())
            if (settings.isHoliday(day)) emptyList()
            else buildDndSegments(engine.classesOn(day))
        }
    }

    /**
     * 照 DE 盘里的排期重建闹钟，**完全不读数据库**。
     *
     * 用在 Direct Boot（开机未解锁）：这时 Room/DataStore 都读不到，
     * 但 PendingIntent 的 extras 里已经带着课名/教室，到点照样能弹提醒。
     *
     * @return 重建出来的闹钟个数
     */
    fun rearm(context: Context): Int {
        val prefs = devicePrefs(context)
        val plans = AlarmPlan.decode(prefs.getString(KEY_PLAN, null))
        if (plans.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val pendings = plans.mapNotNull { it.toPending() }.filter { it.atMillis > now }
        if (pendings.isEmpty()) return 0
        val am = context.getSystemService<AlarmManager>() ?: return 0
        cancelRegistered(context, am, prefs)
        val used = register(context, pendings)
        prefs.edit().putStringSet(KEY_CODES, used.map { it.toString() }.toSet()).apply()
        return used.size
    }

    /** 给「提醒自检」页用的体检结果 */
    fun health(context: Context): ReminderHealth {
        val prefs = devicePrefs(context)
        val plans = AlarmPlan.decode(prefs.getString(KEY_PLAN, null))
        val lost = detectLoss(prefs, plans)
        return ReminderHealth(
            plannedCount = plans.size,
            nextAtMillis = prefs.getLong(KEY_NEXT_AT, -1L),
            lastFiredAtMillis = prefs.getLong(KEY_LAST_FIRED_AT, -1L),
            currentlyLost = lost > 0,
            lostCount = if (lost > 0) lost else 0,
            lastLossAtMillis = prefs.getLong(KEY_LAST_LOSS_AT, -1L),
            lastLossCount = prefs.getInt(KEY_LAST_LOSS_COUNT, 0),
            lastLossDetail = prefs.getString(KEY_LAST_LOSS_DETAIL, "").orEmpty(),
            notificationsAllowed = NotificationAccess.areEnabled(context),
            exactAlarmsAllowed = canExact(context),
            batteryIgnored = SystemAccess.batteryIgnored(context),
        )
    }

    /**
     * 闹钟真的被投递时记一笔（[AlarmReceiver] 里调用）。
     *
     * 这是判断"排期该响却没响"的唯一可靠依据：应用拿不到 `dumpsys alarm` 那种系统视角，
     * 只能对比"排期里最早的闹钟时间"与"最近一次真的响过的时间"。
     */
    fun noteAlarmFired(context: Context) {
        runCatching {
            devicePrefs(context).edit()
                .putLong(KEY_LAST_FIRED_AT, System.currentTimeMillis())
                .apply()
        }
    }

    /**
     * 重排**之前**先判断系统是不是把上次登记的闹钟清掉了；清掉过就记一笔。
     *
     * 判据（见 [ReminderHealth] 的说明）：
     * 排期里**最早**那个闹钟已经过了宽限期还没到，而且这之后**没有任何闹钟响过的记录**
     * → 说明这些闹钟根本没被投递（典型原因：被强停 / 安全中心一键清理）。
     *
     * 会被 `reschedule(fromSystemEvent = true)` 跳过：开机、覆盖安装本来就会清掉闹钟，
     * 属于预期内，不能记成"用户被清理了"。
     */
    private fun recordLossIfAny(context: Context) {
        val prefs = devicePrefs(context)
        val plans = AlarmPlan.decode(prefs.getString(KEY_PLAN, null))
        val missed = detectLoss(prefs, plans)
        if (missed <= 0) return
        // 把"该响却没响"的那几个时刻也记下来 —— 只说条数等于没说，用户想知道的是几点没响
        val detail = missedTimes(prefs, plans)
            .joinToString("、") { at ->
                java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
            }
        Log.w(TAG, "排期该响却没响：推算漏掉 $missed 个提醒（$detail）（多半被强停/一键清理过），已记录并重建")
        prefs.edit()
            .putLong(KEY_LAST_LOSS_AT, System.currentTimeMillis())
            .putInt(KEY_LAST_LOSS_COUNT, missed)
            .putString(KEY_LAST_LOSS_DETAIL, detail)
            .apply()
    }

    /** 推算"该响却没响"的那些时刻；空表示没发现异常 */
    private fun missedTimes(prefs: SharedPreferences, plans: List<PlannedAlarm>): List<Long> {
        if (plans.isEmpty()) return emptyList()
        val nextAt = prefs.getLong(KEY_NEXT_AT, -1L)
        if (nextAt <= 0) return emptyList()
        val now = System.currentTimeMillis()
        val lastFired = prefs.getLong(KEY_LAST_FIRED_AT, -1L)
        if (nextAt > now - LOSS_GRACE_MS) return emptyList()
        if (lastFired >= nextAt) return emptyList()
        return plans.map { it.atMillis }.filter { it in (lastFired + 1)..now }.sorted()
    }

    /** @return 推算漏掉的提醒条数；0 表示没发现异常 */
    private fun detectLoss(prefs: SharedPreferences, plans: List<PlannedAlarm>): Int {
        if (plans.isEmpty()) {
            Log.i(TAG, "体检：排期是空的，跳过")
            return 0
        }
        val nextAt = prefs.getLong(KEY_NEXT_AT, -1L)
        if (nextAt <= 0) return 0
        val now = System.currentTimeMillis()
        val lastFired = prefs.getLong(KEY_LAST_FIRED_AT, -1L)
        Log.i(
            TAG,
            "体检：排期 ${plans.size} 个，最早那个距今 ${(now - nextAt) / 60_000} 分钟，" +
                "上次响过 ${if (lastFired <= 0) "无记录" else "${(now - lastFired) / 60_000} 分钟前"}",
        )
        val missed = missedTimes(prefs, plans)
        return if (missed.isEmpty()) 0 else missed.size
    }

    private data class Pending(
        val kind: AlarmKind,
        val at: LocalDateTime,
        val clazz: ScheduledClass?,
        val lead: Int,
    ) {
        /** 便于比较/落盘的时刻 */
        val atMillis: Long get() = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun codeFor(kind: AlarmKind, at: LocalDateTime, clazz: ScheduledClass?): Int {
        val epochMinute = at.atZone(ZoneId.systemDefault()).toEpochSecond() / 60
        val seed = ((epochMinute % 20_000_000L) * 10 + kind.ordinal + (clazz?.startUnit ?: 0)).toInt()
        return seed and Int.MAX_VALUE
    }

    private fun pendingIntent(context: Context, p: Pending, requestCode: Int): PendingIntent {
        val payload = Bundle().also { bundle -> p.clazz?.putInto(bundle) }
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_FIRE
            putExtra("kind", p.kind.name)
            putExtra("lead", p.lead)
            putExtras(payload)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** PendingIntent 只按 action/component 判等，取消时必须重建出同样的 Intent */
    private fun cancelIntent(context: Context) =
        Intent(context, AlarmReceiver::class.java).apply { action = AlarmReceiver.ACTION_FIRE }

    private fun commit(context: Context, planned: List<Pending>) {
        val am = context.getSystemService<AlarmManager>() ?: return
        val prefs = devicePrefs(context)
        // 先清空旧闹钟，避免课程删改后残留
        cancelRegistered(context, am, prefs)
        cancelLegacyCredentialAlarms(context, am, prefs)

        val used = register(context, planned)
        prefs.edit()
            .putStringSet(KEY_CODES, used.map { it.toString() }.toSet())
            .putString(KEY_PLAN, AlarmPlan.encode(planned.map { it.toPlanned() }))
            .putLong(KEY_NEXT_AT, planned.minOfOrNull { it.atMillis } ?: -1L)
            .apply()
    }

    /** 登记闹钟，返回用到的编号集合 */
    private fun register(context: Context, planned: List<Pending>): Set<Int> {
        val am = context.getSystemService<AlarmManager>() ?: return emptySet()
        val exact = canExact(context)
        val used = HashSet<Int>()
        planned.forEach { p ->
            val code = codeFor(p.kind, p.at, p.clazz).let { if (used.add(it)) it else it + 1 }
            val pi = pendingIntent(context, p, code)
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, p.atMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, p.atMillis, pi)
            }
            used += code
        }
        return used
    }

    private fun cancelRegistered(context: Context, am: AlarmManager, prefs: SharedPreferences) {
        prefs.getStringSet(KEY_CODES, emptySet()).orEmpty().forEach { raw ->
            val code = raw.toIntOrNull() ?: return@forEach
            PendingIntent.getBroadcast(
                context,
                code,
                cancelIntent(context),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )?.let { am.cancel(it) }
        }
    }

    /**
     * 老版本把闹钟编号写在 **CE 盘** 的同名文件里；换成 DE 盘后那份编号就没人管了，
     * 留下的闹钟会变成"幽灵提醒"。这里一次性把它们取消掉。
     */
    private fun cancelLegacyCredentialAlarms(context: Context, am: AlarmManager, prefs: SharedPreferences) {
        if (prefs.getBoolean(KEY_MIGRATED, false)) return
        val legacy = runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }.getOrNull()
        legacy?.getStringSet(KEY_CODES, null)?.forEach { raw ->
            val code = raw.toIntOrNull() ?: return@forEach
            PendingIntent.getBroadcast(
                context,
                code,
                cancelIntent(context),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )?.let { am.cancel(it) }
        }
        legacy?.edit()?.remove(KEY_CODES)?.apply()
        prefs.edit().putBoolean(KEY_MIGRATED, true).apply()
    }

    fun cancelAll(context: Context) {
        val am = context.getSystemService<AlarmManager>() ?: return
        val prefs = devicePrefs(context)
        cancelRegistered(context, am, prefs)
        prefs.edit()
            .remove(KEY_CODES)
            .remove(KEY_PLAN)
            .remove(KEY_NEXT_AT)
            .apply()
    }

    private fun Pending.toPlanned(): PlannedAlarm = PlannedAlarm(
        kind = kind.name,
        atMillis = atMillis,
        lead = lead,
        name = clazz?.course?.name,
        teacher = clazz?.course?.teacher.orEmpty(),
        location = clazz?.course?.location.orEmpty(),
        date = clazz?.date.orEmpty(),
        dayOfWeek = clazz?.dayOfWeek ?: 0,
        startUnit = clazz?.startUnit ?: 0,
        endUnit = clazz?.endUnit ?: 0,
        startMinutes = clazz?.startMinutes ?: 0,
        endMinutes = clazz?.endMinutes ?: 0,
        courseId = clazz?.course?.id ?: 0,
    )

    private fun PlannedAlarm.toPending(): Pending? {
        val kindValue = runCatching { AlarmKind.valueOf(kind) }.getOrNull() ?: return null
        return Pending(
            kind = kindValue,
            at = LocalDateTime.ofInstant(Instant.ofEpochMilli(atMillis), ZoneId.systemDefault()),
            clazz = toScheduledClass(),
            lead = lead,
        )
    }
}
