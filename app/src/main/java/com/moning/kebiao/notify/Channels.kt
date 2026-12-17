package com.moning.kebiao.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import com.moning.kebiao.R

object Channels {
    const val REMINDER = "reminder"
    const val COUNTDOWN = "countdown"

    /**
     * Android 16 实时通知（Live Updates）专用渠道。
     *
     * 单独开一个渠道而不是复用 [COUNTDOWN]，有两个原因：
     * 1. 旧渠道的重要性已经被用户按普通常驻通知调过，改重要性在部分机型上不生效；
     * 2. 用户可以独立关掉「实时通知」而不影响旧渠道，降级路径仍然完整。
     *
     * 澎湃 OS 3.0.300+ / Android 16+ 会把该渠道上「请求推广」的常驻通知映射到超级岛。
     */
    const val COUNTDOWN_LIVE = "countdown_live"

    /**
     * 「自带悬浮岛」模式下那条前台服务通知专用的渠道：能多低调就多低调。
     *
     * 为什么（2026-11-08 真机实测）：澎湃会把**常驻的前台服务通知自动摆到超级岛上**
     * （渲染方是 `miui.systemui.plugin` 的 `DynamicIslandWindow`，跟通知里有没有 focus
     * extra 无关）。自带悬浮岛自己就画在那一带，于是被系统岛整个盖住。
     * 关不掉系统的自动上岛，就把它降权到"看不见"：IMPORTANCE_MIN + 不再 ongoing。
     */
    const val COUNTDOWN_BG = "countdown_bg_v2"

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService<NotificationManager>() ?: return

        val reminder = NotificationChannel(
            REMINDER,
            context.getString(R.string.channel_reminder_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_reminder_desc)
            enableVibration(true)
            enableLights(false)
            setBypassDnd(false)
        }

        val countdown = NotificationChannel(
            COUNTDOWN,
            context.getString(R.string.channel_countdown_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_countdown_desc)
            setShowBadge(false)
            setSound(null, null)
        }

        // 实时通知渠道必须允许无声，否则每次刷新都会响一下；推广性由通知侧的
        // setRequestPromotedOngoing 声明，不依赖渠道重要性。
        val countdownLive = NotificationChannel(
            COUNTDOWN_LIVE,
            context.getString(R.string.channel_countdown_live_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_countdown_live_desc)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }

        manager.createNotificationChannel(reminder)
        manager.createNotificationChannel(countdown)
        manager.createNotificationChannel(countdownLive)
        manager.createNotificationChannel(
            NotificationChannel(
                COUNTDOWN_BG,
                context.getString(R.string.channel_countdown_name),
                // NONE = 对用户不可见。实测 MIN 也会被澎湃摆到超级岛上，只有彻底不显示
                // 才不给它上岛的机会（悬浮岛自己画在那一带）。前台服务本身不受影响。
                NotificationManager.IMPORTANCE_NONE,
            ).apply {
                description = context.getString(R.string.channel_countdown_desc)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }
}

/**
 * Android 16 实时通知（Live Updates）能力探测。
 *
 * 走的是 AOSP 公开 API（`Notification.Builder#setRequestPromotedOngoing` +
 * `POST_PROMOTED_NOTIFICATIONS`），**不是**小米焦点通知那种需要服务端白名单授权的通道。
 * 澎湃 OS 从 3.0.300 起把「请求推广的常驻通知」映射到超级岛，因此这条路不需要
 * `focus_notifs` 登记，也不需要向小米申请授权。
 */
object PromotedNotifications {
    /**
     * 当前设备是否具备「请求推广」的能力；仅 Android 16（API 36）以上才可能为 true。
     * 用反射而不是直接调用，是为了在 compileSdk 35 下也能编译（不产生 NewApi 报错）。
     */
    fun isAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val method: java.lang.reflect.Method = canPostMethod ?: return false
        return runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
                ?: return false
            method.invoke(manager) as? Boolean == true
        }.getOrDefault(false)
    }

    /**
     * 在**已构建好的** Notification 上声明「请求推广」（Live Updates / 实时通知）。
     *
     * ⚠️ 为什么不是调 Builder（实测结论，别再走弯路）：
     * - Android 17：`Notification.Builder#setRequestPromotedOngoing` 是**公开 API** → 反射可用
     * - Android 16 / 澎湃 OS3.0.305：该方法与 `Builder#setExtra` **都是 @hide**，
     *   `Class.getMethod` 直接抛 NoSuchMethodException
     *
     * 但系统真正读取的只是 notification extras 里的 **`android.requestPromotedOngoing`**，
     * 而 `Notification.extras` 是公开字段，所以 build() 之后取出来塞进去即可。
     * 参考实现（逸风工具箱 `com.yifeng.tools`）在 OS3 上就是这样拿到
     * `flags=…|PROMOTED_ONGOING` 并成岛的（其 `shortCriticalText=null`，只设了这一个 extra）。
     *
     * @param notification 已经 build() 出来的通知
     * @return true 表示已声明；false 时调用方回落到普通常驻通知
     */
    fun applyTo(notification: android.app.Notification): Boolean {
        if (Build.VERSION.SDK_INT < 36) {
            lastResult = "sdk=${Build.VERSION.SDK_INT}<36"
            return false
        }
        // 直接往 notification.extras 塞 extra —— 系统读的就是它。
        // （Android 17 上 setRequestPromotedOngoing 是公开 API，但写 extra 同样生效，
        //   所以两个版本走同一条路径，少一个分支。）
        return runCatching {
            val extras = notification.extras ?: android.os.Bundle()
            extras.putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
            notification.extras = extras
            lastResult = "ok(extra=${extras.getBoolean(EXTRA_REQUEST_PROMOTED_ONGOING)})"
            true
        }.onFailure {
            lastResult = "extra 写入失败: ${it::class.java.simpleName}: ${it.message}"
        }.getOrDefault(false)
    }

    /** 最近一次判断结果（诊断用） */
    @Volatile
    var lastResult: String = "未调用"
        private set

    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

    private val canPostMethod: java.lang.reflect.Method? by lazy {
        runCatching {
            android.app.NotificationManager::class.java
                .getMethod("canPostPromotedNotifications")
        }.getOrNull()
    }

    /**
     * 打开系统的「通知推广」设置页。推广权限由用户在系统里授予，
     * 应用无法自行开启，所以只提供跳转。
     */
    fun openSettings(context: Context) {
        val direct = Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS")
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallback = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(direct) }
            .recoverCatching { context.startActivity(fallback) }
    }
}

object NotificationAccess {
    fun areEnabled(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()
}

fun Context.notificationManager(): NotificationManager? = getSystemService()

const val NOTIF_ID_REMINDER_START = 2001
const val NOTIF_ID_REMINDER_END = 2002
const val NOTIF_ID_COUNTDOWN = 1001

/** 小米/澎湃系统才附加焦点通知参数，其它厂商保持普通通知 */
object DeviceProbe {
    val isXiaomi: Boolean by lazy {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val display = Build.DISPLAY.lowercase()
        manufacturer.contains("xiaomi") || manufacturer.contains("redmi") ||
            manufacturer.contains("poco") || display.contains("hyperos") || display.contains("miui")
    }
}

