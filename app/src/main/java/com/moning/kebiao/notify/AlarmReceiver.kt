package com.moning.kebiao.notify

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import androidx.core.content.getSystemService
import com.moning.kebiao.data.AppSettings
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.data.model.ScheduledClass
import com.moning.kebiao.schedule.formatClock
import com.moning.kebiao.schedule.parseDate
import com.moning.kebiao.ui.AlertActivity
import com.moning.kebiao.widget.TimetableWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

class AlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_FIRE = "com.moning.kebiao.action.ALARM_FIRE"
        private const val TAG = "KeBiaoAlarm"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val kind = runCatching { AlarmKind.valueOf(intent.getStringExtra("kind") ?: "") }.getOrNull() ?: return
        val app = context.applicationContext
        // 记一笔"闹钟真的响过"：自检页靠它判断"排期该响却没响"（= 被系统清理过）
        ReminderScheduler.noteAlarmFired(app)
        // 开机未解锁（Direct Boot）：数据库读不了，只能用闹钟自带的信息发提醒
        val unlocked = UserState.isUnlocked(app)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                if (unlocked) {
                    handle(app, kind, intent)
                    // 上下课就是小部件该换内容的时间点，顺带刷一次
                    runCatching { TimetableWidget.refresh(app) }
                } else {
                    handleBeforeUnlock(app, kind, intent)
                }
            } catch (e: Exception) {
                Log.e(TAG, "处理提醒失败", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    /**
     * Direct Boot（开机到首次解锁之间）的提醒。
     *
     * 这时 Room / DataStore 都读不到，所以：
     * - 只用闹钟 extras 里带的课程快照拼通知，**不再复核"这门课还在不在"**；
     * - 设置项也用默认值（CE 盘里的用户设置同样读不到）；
     * - 窗口类/下课播报需要读数据库，直接跳过（记住日志，解锁后会重排）。
     */
    private fun handleBeforeUnlock(context: Context, kind: AlarmKind, intent: Intent) {
        // 未解锁时课表读不出来（算不出免打扰区间），但"上一次是我们开的"这件事记在 DE 盘的
        // 记号里，而记号 `日期-起-止` 本身带着结束时间 —— 足够判断这一节是不是已经下课了。
        // 免打扰的"关"恰好只需要记号，不需要数据库，所以这里能补上。
        runCatching { ClassDnd.releaseIfExpired(context, LocalDateTime.now(), kind.name) }
            .onFailure { Log.w(TAG, "未解锁时补发免打扰关失败: ${it.message}") }

        if (kind != AlarmKind.BEFORE_CLASS) {
            Log.i(TAG, "未解锁，跳过 $kind（该提醒需要读数据库，解锁后会重排）")
            return
        }
        val clazz = scheduledFrom(intent.extras ?: return) ?: return
        val manager = context.notificationManager() ?: return
        Channels.ensure(context)
        val lead = intent.getIntExtra("lead", -1).takeIf { it >= 0 } ?: AppSettings().leadMinutes
        manager.notify(
            NOTIF_ID_REMINDER_START,
            beforeClassNotification(context, clazz, lead, AppSettings()),
        )
        if (screenOff(context)) launchFullScreen(context, clazz, lead)
    }

    private suspend fun handle(context: Context, kind: AlarmKind, intent: Intent) {
        // 每一条闹钟都是一次"顺便纠正免打扰"的机会，不只 DND_ON/DND_OFF：下课那条万一被系统
        // 吞了（实测过：进程被冻结时闹钟广播不投递），下一节的课前闹钟也能把静音解掉，
        // 不用干等 15 分钟看门狗。
        //
        // **必须放在最前面**：下面每个分支都会提前 return（假期模式、通知服务拿不到…）。
        // 早先它在假期判断之后 —— "课中打开假期模式"这类情况下，这节课就再也退不出免打扰了。
        // 外面包 runCatching 是因为对账要读数据库，读失败不能连累真正该响的提醒。
        runCatching {
            ClassDnd.reconcile(
                context,
                ReminderScheduler.dndSegmentsNow(context),
                LocalDateTime.now(),
                why = kind.name,
            )
        }.onFailure { Log.w(TAG, "对账免打扰失败: ${it.message}") }

        val settings = SettingsStore.current
        // 提醒总开关：关掉后闹钟链本来就会被撤销（ReminderScheduler 里做了），这里再兜一次 ——
        // 用户可能刚关掉，系统里还压着几条没执行的闹钟。
        if (!settings.reminderMasterEnabled) {
            Log.i(TAG, "提醒总开关关着，丢弃 $kind")
            return
        }
        // 假期模式兜底：排期时已经跳过这些日子了，这里防的是"闹钟登记之后才放假"
        // 以及用户改完设置就被系统清掉、没来得及重排的窗口期。
        if (settings.isHoliday(LocalDate.now())) {
            Log.i(TAG, "今天 $kind 落在假期模式里，不提醒")
            return
        }
        val manager = context.notificationManager() ?: return
        Channels.ensure(context)

        when (kind) {
            AlarmKind.WINDOW_OPEN, AlarmKind.WINDOW_CLOSE -> CountdownService.sync(context)

            // 免打扰的开关已经由上面那次对账处理完了 —— 它重新查课表决定，而不是盲信这条闹钟
            AlarmKind.DND_ON, AlarmKind.DND_OFF -> Unit

            AlarmKind.BEFORE_CLASS -> {
                val clazz = scheduledFrom(intent.extras ?: return) ?: return
                // 课程可能已被删除或改期，旧闹钟直接静默丢弃
                if (!stillScheduled(context, clazz)) return
                val lead = clazz.course.leadOrDefault(settings.leadMinutes)
                // 弹窗提醒关掉后：既不弹通知，也不拉全屏提醒（两者都算"弹窗"）
                if (settings.popupActive) {
                    manager.notify(NOTIF_ID_REMINDER_START, beforeClassNotification(context, clazz, lead, settings))
                    if (screenOff(context)) launchFullScreen(context, clazz, lead)
                }
                ReminderScheduler.reschedule(context)
            }

            AlarmKind.AFTER_CLASS -> {
                val finished = scheduledFrom(intent.extras ?: return) ?: return
                val engine = Repository(context).loadSnapshotNow()?.engine ?: return
                if (!stillScheduled(context, finished)) return
                val next = engine.classesOn(parseDate(finished.date))
                    .filter { it.startMinutes >= finished.endMinutes && it.course.id != finished.course.id }
                    .minByOrNull { it.startMinutes }
                if (settings.popupActive) {
                    manager.notify(NOTIF_ID_REMINDER_END, afterClassNotification(context, finished, next, settings))
                }
                ReminderScheduler.reschedule(context)
            }
        }
    }

    private suspend fun stillScheduled(context: Context, clazz: ScheduledClass): Boolean {
        val engine = Repository(context).loadSnapshotNow()?.engine ?: return false
        return engine.classesOn(parseDate(clazz.date)).any { it.course.id == clazz.course.id }
    }

    private fun screenOff(context: Context): Boolean {
        val interactive = context.getSystemService<PowerManager>()?.isInteractive ?: true
        if (!interactive) return true
        return runCatching { context.getSystemService<KeyguardManager>()?.isKeyguardLocked }.getOrNull() ?: false
    }

    private fun launchFullScreen(context: Context, clazz: ScheduledClass, lead: Int) {
        val payload = Bundle().apply {
            clazz.putInto(this)
            putInt(AlertActivity.EXTRA_LEAD, lead)
            putString(
                AlertActivity.EXTRA_TIME,
                "${formatClock(clazz.startMinutes)} - ${formatClock(clazz.endMinutes)}",
            )
        }
        val intent = Intent(context, AlertActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtras(payload)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "全屏提醒被系统拦截: ${it.message}") }
    }
}
