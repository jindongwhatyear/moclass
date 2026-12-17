package com.moning.kebiao.notify

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log

/**
 * 各家 ROM 的「自启动 / 后台管理」入口。
 *
 * ⚠️ 这些 activity 名是各厂商历史版本里常见的写法，**改版就会失效**，而且厂商不会通知第三方。
 * 所以每家都给了多个候选、逐个试，全失败就退回应用详情页；界面上也明确写了"跳不到就说明
 * 这台机器没收录，仍需手动去系统设置里找"，不假装万能。
 *
 * 只有**小米那两条是在真机上验过的**（澎湃 4 / Android 17，2026-09-25：自启动页和
 * `com.miui.powercenter.PowerMainActivity` 都能起，老 MIUI 的
 * `com.miui.powerkeeper.ui.HiddenAppsConfigActivity` 已被删）。其余厂商手上没有机器，
 * 是按公开资料写的候选，**未经验证** —— 失效时行为是退回应用详情页，不会崩、不会静默失败。
 *
 * 标准 Android（Pixel / AOSP）没有这类页面，[detect] 返回 null，此时只有 AOSP 那几个开关有效。
 */
data class VendorPage(
    /** 给用户看的厂商名 */
    val label: String,
    /** 用于存在性探测和 Android 11+ 的包可见性 */
    val packages: List<String>,
    /** 「自启动管理」候选入口 */
    val autostart: List<ComponentName>,
    /** 「省电策略 / 后台限制」候选入口，厂商独有的第二道关卡 */
    val battery: List<ComponentName>,
) {
    /** 这台机器上真实装了哪些包 */
    fun installed(context: Context): Boolean = packages.any { context.pkgExists(it) }
}

/**
 * 包是否存在。Android 11+ 有包可见性限制，必须在 manifest 的 `<queries>` 里声明过才查得到，
 * 否则这里一律 false，厂商识别会整体退化成"没收录"。
 */
private fun Context.pkgExists(pkg: String): Boolean = runCatching {
    packageManager.getPackageInfo(pkg, 0)
    true
}.onFailure {
    // 包不存在是常态（本机不是那家 ROM），别刷日志刷到吵
    Log.d("VendorPages", "$pkg 不在本机")
}.getOrDefault(false)

object VendorPages {

    private fun cn(pkg: String, cls: String) = ComponentName(pkg, cls)

