package com.moning.kebiao.notify

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.moning.kebiao.R
import com.moning.kebiao.data.AppSettings
import com.moning.kebiao.data.model.ScheduledClass
import com.moning.kebiao.notify.miui.FocusIsland
import com.moning.kebiao.notify.miui.IslandContent
import com.moning.kebiao.schedule.CountdownKind
import com.moning.kebiao.schedule.Countdown
import com.moning.kebiao.schedule.formatClock
import com.moning.kebiao.schedule.humanMinutes
import com.moning.kebiao.ui.AlertActivity
import kotlin.math.max

private fun classPendingIntent(context: Context, clazz: ScheduledClass, requestCode: Int): PendingIntent {
    val intent = Intent(context, AlertActivity::class.java).apply {
        putExtra(AlertActivity.EXTRA_NAME, clazz.course.name)
        putExtra(AlertActivity.EXTRA_LOCATION, clazz.course.location)
        putExtra(AlertActivity.EXTRA_TIME, "${formatClock(clazz.startMinutes)} - ${formatClock(clazz.endMinutes)}")
        putExtra(AlertActivity.EXTRA_DATE, clazz.date)
        putExtra(AlertActivity.EXTRA_NOTE, clazz.course.note)
    }
    return PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun openAppIntent(context: Context): PendingIntent {
    val intent = Intent(context, com.moning.kebiao.ui.MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    return PendingIntent.getActivity(
        context,
        9000,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/**
 * 是否走「主动适配 HyperIsland」这条路：小米/澎湃 + 岛总开关开 + 用户显式开了 HyperIsland 渲染
 * + 本机确实装了 HyperIsland。四条全满足才走；否则回落到官方 Live Updates / 焦点通知的原上岛方式。
 *
 * HyperIsland 的 notification_island 模板把通知 title 摆到岛 A 区（摄像头左）、subText 摆到 B 区（右），
 * 两侧都能放文字，还能带进度条与按钮（来自通知的 actions），因此这里发干净的标准通知即可。
 */
private fun useHyperIsland(context: Context, settings: AppSettings): Boolean =
    DeviceProbe.isXiaomi && settings.islandHyperIsland && HyperIslandAdapter.installed(context)

fun beforeClassNotification(
    context: Context,
    clazz: ScheduledClass,
    leadMinutes: Int,
    settings: AppSettings,
): android.app.Notification {
    val timeRange = "${formatClock(clazz.startMinutes)} - ${formatClock(clazz.endMinutes)}"
    val content = buildString {
        append(timeRange)
        if (clazz.location.isNotBlank()) append("  ·  ").append(clazz.location)
        if (clazz.course.teacher.isNotBlank()) append("  ·  ").append(clazz.course.teacher)
    }

    // 主动适配 HyperIsland（方案A）：岛只读 title+subtitle → 小岛/大岛保持极简「即将上课 · N分」；
    // 完整详情（课名 · 时间段 · 地点 · 老师）放进 contentText/BigText，下拉/锁屏通知里看
    // （需在 HyperIsland 关掉「替换通知为焦点通知」，否则 HI 会用 title+subtitle 覆盖通知栏）。
    if (useHyperIsland(context, settings)) {
        val fullDetail = "${clazz.course.name}  ·  $content"
        return NotificationCompat.Builder(context, Channels.REMINDER)
            .setSmallIcon(R.drawable.ic_stat_class)
            .setContentTitle("即将上课")
            .setSubText("${leadMinutes}分")
            .setContentText(fullDetail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(fullDetail))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(classPendingIntent(context, clazz, clazz.startMinutes))
            .setSound(null)
            .setVibrate(if (settings.vibrate) longArrayOf(0, 180, 100, 180) else null)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    val builder = NotificationCompat.Builder(context, Channels.REMINDER)
        .setSmallIcon(R.drawable.ic_stat_class)
        .setContentTitle("${leadMinutes}分钟后上课：${clazz.course.name}")
        .setContentText(content)
        .setStyle(NotificationCompat.BigTextStyle().bigText(content))
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setAutoCancel(true)
        .setContentIntent(openAppIntent(context))
        .setSound(null)
        .setVibrate(if (settings.vibrate) longArrayOf(0, 180, 100, 180) else null)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    if (DeviceProbe.isXiaomi && settings.islandNative) {
        FocusIsland.attach(
            context,
            builder,
            IslandContent(
                ticker = "${leadMinutes}分后上课",
                aodTitle = "${leadMinutes}min",
                title = clazz.course.name,
                content = "${formatClock(clazz.startMinutes)} ${clazz.location}",
                orderId = "pre-${clazz.date}-${clazz.startUnit}",
                sequence = 1,
            ),
        )
    }
    return builder.build()
}

fun afterClassNotification(
    context: Context,
    finished: ScheduledClass,
    next: ScheduledClass?,
    settings: AppSettings,
): android.app.Notification {
    val title = if (next == null) "${finished.course.name} 已下课" else "已下课 · 下一节 ${next.course.name}"
    val text = if (next == null) {
        "今日课程结束，好好休息"
    } else {
        val parts = listOf(
            formatClock(next.startMinutes) + " 上课",
            next.location.takeIf { it.isNotBlank() },
        ).filterNotNull()
        parts.joinToString("  ·  ")
    }

    // 主动适配 HyperIsland：岛只读 title + subtitle。左=状态"已下课"，右=下一节的「时间 · 课名 · 地点」
    // （无下一节则提示今日结束）。完整信息留在 contentText 供下拉通知栏。
    if (useHyperIsland(context, settings)) {
        val hiSub = next?.let {
            buildString {
                append(formatClock(it.startMinutes))
                if (it.course.name.isNotBlank()) append(" · ").append(it.course.name)
                if (it.location.isNotBlank()) append(" · ").append(it.location)
            }
        } ?: "今日课程结束"
        val hiBuilder = NotificationCompat.Builder(context, Channels.REMINDER)
            .setSmallIcon(R.drawable.ic_stat_class)
            .setContentTitle("已下课")
            .setSubText(hiSub)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(if (next != null) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .setVibrate(if (settings.vibrate && next != null) longArrayOf(0, 120) else null)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (next != null) {
            hiBuilder.addAction(0, "查看课表", classPendingIntent(context, next, next.startMinutes + next.dayOfWeek * 100))
        }
        return hiBuilder.build()
    }

    val builder = NotificationCompat.Builder(context, Channels.REMINDER)
        .setSmallIcon(R.drawable.ic_stat_class)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setPriority(if (next != null) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
        .setCategory(NotificationCompat.CATEGORY_EVENT)
        .setAutoCancel(true)
        .setContentIntent(openAppIntent(context))
        .setVibrate(if (settings.vibrate && next != null) longArrayOf(0, 120) else null)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
    if (next != null) {
        builder.addAction(
            0,
            "查看课表",
            classPendingIntent(context, next, next.startMinutes + next.dayOfWeek * 100),
        )
    }
    return builder.build()
}

fun countdownNotification(
    context: Context,
    countdown: Countdown,
    sequence: Int,
    settings: AppSettings,
): android.app.Notification {
    val minutes = max(1, countdown.minutes)
    // ── 岛上文案的实测结论（OS4.0.0.7 / Android 17，见交接文档 2.2.1）──
    // 1. 实时通知在超级岛上**只有一个文字槽**，取的是通知 title，渲染在左侧图标之后；
    //    右侧"时间"位置其实是系统电池图标+电量，不是应用可控内容。
    // 2. 该槽大约只能放 10 个汉字，超出会从尾部截断（实测「上课中 · 距下课 29 分钟」
    //    显示成「上课中 · 距下课 29 分」）。
    // 3. 设 subText 会让岛只显示左侧、整条消失；setShortCriticalText 在 SystemUI 侧
    //    仍是 null，填不进右槽。两者都别用。
    // 因此把"状态 + 时间"压进 title 一个槽：`上课中 · 29分`
    val status = when (countdown.kind) {
        CountdownKind.IN_CLASS -> "上课中"
        CountdownKind.BEFORE_CLASS -> "即将上课"
        CountdownKind.IDLE -> "空闲"
    }
    val islandText = when (countdown.kind) {
        CountdownKind.IN_CLASS -> "上课中 · ${minutes}分"
        CountdownKind.BEFORE_CLASS -> "即将上课 · ${minutes}分"
        CountdownKind.IDLE -> "空闲"
    }
    // 通知栏（下拉后）空间充足，用完整措辞
    val clock = when (countdown.kind) {
        CountdownKind.IN_CLASS -> "距下课 $minutes 分钟"
        CountdownKind.BEFORE_CLASS -> "距上课 $minutes 分钟"
        CountdownKind.IDLE -> countdown.detail
    }
    val courseLine = listOf(countdown.lessonName, countdown.location)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

    // ── 主动适配 HyperIsland（用户开了 HyperIsland 渲染且本机装了才走；否则下方原有上岛方式一字不改）──
    // HyperIsland 的 notification_island 模板把「通知 title」摆到岛 A 区（摄像头左）、
    // 「通知 subText」摆到 B 区（摄像头右），两侧都能放文字——正好做到用户要的「左状态、右倒计时」。
    // 再叠加 setProgress（已用/总时长）与一个 action（查看课表）→ 岛上带进度条与按钮。
    // 官方 Live Updates 那条 promoted 通道只能「左图标 + 右一行」，才是之前不满意的根因。
    // 这里发一条干净的标准常驻通知，不写 requestPromotedOngoing、也不塞 miui.focus.param。
    if (useHyperIsland(context, settings)) {
        // 课中倒计时保持极简：小岛/大岛只显示「状态 + 倒计时 + 进度圈」，不带课名/地点。
        val islandRight = "${minutes}分"
        val body = listOf(clock, courseLine).filter { it.isNotBlank() }.joinToString("  ·  ")
        val hiBuilder = NotificationCompat.Builder(context, Channels.COUNTDOWN)
            .setSmallIcon(R.drawable.ic_stat_art)
            .setContentTitle(status)                        // A 区（左）：图标 + 当前状态
            .setSubText(islandRight)                        // B 区（右）：倒计时
            .setContentText(body)                           // 下拉通知栏正文
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(android.app.Notification.VISIBILITY_SECRET)
            .setContentIntent(openAppIntent(context))
        // 岛上刻意不放按钮、不用 BigText：保持「图标 / 状态 / 摄像头 / 倒计时 / 进度圈」极简。
        if (countdown.kind == CountdownKind.IN_CLASS) {
            // 进度 = 已上时长 / 本节课总时长；HyperIsland 的进度渲染器读通知的 progress/max → 倒计时圈
            val total = (countdown.elapsedMinutes + minutes).coerceAtLeast(1)
            hiBuilder.setProgress(total, countdown.elapsedMinutes.coerceIn(0, total), false)
        }
        return hiBuilder.build()
    }

    // 「关闭」或「选了 HyperIsland 但本机没装」→ 普通常驻通知，绝不发 promoted，
    // 这样系统原生岛不会和 HyperIsland 抢（promoted 只在下面的 native 分支出现）。
    if (!settings.islandNative) {
        val body = listOf(clock, courseLine).filter { it.isNotBlank() }.joinToString("  ·  ")
        // 自带悬浮岛模式下这条通知要尽量"不存在"：澎湃会把常驻的前台服务通知自动摆到
        // 超级岛上（`miui.systemui.plugin` 的 DynamicIslandWindow），而我们的悬浮窗就在同一
        // 片位置，会被整条盖住。改用 MIN 渠道 + 不再 ongoing，把它从岛和状态栏里摘出去。
        val overlay = settings.islandOverlay
        return NotificationCompat.Builder(
            context,
            if (overlay) Channels.COUNTDOWN_BG else Channels.COUNTDOWN,
        )
            .setSmallIcon(R.drawable.ic_stat_art)
            // 悬浮岛模式下不给文字：澎湃的超级岛取通知 title/content 渲染，
            // 没有文字时它就没有可摆到岛上的内容（见 docs 第 9 节）。
            .setContentTitle(if (overlay) "" else islandText)
            .setContentText(if (overlay) "" else body)
            .setOngoing(!overlay)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(android.app.Notification.VISIBILITY_SECRET)
            .setContentIntent(openAppIntent(context))
            .build()
    }

    val promoted = PromotedNotifications.isAvailable(context)
    val channelId = if (promoted) Channels.COUNTDOWN_LIVE else Channels.COUNTDOWN
    // 岛左侧显示的就是通知的小图标，所以这里用应用插画（ic_stat_art）而不是原来的
    // 单色课表图标——这样岛上左边就是应用自己的图标。
    // 注意：只有倒计时通知用插画；上课提醒仍是单色 ic_stat_class（状态栏里更清晰）。
    val islandIcon = R.drawable.ic_stat_art
    // 倒计时通知很朴素，直接用平台 Builder（compat 包装内部没有可取的平台实例）。
    // 静音由渠道（setSound(null)）保证，平台 Builder 上没有 setSilent。
    val platformBuilder: android.app.Notification.Builder = android.app.Notification.Builder(
        context,
        channelId,
    )
    platformBuilder
        .setSmallIcon(islandIcon)
        .setContentTitle(islandText)  // 岛上唯一的文字槽
        .setContentText(clock)        // 岛上不显示；通知栏里用
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setVisibility(android.app.Notification.VISIBILITY_SECRET)
        .setContentIntent(openAppIntent(context))

    // 先 build 出通知，再往 extras 里塞「请求推广」——
    // 该 extra 才是系统识别实时通知的开关（详见 PromotedNotifications.applyTo 注释）
    val platformNotification = platformBuilder.build()
    val applied = promoted && PromotedNotifications.applyTo(platformNotification)

    val compatBuilder = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(islandIcon)
        .setContentTitle(islandText)
        .setContentText(clock)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setContentIntent(openAppIntent(context))
    if (!applied && DeviceProbe.isXiaomi && settings.islandNative) {
        // 降级：老澎湃走原有的焦点通知参数（是否成岛取决于该包名的授权）
        // param_island 的左右由我们自己指定：title=左，content=右
        FocusIsland.attach(
            context,
            compatBuilder,
            IslandContent(
                ticker = islandText,
                aodTitle = "${minutes}'",
                title = status,
                content = clock,
                orderId = "countdown",
                sequence = sequence,
            ),
        )
    }
    return if (applied) platformNotification else compatBuilder.build()
}

fun placeholderNotification(context: Context): android.app.Notification =
    NotificationCompat.Builder(context, Channels.COUNTDOWN)
        .setSmallIcon(R.drawable.ic_stat_class)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText("正在准备倒计时")
        .setOngoing(true)
        .setSilent(true)
        .setOnlyAlertOnce(true)
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .setContentIntent(openAppIntent(context))
        .build()

fun islandCancelContent(orderId: String, sequence: Int): IslandContent =
    IslandContent(ticker = "", aodTitle = "", title = "", content = "", orderId = orderId, sequence = sequence, cancel = true)
