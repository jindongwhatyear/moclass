package com.moning.kebiao.notify

import android.content.Context
import androidx.work.CoroutineWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

class WatchdogWorker(context: Context, params: androidx.work.WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // 未解锁时 CE 盘不可用，重排必然失败；直接当成功跳过，别让它重试刷屏
        if (!UserState.isUnlocked(applicationContext)) return Result.success()
        return try {
            ReminderScheduler.reschedule(applicationContext)
            // 重排只管闹钟；倒计时那条常驻通知也要跟着对一次账 ——
            // 它可能停在旧状态（服务被杀 / 心跳异常 / 进程被冻结过），
            // 而「通知和 App 里显示不一致」正是用户报的那个问题。
            runCatching { CountdownService.sync(applicationContext) }
            Result.success()
        } catch (e: Exception) {
            android.util.Log.w("WatchdogWorker", "重排失败", e)
            Result.retry()
        }
    }
}

/** 数据或设置变更后触发重排，合并 500ms 内的连续改动 */
object SchedulerInvalidation {
    private val _triggers = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val triggers: SharedFlow<Unit> = _triggers.asSharedFlow()

    fun signal() {
        _triggers.tryEmit(Unit)
    }

    fun observe(scope: CoroutineScope, action: suspend () -> Unit): Job = scope.launch {
        triggers.collect {
            delay(500)
            runCatching { action() }
        }
    }
}
