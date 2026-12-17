package com.moning.kebiao.notify

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.schedule.CountdownKind
import com.moning.kebiao.schedule.buildCountdown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 只在上课时段存活的倒计时服务：每 5 秒刷新常驻通知（含超级岛参数），
 * 当前窗口内没有课程了就自行停止，避免全天候占用前台服务。
 */
class CountdownService : Service() {
    companion object {
        private const val TICK_MS = 5_000L

        fun sync(context: Context) {
            // 课前、课中两个开关都关着（或总开关关着）就不必挂着前台服务
            if (!SettingsStore.current.focusActive) {
                stop(context)
                return
            }
            // 后台直接 startService 在 Android 8+ 会抛 IllegalStateException，统一走前台服务入口
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, CountdownService::class.java))
            }.onFailure {
                android.util.Log.w("CountdownService", "前台服务启动被限制: ${it.message}")
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CountdownService::class.java)) }
            NotificationManagerCompat.from(context).cancel(NOTIF_ID_COUNTDOWN)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var sequence = 0
    private val island by lazy { OverlayIsland(this) }

    // 亮屏时立刻重发一次倒计时通知：心跳用的是协程 delay(30s)，息屏后会被 doze 推迟，
    // 导致亮屏瞬间岛还是空的、要等下一个 tick。收到 SCREEN_ON 就马上 renderOnce 补一发。
    private var screenOnRegistered = false
    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_ON) {
                scope.launch { runCatching { renderOnce() }.onFailure { logRenderFailure(it) } }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 先立刻占位进入前台，避免 startForegroundService 5 秒内没调用 startForeground 被判死
        ServiceCompat.startForeground(
            this,
            NOTIF_ID_COUNTDOWN,
            placeholderNotification(this),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )
        // 首次渲染也要兜住：抛出去会连累整条心跳
        scope.launch { runCatching { renderOnce() }.onFailure { logRenderFailure(it) } }
        if (loop?.isActive != true) {
            loop = scope.launch {
                while (isActive) {
                    delay(TICK_MS)
                    // 真机 bug（2026-10-14）：状态栏停在「上课中 · 110分」，App 里却写着
                    // 「距上课还有 1949 分钟（明天）」—— 通知侧冻结在旧状态。
                    // 心跳协程抛一次异常就整体退出，而服务还在，那条通知就再没人纠正。
                    // 现在单次失败只跳过这一轮。
                    runCatching { renderOnce() }.onFailure { logRenderFailure(it) }
                }
            }
        }
        if (!screenOnRegistered) {
            ContextCompat.registerReceiver(
                this,
                screenOnReceiver,
                IntentFilter(Intent.ACTION_SCREEN_ON),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenOnRegistered = true
        }
        return START_STICKY
    }

    override fun onDestroy() {
        loop?.cancel()
        scope.cancel()
        // 悬浮窗挂在进程上，进程死了系统会收走；但主动销毁时也擦干净，别留下残影
        island.hide()
        if (screenOnRegistered) {
            runCatching { unregisterReceiver(screenOnReceiver) }
            screenOnRegistered = false
        }
        // 2026-10-14 修：以前这里只停协程，**不撤通知**。进程被杀/服务被系统回收时，
        // 那条"上课中 · 还有 N 分钟"会留在状态栏上，而且是旧数据 ——
        // 真机上出现过状态栏显示"上课中 · 110分"、App 里却写着"距上课还有 1949 分钟（明天）"。
        runCatching { NotificationManagerCompat.from(this).cancel(NOTIF_ID_COUNTDOWN) }
        super.onDestroy()
    }

    private suspend fun renderOnce() {
        val settings = SettingsStore.current
        // 假期模式：连常驻倒计时也不挂，否则放假期间状态栏还挂着「距下课」
        if (settings.isHoliday(LocalDate.now()) ||
            !settings.focusActive ||
            !NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            stop()
            return
        }
        val engine = Repository(this).loadSnapshotNow()?.engine
        if (engine == null) {
            stop()
            return
        }
        val countdown = buildCountdown(engine, LocalDateTime.now(), settings.countdownLeadMinutes)
        // 当前既不在上课中、下一节也超出显示窗口 —— 交还给 WINDOW_OPEN 闹钟
        if (countdown.kind == CountdownKind.IDLE) {
            stop()
            return
        }
        // 课前 / 课中各自的开关（课中还要求"上课 N 分钟后"才出现）
        val allowed = when (countdown.kind) {
            CountdownKind.BEFORE_CLASS -> settings.focusBeforeEnabled
            CountdownKind.IN_CLASS ->
                settings.focusDuringEnabled && countdown.elapsedMinutes >= settings.classFocusAfterMinutes
            CountdownKind.IDLE -> false
        }
        if (!allowed) {
            stop()
            return
        }
        sequence += 1
        // 自带悬浮岛（分支实验）：自己画一个胶囊，通知侧退化成普通常驻通知，两边不抢
        if (settings.islandOverlay) {
            island.show(countdown.toOverlayIslandState())
        } else {
            island.hide()
        }
        val notification = countdownNotification(this, countdown, sequence, settings)
        ServiceCompat.startForeground(
            this,
            NOTIF_ID_COUNTDOWN,
            notification,
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )
    }

    private fun logRenderFailure(e: Throwable) {
        android.util.Log.w("CountdownService", "刷新倒计时失败（跳过这一轮）: ${e.javaClass.simpleName}: ${e.message}")
    }

    private fun stop() {
        island.hide()
        NotificationManagerCompat.from(this).cancel(NOTIF_ID_COUNTDOWN)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 划掉最近任务：系统一般会按 START_STICKY 把本服务重启（真机实测 1.3 秒后常驻通知就回来了）。
        // 但这条重启并不保险 —— 澎湃的"清理加速"会把 started-service 记录一起抹掉，那时
        // 就再也没有任何东西把倒计时拉回来（闹钟要等到下一节课的窗口，看门狗是 15 分钟）。
        // 所以划掉这一动作本身额外挂一发 2 分钟的兜底自检。
        runCatching { ReminderWatchdog.scheduleSoon(this) }
        super.onTaskRemoved(rootIntent)
    }
}
