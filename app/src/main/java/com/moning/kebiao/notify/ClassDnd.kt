package com.moning.kebiao.notify

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ConditionProviderService
import android.service.notification.ZenPolicy
import android.util.Log
import com.moning.kebiao.schedule.DndSegment
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 上课自动免打扰。
 *
 * 为什么不能用 `setInterruptionFilter()`：Android 15 起 targetSdk ≥ 35 的应用改**全局**
 * 勿扰状态会被系统忽略。官方替代路径是自己拥有一条 [AutomaticZenRule]，用条件（condition）
 * 去开/关它——只需要用户授予「勿扰权限」，不需要任何厂商白名单。
 *
 * 两个刻意的设计：
 * 1. 规则策略里**放行闹钟**（[ZenPolicy.Builder.allowAlarms]）。否则免打扰会连我们自己的
 *    课前提醒一起吃掉，那这门功能就是负收益。
 * 2. 开/关的下发条件不对称，见 [applyDesired]。
 */
object ClassDnd {
    private const val TAG = "ClassDnd"
    private const val PREFS = "kebiao_dnd"
    private const val KEY_ACTIVE_SEGMENT = "activeSegment"
    private const val KEY_TRACE = "lastEval"
    private const val KEY_ENABLED = "enabled"

    /** 补发"关"已经试了几次（记号还挂着的时候才有意义，见 [settleRelease]） */
    private const val KEY_RELEASE_TRIES = "releaseTries"

    /** 系统侧状态可能被重置（开机、覆盖安装）：下次对账无条件重发一次 */
    private const val KEY_RESEND = "resend"

    /**
     * 我们**开**之前系统是什么过滤级别。**只作诊断**，不参与任何判断。
     *
     * 本来想拿它回答"这次静音到底是谁引起的"（开之前没静音 ⇒ 是我们开的 ⇒ 才敢强行解除），
     * 真机上量下来它不可靠：刚 `cmd notification set_dnd off` 完就读到 2，同一次对账里
     * 开头读到 1、写规则时又读到 2。拿它当闸门会把补发永久挡死，正是要修的那个毛病。
     */
    private const val KEY_FILTER_BEFORE = "filterBefore"

    /** "关"最多补发几次（每次间隔 [VERIFY_DELAY_MS]，所以总共几秒内就打完） */
    private const val RELEASE_MAX_TRIES = 3

    /**
     * 记号最多留多久。
     *
     * 记号现在只在**确认系统不静音了**之后才清（见 [settleRelease]），所以正常情况下一两秒就清掉了。
     * 万一系统时间被大跳、或者机器关机很久，记号会留到下一节课都过去了还挂着 ——
     * 这条兜底让它在"这节课结束 [STALE_RELEASE_HOURS] 小时之后"认输，避免没完没了地碰系统。
     */
    private const val STALE_RELEASE_HOURS = 2L

    /** 下发"关"之后多久回读系统状态（见 [scheduleVerify]）。 */
    private const val VERIFY_DELAY_MS = 3000L

    /** Android 10 起才有可用的 `AutomaticZenRule` 构造器 + `ZenPolicy`（Builder 要 15，见 ensureRule） */
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    const val RULE_NAME = "上课免打扰"

    /** 条件 id 的 authority 必须是本包名，否则系统拒收 */
    fun conditionId(context: Context): Uri =
        Uri.Builder().scheme("condition").authority(context.packageName).path("/class-dnd").build()

    private fun provider(context: Context) = ComponentName(context, ClassDndConditionProvider::class.java)

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasAccess(context: Context): Boolean {
        val nm = context.notificationManager() ?: return false
        return runCatching { nm.isNotificationPolicyAccessGranted }.getOrDefault(false)
    }