    val all: List<VendorPage> = listOf(
        VendorPage(
            label = "小米 / 澎湃",
            packages = listOf("com.miui.securitycenter", "com.miui.powerkeeper"),
            autostart = listOf(
                cn("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ),
            battery = listOf(
                // 澎湃 4 实测（2026-09-25）：这两个能起，老 MIUI 的 HiddenAppsConfigActivity 已不存在
                cn("com.miui.securitycenter", "com.miui.powercenter.PowerMainActivity"),
                cn("com.miui.securitycenter", "com.miui.powercenter.PowerSettings"),
                cn("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
            ),
        ),
        VendorPage(
            label = "华为 / EMUI",
            packages = listOf("com.huawei.systemmanager"),
            autostart = listOf(
                cn("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                cn("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.AppStartControlActivity"),
                cn("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
            ),
            battery = listOf(
                cn("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
                cn("com.huawei.systemmanager", "com.huawei.systemmanager.power.BatteryLeadActivity"),
            ),
        ),
        VendorPage(
            label = "荣耀 / MagicOS",
            packages = listOf("com.hihonor.systemmanager", "com.honor.systemmanager"),
            autostart = listOf(
                cn("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                cn("com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                cn("com.honor.systemmanager", "com.honor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ),
            battery = listOf(
                cn("com.hihonor.systemmanager", "com.hihonor.systemmanager.optimize.process.ProtectActivity"),
            ),
        ),
        VendorPage(
            label = "OPPO / 一加 / realme",
            packages = listOf("com.coloros.safecenter", "com.oplus.safecenter", "com.oppo.safe"),
            autostart = listOf(
                cn("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                cn("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
                cn("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
            ),
            battery = listOf(
                cn("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                cn("com.oplus.battery", "com.oplus.battery.PowerUsageSettings"),
            ),
        ),
        VendorPage(
            label = "vivo / iQOO",
            packages = listOf(
                "com.vivo.permissionmanager", "com.iqoo.secure", "com.vivo.safecenter",
                "com.iqoo.powersaving",
            ),
            autostart = listOf(
                // OriginOS 12 / Android 11（V2054A）实测能起
                cn("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                // 老 Funtouch OS 的布局，新机器上整个 phoneoptimize 包都没了，留作兜底
                cn("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                cn("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
            ),
            // 空列表是**故意的**。这台机器上 com.iqoo.powersaving 只有三个 UI activity，
            // 实测分别打开「耗电排行」和「充电设置」，都设不到本应用的后台策略；
            // 跳到一个不相干的页面比不跳更坏。让它走 [openBatteryList] 那个标准「电池优化」列表
            // （实测在 OriginOS 12 上打得开，就是给单个应用设「不优化」的地方）。
            battery = emptyList(),
        ),
        VendorPage(
            label = "三星 / One UI",
            packages = listOf("com.samsung.android.lool", "com.samsung.android.sm_cn"),
            autostart = listOf(
                // 三星没有"自启动"这一项，最接近的是设备维护里的启动/后台管理
                cn("com.samsung.android.lool", "com.samsung.android.sm.ui.appstartup.AppStartupActivity"),
            ),
            battery = listOf(
                cn("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
                cn("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
            ),
        ),
        VendorPage(
            label = "魅族 / Flyme",
            packages = listOf("com.meizu.safe"),
            autostart = listOf(
                cn("com.meizu.safe", "com.meizu.safe.security.SHOW_APPSEC"),
            ),
            battery = listOf(
                cn("com.meizu.safe", "com.meizu.safe.permission.PermissionMainActivity"),
            ),
        ),
    )

    /** 厂商关键字 → 表里的条目。品牌字符串各家写得乱七八糟，只能按包含匹配。 */
    private val keywords = listOf(
        "xiaomi" to "小米 / 澎湃",
        "redmi" to "小米 / 澎湃",
        "poco" to "小米 / 澎湃",
        "huawei" to "华为 / EMUI",
        "honor" to "荣耀 / MagicOS",
        "oppo" to "OPPO / 一加 / realme",
        "oneplus" to "OPPO / 一加 / realme",
        "realme" to "OPPO / 一加 / realme",
        "vivo" to "vivo / iQOO",
        "iqoo" to "vivo / iQOO",
        "samsung" to "三星 / One UI",
        "meizu" to "魅族 / Flyme",
    )

    /**
     * 这台机器是哪个厂商。先按包是否存在判定（最可靠，品牌字符串会说谎），
     * 再退回 [android.os.Build.MANUFACTURER] 关键字。
     */
    fun detect(context: Context): VendorPage? {
        val byPackage = all.firstOrNull { it.installed(context) }
        if (byPackage != null) return byPackage
        val brand = listOf(Build.BRAND, Build.MANUFACTURER).joinToString(" ").lowercase()
        val label = keywords.firstOrNull { brand.contains(it.first) }?.second ?: return null
        return all.firstOrNull { it.label == label }
    }

    /** 依次试候选入口，返回是否真的跳出去了 */
    private fun open(context: Context, candidates: List<ComponentName>): Boolean = candidates.any { name ->
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_MAIN).setComponent(name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        }.getOrDefault(false)
    }

    /** 自启动管理；本机没收录时返回 false，由调用方决定兜底 */
    fun openAutostart(context: Context): Boolean =
        detect(context)?.let { open(context, it.autostart) } ?: false

    /**
     * 省电策略 / 后台限制页。厂商页优先（能到"应用启动管理"这类 AOSP 没有的深度页面），
     * 认不出厂商、或该 ROM 的入口名已失效时，退到**标准的「电池优化」应用列表** ——
     * 那里就是给单个应用设「不优化 / 无限制」的地方，实测在 OriginOS 12 上可用；
     * 再不行才退回应用详情页。
     */
    fun openVendorBattery(context: Context): Boolean {
        if (detect(context)?.let { open(context, it.battery) } == true) return true
        return openBatteryList(context)
    }

    /** 标准 Android 的「电池优化」应用列表（不是单个应用的授权弹窗，那个在 SystemAccess 里） */
    fun openBatteryList(context: Context): Boolean = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)
}
