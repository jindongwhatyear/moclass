package com.moning.kebiao.notify

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService

/** MIUI/澎湃会主动杀后台，这里集中处理各类「放行」入口 */
object SystemAccess {

    fun notificationsEnabled(context: Context): Boolean =
        NotificationAccess.areEnabled(context)

    fun exactAlarmsAllowed(context: Context): Boolean = ReminderScheduler.canExact(context)

    fun batteryIgnored(context: Context): Boolean {
        val power = context.getSystemService<PowerManager>() ?: return true
        return runCatching { power.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(true)
    }

    private fun launch(context: Context, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openNotificationSettings(context: Context) = launch(
        context,
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
    )

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        launch(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
        })
    }

    @Suppress("BatteryLife")
    fun requestIgnoreBattery(context: Context) = launch(
        context,
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        },
    )

    /**
     * 各家的「自启动管理」。认不出厂商、或该 ROM 的入口名没收录时，退到应用详情页 ——
     * 至少用户能自己找过去，不能跳了就算完。
     */
    fun openAutostart(context: Context) {
        if (!VendorPages.openAutostart(context)) openAppDetails(context)
    }

    /**
     * 厂商自己的省电策略 / 后台限制页。AOSP 的「忽略电池优化」管不到这一层，
     * 澎湃的「省电策略=无限制」、华为的「启动管理=手动管理」都在这里。
     */
    fun openVendorBattery(context: Context) {
        if (!VendorPages.openVendorBattery(context)) openAppDetails(context)
    }

    /** 本机识别到的厂商；null = 标准 Android，没有这类私有页面 */
    fun vendorLabel(context: Context): String? = VendorPages.detect(context)?.label

    fun openAppDetails(context: Context) = launch(
        context,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        },
    )

    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /** root 机器上可执行的加固命令，供用户自行复制到 adb shell 里跑 */
    fun hardeningCommands(): List<String> {
        val pkg = "com.moning.kebiao"
        return listOf(
            "adb shell dumpsys deviceidle whitelist +$pkg",
            "adb shell cmd appops set $pkg SCHEDULE_EXACT_ALARM allow",
            "adb shell cmd appops set $pkg WAKE_LOCK allow",
            "adb shell cmd appops set $pkg RUN_IN_BACKGROUND allow",
            "adb shell settings put global settings_enable_monitor_phantom_procs null",
        )
    }
}