    /** 系统「勿扰权限」授权页 */
    fun openAccessSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(intent) }.isFailure) {
            SystemAccess.openAppDetails(context)
        }
    }

    fun currentFilter(context: Context): Int? {
        val nm = context.notificationManager() ?: return null
        return runCatching { nm.currentInterruptionFilter }.getOrNull()
    }

    /** 把系统勿扰过滤级别翻译成人话，给设置页和自检页用 */
    fun filterLabel(filter: Int?): String = when (filter) {
        NotificationManager.INTERRUPTION_FILTER_ALL -> "全部允许"
        NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "仅优先"
        NotificationManager.INTERRUPTION_FILTER_ALARMS -> "仅闹钟"
        NotificationManager.INTERRUPTION_FILTER_NONE -> "全部静音"
        NotificationManager.INTERRUPTION_FILTER_UNKNOWN -> "未知"
        null -> "读不到"
        else -> "其他($filter)"
    }

    fun ringerMode(context: Context): Int? =
        context.getSystemService(AudioManager::class.java)
            ?.let { runCatching { it.ringerMode }.getOrNull() }

    /** 我们名下所有规则的 id（正常只有一条；重复了就都算我们的，见 [ensureRule]） */
    private fun ruleIds(context: Context, nm: NotificationManager): List<String> {
        val wanted = conditionId(context)
        return runCatching {
            nm.automaticZenRules.entries
                .filter { it.value.conditionId == wanted }
                .map { it.key }
                .sorted()
        }.getOrDefault(emptyList())
    }

    /** 找到我们自己的规则 id；没有就建一条。多于一条时**只留一条** */
    fun ensureRule(context: Context): String? = ensureRules(context).firstOrNull()

    private fun ensureRules(context: Context): List<String> {
        if (!supported) return emptyList()
        val nm = context.notificationManager() ?: return emptyList()
        if (!hasAccess(context)) return emptyList()
        val wanted = conditionId(context)

        val existing = ruleIds(context, nm)
        if (existing.isNotEmpty()) {
            // 多于一条时删掉多余的：两条同 conditionId 的规则各自记自己的状态，
            // 而我们只给"第一条"下发，就会出现"开生效、关打空"（另一条还挂着 TRUE，
            // 手机就一直静音退不出来）。历史包袱见 DndProbe（已删）。
            existing.drop(1).forEach { id ->
                runCatching { nm.removeAutomaticZenRule(id) }
                    .onFailure { Log.w(TAG, "清理重复规则 $id 失败: ${it.message}") }
            }
            return listOf(existing.first())
        }

        val policy = ZenPolicy.Builder()
            .disallowAllSounds()
            .allowAlarms(true)             // 放行闹钟：保住我们自己的课前提醒
            .allowReminders(false)
            .allowEvents(false)
            .allowMessages(ZenPolicy.PEOPLE_TYPE_NONE)
            .allowCalls(ZenPolicy.PEOPLE_TYPE_NONE)
            .allowRepeatCallers(false)
            .showFullScreenIntent(true)    // 熄屏时的全屏到课提醒仍要弹
            .showStatusBarIcons(true)
            .showInNotificationList(true)
            .showPeeking(false)
            .showLights(false)
            .build()

        // ⚠ `AutomaticZenRule.Builder` 是 **API 35** 才有的（查 android-35/data/api-versions.xml：
        // `android/app/AutomaticZenRule$Builder since 35`），不是 Android 10。
        // 早先按 Q(29) 门槛直接 new Builder，在 vivo / Android 11 上抛
        // `NoClassDefFoundError: android.app.AutomaticZenRule$Builder`，而且是 Error、
        // 又落在 runCatching 外面 —— 调度协程一跑就整个进程崩，表现为"免打扰永远不生效"。
        // Android 10~14 走下面那个 6 参构造器（API 29 起就有，15 上只是标了过时）。
        return runCatching {
            val rule = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                AutomaticZenRule.Builder(RULE_NAME, wanted)
                    .setOwner(provider(context))
                    .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                    .setZenPolicy(policy)
                    .setEnabled(true)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AutomaticZenRule(
                    RULE_NAME,
                    provider(context),
                    provider(context),
                    wanted,
                    policy,
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                    true,
                )
            }
            nm.addAutomaticZenRule(rule)
        }.onFailure { Log.w(TAG, "addAutomaticZenRule 失败: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
            ?.let { listOf(it) }
            .orEmpty()
    }

    /** 我们这条规则当前是否处于激活态（系统侧真实值） */
    fun isRuleActive(context: Context): Boolean? {
        if (!supported) return null
        val nm = context.notificationManager() ?: return null
        if (!hasAccess(context)) return null
        val ids = ruleIds(context, nm)
        if (ids.isEmpty()) return false
        return ids.any { runCatching { nm.getAutomaticZenRuleState(it) == 1 }.getOrDefault(false) }
    }

    /**
     * 把规则切到期望状态。
     *
     * **判断"要不要下发"只看我们自己记的那份意图，不看 [NotificationManager] 的回读。**
     * 实测（HyperOS 4）：规则激活后系统会把我们那条 condition 清成 null（我们的条件 id 从未被
     * 系统订阅），于是 `getAutomaticZenRuleState()` 一路返回 FALSE，而 `mInterruptionFilter`
     * 仍停在 PRIORITY。用它做去重的后果是"开"反复下发、"关"被整个吞掉，
     * 表现就是下课后手机一直静音不恢复。
     *
     * 记的是**命中的那个区间**而不是一个布尔，因此下发策略是不对称的：
     * - 开：只在换了一节课时下发。同一节课内重复下发没有意义，用户手动关掉后也不该被我们顶回来；
     *   而下一节课的 key 不同，所以即使这一节的写入被系统吞了，下一节也能自愈。
     * - 关：只在记号还挂着（= 确实是我们开的）时下发，漏一次就由 [reconcile] 补上。
     *   **不拿"系统还在静音"当作要重试的理由**（那是用户自己点的磁贴、系统睡眠定时，我们顶不掉，
     *   照着它写会退化成每 15 分钟一次的无效重试）；但下发的**结果**是要确认的，见 [settleRelease]。
     *
     * @param segment 当前命中的免打扰区间；不在任何区间内传 null
     *
     * 每次判断都会把结论记进 [trace]，因为这条链路成功时完全静默。
     */
    fun applyDesired(context: Context, segment: DndSegment?, why: String = "") {
        if (!supported) return
        val nm = context.notificationManager() ?: return
        val filter = runCatching { nm.currentInterruptionFilter }.getOrDefault(-1)
        val wanted = segment?.key

        val stored = storedSegment(context)
        val verdict = if (!hasAccess(context)) {
            "无勿扰权限"
        } else if (wanted != null && wanted == stored && !resendRequested(context)) {
            // 开机/覆盖安装后系统侧的规则会被重置，所以我们自己挂了"重发一次"的标记，
            // 命中它时不走这条捷径（见 requestResend）。
            "本节已下发过"
        } else if (wanted != null) {
            val ids = ensureRules(context)
            when {
                ids.isEmpty() -> "规则建立失败"
                write(context, ids, wanted) -> "下发开成功"
                else -> "下发被系统拒绝"
            }
        } else {
            // 该关了。记号还在就说明**是我们开的**（记号只在确认关掉之后才清），
            // 于是这里可以从容补发，直到系统真的不静音为止。见 settleRelease。
            settleRelease(context, nm, stored, filter)
        }
        trace(context, filter, verdict, why)
    }

    /**
     * 「关」这一步的收尾：把系统从静音里拉回来，**确认成功了才肯放手**。
     *
     * 老版本这里是"看记号"：记号空了就一律判"静音不是我们造成的，不碰"。而记号是在
     * [write] 里**下发之前**就抹掉的，`setAutomaticZenRuleState()` 又是 oneway 的 ——
     * 一旦那一次 STATE_FALSE 被系统吞掉，我们就再也认不出这条规则是自己开的，
     * 之后每一次对账都判"不碰"，手机一直静音到用户自己动手。
     * 表现正是"上课能自动静音、下课永远不恢复"。
     *
     * 现在换成两件事：
     * 1. **记号保留到确认**：下发"关"不再清记号，只有这里读到"系统已经不静音了"才清。
     *    于是"该关"这件事每次对账都还能被认出来（[stored] 非空就是"是我们开的"）。
     * 2. **有界重试**：连试 [RELEASE_MAX_TRIES] 次；每次之间靠 [scheduleVerify] 隔 3 秒。
     *    试完还不行就认输并清记号（不再没完没了地刷 Zen Log）。
     *
     * 用户自己按的勿扰磁贴走不到这里：那会儿记号是空的，[stored] == null 直接返回"不碰"。
     *
     * **别再想着用 `setInterruptionFilter(ALL)` 兜底**（v1.7.1 删掉）：本工程 `targetSdk = 35`，
     * Android 15 起非系统应用改全局勿扰会被**静默忽略**（不抛异常，但也不生效）；
     * 真机上量到的"下课仍是勿扰"其实来自另一条手动规则（`manualRule.enabler=root` 就是我自己
     * 用 `cmd notification set_dnd priority` 造的），我们既顶不掉也不该顶 —— 那是用户的选择。
     * 更糟的是那次调用会**诱骗**下一轮对账读到一瞬间的 `INTERRUPTION_FILTER_ALL`，
     * 于是刚记的账被当成"关已生效"清掉，本来该重试三次只剩一次。所以这条路彻底不要。
     */
    private fun settleRelease(
        context: Context,
        nm: NotificationManager,
        stored: String?,
        filter: Int,
    ): String {
        clearResend(context)
        val tries = prefs(context).getInt(KEY_RELEASE_TRIES, 0)
        if (filter == NotificationManager.INTERRUPTION_FILTER_ALL) {
            // 系统已经不静音了 —— 这才是"关成功"，可以放手
            val wasOurs = stored != null
            clearRelease(context)
            return when {
                wasOurs && tries > 0 -> "关已生效（试了 $tries 次）"
                wasOurs -> "关已生效"
                else -> "当前未静音"
            }
        }
        if (stored == null) return "系统勿扰不是本应用开的（勿扰磁贴/睡眠模式），需手动关"
        if (filter != NotificationManager.INTERRUPTION_FILTER_ALL) {
            // 顺便留个痕：这一轮我们看到系统还静音
            Log.i(TAG, "系统仍在勿扰（filter=$filter），准备补发关")
        }

        val end = segmentEnd(stored)
        if (end != null && java.time.LocalDateTime.now().isAfter(end.plusHours(STALE_RELEASE_HOURS))) {
            clearRelease(context)
            return "这节课早已结束，不再补发关"
        }
        if (tries >= RELEASE_MAX_TRIES) {
            clearRelease(context)
            return "补发关 $tries 次仍未生效，放弃（若仍静音请手动关闭勿扰）"
        }
        val nth = tries + 1
        bumpTries(context, nth)

        val ids = ensureRules(context)
        val sent = ids.isNotEmpty() && write(context, ids, null)
        scheduleVerify(context)
        return when {
            sent -> if (nth == 1) "下发关成功" else "补发关成功（第 $nth 次）"
            else -> "下发关失败：系统里找不到本应用的规则（第 $nth 次）"
        }
    }

    private fun bumpTries(context: Context, nth: Int) {
        prefs(context).edit().putInt(KEY_RELEASE_TRIES, nth).apply()
    }

    /*
     * 这里曾经有一个 forceUnmute，用 `nm.setInterruptionFilter(INTERRUPTION_FILTER_ALL)` 走
     * "手动通道"兜底，本意是防"系统把静音挂到了 MANUAL_RULE 上、规则置 FALSE 也解不掉"。
     * v1.7.1 删掉，两个理由：
     * 1. 它本来就不被允许：本工程 targetSdk = 35，Android 15 起非系统应用改全局勿扰会被
     *    静默忽略 —— 调用成功返回、系统纹丝不动。真机上唯一有效的是 `cmd notification set_dnd off`
     *    （root/系统命令），不是应用能做的事。
     * 2. 它会误事：调用之后下一轮对账会读到一瞬间的 INTERRUPTION_FILTER_ALL，于是 settleRelease
     *    把"关已生效"记上并 clearRelease() 抹掉记号，本来该重试三次只剩一次。
     *
     * 至于真机上量到的"下课仍是勿扰"：dumpsys notification 显示那是一条手动勿扰规则
     * （manualRule.enabler=root，正是我用 `cmd notification set_dnd priority` 造的），
     * 用户自己按的磁贴，我们既顶不掉也不该顶。对此我们只把实情说清楚，见 settleRelease。
     */

    /**
     * 真正下发给系统的那一步。成功返回 true。
     *
     * 记号的规矩（v1.7.1 改）：下发"开"时立刻把记号改成这一节；下发"关"时**不动记号** ——
     * 记号要一直留到下一次对账确认系统真的不静音了，才由 [settleRelease] 清掉。
     * 早先是"关"一发出就抹记号，结果 `setAutomaticZenRuleState()` 被系统吞掉时，我们就再也
     * 认不出这条规则是自己开的，"关"永远发不出去，手机一直静音 —— 那就是用户报的故障。
     *
     * 另外**先落记号、再碰系统**：反过来会在两步之间被杀时留下"系统已被我们静音、记号却还是空"，
     * 同样认不出来。现在最坏只是多记一笔，下一次对账会照常下发一次"关"，重复关没有副作用。
     */
    private fun write(context: Context, ruleIds: List<String>, wanted: String?): Boolean {
        if (ruleIds.isEmpty()) return false
        val nm = context.notificationManager() ?: return false
        val previous = storedSegment(context)
        // 必须在碰系统之前读：只作诊断（见 KEY_FILTER_BEFORE）
        val filterBefore = runCatching { nm.currentInterruptionFilter }
            .getOrDefault(NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
        if (wanted != null) prefs(context).edit().putString(KEY_ACTIVE_SEGMENT, wanted).apply()
        val active = wanted != null
        val condition = Condition(
            conditionId(context),
            if (active) "上课中，已静音" else "已下课，恢复通知",
            if (active) Condition.STATE_TRUE else Condition.STATE_FALSE,
        )
        val ok = runCatching {
            ruleIds.forEach { nm.setAutomaticZenRuleState(it, condition) }
            Log.i(TAG, "免打扰 → ${if (active) "开 $wanted" else "关"}")
            true
        }.onFailure {
            // 系统没接受就把记号撤回，否则这条规则会被"本节已下发过"挡到下课
            if (active) prefs(context).edit().putString(KEY_ACTIVE_SEGMENT, previous).apply()
            Log.w(TAG, "setAutomaticZenRuleState 失败: ${it.message}")
        }.getOrDefault(false)
        if (!ok) return false

        val edit = prefs(context).edit().remove(KEY_RESEND)
        if (active) {
            // 开了新的一节：上一节的补发次数作废，并记下"开之前静不静音"（诊断用）
            edit.remove(KEY_RELEASE_TRIES).putInt(KEY_FILTER_BEFORE, filterBefore)
        }
        edit.apply()
        if (!active) scheduleVerify(context)
        return true
    }

    /**
     * 下课后 3 秒再对一次账。
     *
     * 为什么需要：`setAutomaticZenRuleState()` 是异步的，刚发完就回读肯定还是旧的过滤级别；
     * 而真正要等的那件事（"系统到底有没有把静音解掉"）往往要几百毫秒才见分晓。只靠每 15 分钟的
     * 看门狗来确认，下课到恢复声音之间可能白静音十几分钟 —— 用户看到的就是"自动退出不工作"。
     * 这里没有拿 `dndSegmentsNow()`（会绕出一个 `ClassDnd` ←→ `ReminderScheduler` 的循环依赖），
     * 而是直接再跑一次 `applyDesired(null)`：那一支只在"记号已空 + 有欠账 + 开之前没静音"时
     * 才会动系统，所以即便这 3 秒里刚好上课了，也只是重放一次"关"，下一节课的 `DND_ON` 会纠正。
     */
    private fun scheduleVerify(context: Context) {
        val app = context.applicationContext
        runCatching {
            Handler(Looper.getMainLooper()).postDelayed({
                runCatching { applyDesired(app, null, why = "补验") }
                    .onFailure { Log.w(TAG, "补验失败: ${it.message}") }
            }, VERIFY_DELAY_MS)
        }.onFailure { Log.w(TAG, "排补验失败: ${it.message}") }
    }

    /**
     * 最后一次判断的现场快照（DE 盘）。
     *
     * 免打扰正常工作时全程静默，什么痕迹都不留；而这台机器的 logcat 是被系统关掉的。
     * 没有这一行，"下课没恢复声音"这种故障只能靠猜 —— 实测确实猜了一轮才定位到。
     */
    private fun trace(context: Context, filter: Int, verdict: String, why: String) {
        val at = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        val tail = if (why.isEmpty()) "" else " ←$why"
        prefs(context).edit().putString(KEY_TRACE, "$at 勿扰=$filter $verdict$tail").apply()
    }

    /** 最后一次判断的现场，给设置页读 */
    fun lastTrace(context: Context): String? =
        prefs(context).getString(KEY_TRACE, null)

    /**
     * 开关状态在 **DE 盘**留一份镜像。
     *
     * 原因：`SettingsStore` 存在 CE 盘，开机后到首次解锁之间读不到；而"重启没解锁就去上课"
     * 恰恰是最需要免打扰照常生效的场景。与 [AlarmPlan] 同一套思路。
     */
    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun enabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    /**
     * 对账：按已算好的免打扰区间决定现在该开还是该关。
     *
     * 每次重排闹钟、开机、看门狗巡检都会调用，所以即使某次闹钟被系统清理，
     * 状态也能在下一次对账时纠正回来。
     */
    fun reconcile(context: Context, segments: List<DndSegment>, now: java.time.LocalDateTime, why: String = "") {
        if (!supported) return
        if (!enabled(context)) {
            // 功能关着：让 applyDesired 自己判断是否需要补一次"关"
            applyDesired(context, null, why)
            return
        }
        val date = now.toLocalDate()
        val minutes = now.hour * 60 + now.minute
        applyDesired(context, segments.firstOrNull { it.date == date && it.contains(minutes) }, why)
    }

    /** 我们记的那份"当前应该静音到哪一节课"；null = 不应该静音（DE 盘，直启阶段也可读） */
    fun storedSegment(context: Context): String? =
        prefs(context).getString(KEY_ACTIVE_SEGMENT, null)

    /** 记号里那节课的结束时刻。**只读记号、不查课表**，所以 Direct Boot 也能用 */
    fun storedEnd(context: Context): java.time.LocalDateTime? = segmentEnd(storedSegment(context))

    /** 把 `日期-起-止` 形式的记号（见 [DndSegment.key]）解成结束时刻 */
    private fun segmentEnd(key: String?): java.time.LocalDateTime? {
        val parts = key?.split('-') ?: return null
        if (parts.size != 5) return null
        return runCatching {
            LocalDate.of(parts[0].toInt(), parts[1].toInt(), parts[2].toInt())
                .atStartOfDay()
                .plusMinutes(parts[4].toLong())
        }.getOrNull()
    }

    /**
     * 不看课表，只靠记号本身判断"这一段已经过完了"就补一次"关"。
     *
     * 给 Direct Boot 用：开机到首次解锁之间读不到数据库（算不出免打扰区间），
     * 但记号 `日期-起-止` 里本身带着结束时间，足够判断这一节是不是已经下课了。
     */
    fun releaseIfExpired(context: Context, now: java.time.LocalDateTime, why: String = "") {
        if (!supported) return
        val end = storedEnd(context) ?: return
        if (!now.isBefore(end)) applyDesired(context, null, why)
    }

    /**
     * 请下一次对账**无条件重发一次**（开机 / 覆盖安装 / 改系统时间之后）。
     *
     * 这些事件会让系统侧那条规则被重置，而我们 DE 盘里的记号还在 ——
     * 不重发的话，正在上的这节课会被"本节已下发过"挡掉，整节课静悄悄不静音。
     *
     * 早先这里是直接抹掉记号（`clearIntent`），有两个毛病：
     * 1. 抹掉之后如果系统那条规则还停在激活态，我们就再也认不出它是我们开的，
     *    "关"永远发不出去，手机一直静音（这正是"自动退出不工作"的形状之一）；
     * 2. 抹掉之后如果开机时不在上课，也不会补发任何东西，白抹。
     * 现在只挂一个"重发一次"的标记，记号继续如实反映"是我们开的"。
     */
    fun requestResend(context: Context) {
        prefs(context).edit().putBoolean(KEY_RESEND, true).apply()
    }

    private fun resendRequested(context: Context): Boolean =
        prefs(context).getBoolean(KEY_RESEND, false)

    private fun clearResend(context: Context) {
        prefs(context).edit().remove(KEY_RESEND).apply()
    }

    /**
     * 收工：标记"这节免打扰已经了结" —— 清记号、清补发次数、清诊断值。
     *
     * **只在确认系统真的不静音了之后调用**（或者确认这件事已经无法挽回）。
     * 记号是我们的唯一凭据：它在 = "这条静音是我们开的"，我们就有责任关回去。
     */
    private fun clearRelease(context: Context) {
        prefs(context).edit()
            .remove(KEY_ACTIVE_SEGMENT)
            .remove(KEY_RELEASE_TRIES)
            .remove(KEY_FILTER_BEFORE)
            .apply()
    }

    /** 条件宿主被订阅时要重播的期望状态 */
    fun storedDesired(context: Context): Boolean = storedSegment(context) != null

    /**
     * 系统此刻问「该静音吗」时要给的**实时**答案。
     *
     * 2026-10-14 真机 bug（主力机取证）：以前这里复读 [storedDesired]（上次判定留下的记号）。
     * 系统 Zen 日志显示：上课开始时我们的条件把勿扰打开了（当天 10:09、10:10 各一次），
     * 之后**再没有人来关** —— "关"原本要靠下课那条闹钟，闹钟一旦被清掉/漏掉，
     * 记号就一直停在"上课中"，系统每次来问都得到 TRUE，
     * 手机一直静音，直到用户自己按快捷开关（真机上是 10:16）。
     *
     * 现在按**记号里带的结束时刻**判断（记号形如 `日期-起-止`，见 [storedEnd]）：
     * 过了那一刻就一律回答 false —— 不查课表、不依赖任何闹钟，Direct Boot 阶段同样成立。
     * 系统会周期性来问（`onRequestConditions`），所以即使"下课关掉"那一步漏了，
     * 下一次询问就把勿扰关掉。
     */
    fun shouldSilenceNow(
        featureEnabled: Boolean,
        segmentEnd: java.time.LocalDateTime?,
        now: java.time.LocalDateTime,
    ): Boolean = featureEnabled && segmentEnd != null && now.isBefore(segmentEnd)

    /** 给系统用的答案：开关开着、且现在还没到记号里那一节的下课时刻 */
    fun desiredNow(context: Context): Boolean =
        shouldSilenceNow(enabled(context), storedEnd(context), java.time.LocalDateTime.now())

    /**
     * 系统来问"现在该静音吗"时，**唯一**该给它的答案。
     *
     * 2026-10-14 修：以前提供者只复读 [storedDesired]（上次判定），**不看功能开关**。
     * 于是"设置里已经把上课自动静音关掉"之后，只要那条 ZenRule 还挂在系统里，
     * 系统每次来问都会得到"上课中，已静音"，手机就一直是勿扰 —— 用户看到的是
     * "免打扰没有正常退出"。真机取证：`dumpsys notification` 里 `enabled=TRUE` 的规则
     * 在开关关闭（`dndEnabled=false`、DE 镜像 `enabled=false`）的情况下当天仍激活过一次。
     *
     * 现在的规矩：**功能关着 → 一律 false**，系统手里没有能开的规则就不可能静音。
     */
    /**
     * 按开关同步**系统侧那条规则**的启用状态。
     *
     * 为什么必须做这一手（2026-10-14）：规则一旦建好就留在系统里，功能关掉以后它仍然
     * `enabled=TRUE` 且仍被订阅。App 被"一键清理"或强停时，**闹钟会被系统一起清掉** ——
     * 我们再也没有机会补发 STATE_FALSE，而上一轮发布过的"上课中，已静音"还挂在系统里，
     * 手机就一直静音（用户报的「免打扰没有正常退出」）。
     * 把规则直接禁用掉，系统手里就没有能开的规则，这条路径就不存在了。
     *
     * 重新打开功能时再启用回来；`ensureRules` 已经能处理"规则不存在"的情况。
     */
    fun syncRuleEnabled(context: Context) {
        if (!supported) return
        val nm = context.notificationManager() ?: return
        val want = enabled(context)
        runCatching {
            for (id in ensureRules(context)) {
                val rule = nm.getAutomaticZenRule(id) ?: continue
                if (rule.isEnabled == want) continue
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    rule.isEnabled = want
                    nm.updateAutomaticZenRule(id, rule)
                } else if (!want) {
                    // 29 以下没有"禁用规则"的 API，只能删掉；功能再打开时 ensureRules 会重建
                    nm.removeAutomaticZenRule(id)
                }
            }
        }.onFailure { Log.w(TAG, "同步规则启用状态失败: ${it.javaClass.simpleName}: ${it.message}") }
    }
}

