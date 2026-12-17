package com.moning.kebiao.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.moning.kebiao.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * 「系统事件」唤醒入口：开机、覆盖安装、改时间、换时区。
 *
 * 类名保留 `BootReceiver`，因为它仍然以开机为主；但改时间/换时区同样需要重排闹钟
 * （闹钟按 UTC 时刻存，换时区后本地时间会偏；用户的课表是"本地时间"语义）。
 *
 * ⚠️ 两条路径**必须分开**（踩过的坑）：
 * - [Intent.ACTION_LOCKED_BOOT_COMPLETED]：设备**还没解锁**，CE 盘（Room / DataStore /
 *   WorkManager 的库）全部不可用，碰一下就抛异常，Application.onCreate 也读不到课表。
 *   这条路径只能照 DE 盘里的排期重建闹钟，见 [ReminderScheduler.rearm]。
 * - 其余事件：都在解锁之后（BOOT_COMPLETED 是解锁后才投递的），走完整重排。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext

        if (intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            // 未解锁就能做到这里：DE 盘可读，够把"重发一次"挂上再按排期重建闹钟
            ClassDnd.requestResend(app)
            val rebuilt = runCatching { ReminderScheduler.rearm(app) }
                .onFailure { Log.w(TAG, "直启重建闹钟失败", it) }
                .getOrDefault(0)
            Log.i(TAG, "开机直启：按本地排期重建了 $rebuilt 个闹钟（未解锁，不读数据库）")
            return
        }

        // 解锁之后才走这条路。系统侧那条规则会被这些事件重置，所以让接下来的对账重发一次；
        // **不抹记号** —— 记号是"上次是我们开的"的唯一凭据，抹了就再也关不掉（见 ClassDnd.requestResend）
        ClassDnd.requestResend(app)

        SettingsStore.init(app)
        Channels.ensure(app)
        ReminderWatchdog.schedule(app)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                // fromSystemEvent：开机/覆盖安装本来就会清掉闹钟，别记成"被用户清理了"
                ReminderScheduler.reschedule(app, fromSystemEvent = true)
            } catch (e: Exception) {
                Log.e(TAG, "系统事件后重建提醒失败", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "KeBiaoBoot"
    }
}

object ReminderWatchdog {
    private const val UNIQUE = "kebiao-watchdog"
    private const val SOON = "kebiao-watchdog-soon"

    /**
     * 每 15 分钟自检一次：MIUI 清理后台导致闹钟丢失时能自愈。
     *
     * **必须是 KEEP**：这里每次打开应用都会被调到，而 UPDATE 是把周期任务撤掉重排 ——
     * 那 15 分钟的计时跟着清零。天天用课表的人于是永远等不到看门狗跑一次，
     * "划掉后台过一会自己起来"就只剩闹钟这一条路了（真机 jobscheduler 里
     * 这个任务的 generation 已经涨到 428，即被重排过 428 次）。
     */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<WatchdogWorker>(15, TimeUnit.MINUTES)
            .setInitialDelay(15, TimeUnit.MINUTES)
            .build()
        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }

    /**
     * 短延时的兜底自检：划掉最近任务时挂一发，两分钟后不管进程当时是被系统重启
     * 还是根本没起来，都强制对一次账。JobScheduler 的任务不受"划掉"影响（真机验证过）。
     */
    fun scheduleSoon(context: Context) {
        val request = OneTimeWorkRequestBuilder<WatchdogWorker>()
            .setInitialDelay(2, TimeUnit.MINUTES)
            .build()
        runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(
                SOON,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
