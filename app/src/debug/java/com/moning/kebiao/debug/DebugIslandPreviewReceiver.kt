package com.moning.kebiao.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.moning.kebiao.data.AppSettings
import com.moning.kebiao.data.model.Course
import com.moning.kebiao.data.model.ScheduledClass
import com.moning.kebiao.notify.Channels
import com.moning.kebiao.notify.NOTIF_ID_COUNTDOWN
import com.moning.kebiao.notify.NOTIF_ID_REMINDER_START
import com.moning.kebiao.notify.beforeClassNotification
import com.moning.kebiao.notify.countdownNotification
import com.moning.kebiao.schedule.Countdown
import com.moning.kebiao.schedule.CountdownKind
import java.time.LocalDate

/**
 * 仅 debug 变体：一条广播就能按「生产同款通知构造逻辑」发一条倒计时通知，
 * 用来在真机上验证 HyperIsland 是否把 title 摆到岛 A 区（左）、subText 摆到 B 区（右）。
 *
 * 之所以走这里而不是改数据库 / 改系统时间：今天可能根本没课，改 DB 或时钟副作用大、也不好还原。
 * 这个接收器和 [com.moning.kebiao.notify.countdownNotification] 用的是**同一条构造路径**
 * （合成一个 [Countdown] 丢进去），所以岛上看到的就是发版后的真实效果。
 *
 * 放在 src/debug 下，release 包不含此类、manifest 也不含该组件。
 *
 * 触发：
 *   adb shell am broadcast -n com.moning.kebiao.debug/.debug.DebugIslandPreviewReceiver \
 *     -a com.moning.kebiao.debug.PREVIEW_ISLAND --es kind in --ei minutes 29
 */
class DebugIslandPreviewReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Channels.ensure(context)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return

        val kind = when (intent.getStringExtra("kind")) {
            "before" -> CountdownKind.BEFORE_CLASS
            else -> CountdownKind.IN_CLASS
        }
        val minutes = intent.getIntExtra("minutes", 29).coerceAtLeast(1)
        val name = intent.getStringExtra("name") ?: "数据结构"
        val loc = intent.getStringExtra("loc") ?: "教三 201"
        val settings = AppSettings(islandMode = "hyperisland")

        // 「课前」预览：直接构造一条课前提醒通知，验证它能否发出 + HyperIsland 怎么渲染
        if (intent.getStringExtra("kind") == "pre") {
            val course = Course(
                id = 999, semesterId = 1, name = name, teacher = "王老师",
                location = loc, dayOfWeek = 4, startUnit = 10, endUnit = 10,
            )
            val clazz = ScheduledClass(
                course = course, date = LocalDate.now().toString(), week = 6,
                dayOfWeek = 4, startUnit = 10, endUnit = 10,
                startMinutes = 1195, endMinutes = 1240,
            )
            NotificationManagerCompat.from(context)
                .notify(NOTIF_ID_REMINDER_START, beforeClassNotification(context, clazz, minutes, settings))
            return
        }

        val countdown = Countdown(
            kind = kind,
            minutes = minutes,
            lessonName = name,
            location = loc,
            detail = "",
            elapsedMinutes = if (kind == CountdownKind.IN_CLASS) minutes else 0,
        )
        // 预览强制走 HyperIsland 分支（真机上由设置里的「超级岛渲染方式」决定）
        val notification = countdownNotification(context, countdown, 1, settings)
        NotificationManagerCompat.from(context).notify(NOTIF_ID_COUNTDOWN, notification)
    }
}