/**
 * 自动规则的宿主服务。系统订阅/取消订阅我们的条件时会拉起它。
 * 收到 onSubscribe 后重播当前期望状态，否则设备重启后规则会停在关闭态。
 */
class ClassDndConditionProvider : ConditionProviderService() {
    override fun onConnected() {
        Log.d(TAG, "onConnected")
    }

    override fun onSubscribe(conditionId: Uri) {
        val active = ClassDnd.desiredNow(applicationContext)
        runCatching {
            notifyCondition(
                Condition(
                    conditionId,
                    if (active) "上课中，已静音" else "已下课",
                    if (active) Condition.STATE_TRUE else Condition.STATE_FALSE,
                ),
            )
        }
    }

    override fun onUnsubscribe(conditionId: Uri) {
        Log.d(TAG, "onUnsubscribe $conditionId")
    }

    override fun onRequestConditions(relevance: Int) {
        // 系统要求刷新：**按此刻重算**该不该静音。别退回 storedDesired / storedSegment ——
        // 复读记号正是"下课了还一直静音"的原因，见 desiredNow 的注释
        val active = ClassDnd.desiredNow(applicationContext)
        runCatching {
            notifyCondition(
                Condition(
                    ClassDnd.conditionId(applicationContext),
                    if (active) "上课中，已静音" else "已下课",
                    if (active) Condition.STATE_TRUE else Condition.STATE_FALSE,
                ),
            )
        }
    }

    private companion object {
        const val TAG = "ClassDndProvider"
    }
}
