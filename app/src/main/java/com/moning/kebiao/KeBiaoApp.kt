package com.moning.kebiao

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.ScheduleMigration
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.notify.Channels
import com.moning.kebiao.notify.ReminderScheduler
import com.moning.kebiao.notify.ReminderWatchdog
import com.moning.kebiao.notify.SchedulerInvalidation
import com.moning.kebiao.notify.UserState
import com.moning.kebiao.widget.TimetableWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object AppScope {
    val io: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}

class KeBiaoApp : Application(), Configuration.Provider {

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.ERROR)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Direct Boot（开机到首次解锁之间）读不到 CE 盘：Room / DataStore / WorkManager 的库都不可用。
        // 这时**什么都别做**——闹钟已经由 BootReceiver 用 DE 盘里的排期重建好了
        // （见 ReminderScheduler.rearm）；解锁后 BOOT_COMPLETED / 打开应用会走完整重排。
        if (!UserState.isUnlocked(this)) return

        SettingsStore.init(this)
        Channels.ensure(this)
        ReminderWatchdog.schedule(this)

        AppScope.io.launch {
            // 调度这条链上任何一步抛出来都会把进程带走，而用户看到的是"课表打不开/提醒全没了"，
            // 排查成本远高于这里少一次提醒。见 docs/上课自动免打扰.md 里 Android 11 崩溃那一节。
            runCatching {
                val repository = Repository(this@KeBiaoApp)
                repository.ensureSeeded()
                // 把「当前课表」上的作息提到全局设置（一次性）。必须排在所有"读学期"之前 ——
                // 读学期时全局作息会被叠加上去，反过来的话迁到的就是全局默认值。
                runCatching { ScheduleMigration.runOnce(this@KeBiaoApp, repository) }
                    .onFailure { Log.e(TAG, "作息迁移失败", it) }
                ReminderScheduler.reschedule(this@KeBiaoApp)
                TimetableWidget.refresh(this@KeBiaoApp)
            }.onFailure { Log.e(TAG, "启动重排失败", it) }
        }
        // 课表/设置一改就顺带把小部件刷了，用户不用等系统那 30 分钟的兜底周期
        SchedulerInvalidation.observe(AppScope.io) {
            runCatching {
                ReminderScheduler.reschedule(this)
                TimetableWidget.refresh(this)
            }.onFailure { Log.e(TAG, "改表后重排失败", it) }
        }
    }
    private companion object {
        const val TAG = "KeBiaoApp"
    }

}
