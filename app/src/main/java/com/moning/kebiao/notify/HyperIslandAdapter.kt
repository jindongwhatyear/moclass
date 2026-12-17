package com.moning.kebiao.notify

import android.content.Context
import android.content.pm.PackageManager

/**
 * 检测本机是否装了 HyperIsland（`io.github.hyperisland` LSPosed 模块）。
 *
 * 装了就走它的 `notification_island` 模板：SystemUI 里钩子把通知 title 摆到岛 A 区（摄像头左），
 * 把通知 subText 摆到岛 B 区（摄像头右）——左右两栏都是可写文字的。课表借此可以拿到"左状态、右倒计时"
 * 的排布；官方 Live Updates 那条 promoted 通道做不到（左栏只放图标，右栏挤所有文字）。
 *
 * 未装（或用户没在 HyperIsland 里给课表开拦截）时，`installed` 返回 true 但岛不会更新——用户需自行
 * 在 HyperIsland 应用里把课表加进作用域。未装时本对象返回 false，走原来的 promoted + 焦点参数双保险。
 *
 * 缓存进程生命周期内的结果：`getPackageInfo` 是 IPC，倒计时每 30s 刷新一次不宜反复查。
 */
object HyperIslandAdapter {
    private const val PKG = "io.github.hyperisland"

    @Volatile
    private var cached: Boolean? = null

    fun installed(context: Context): Boolean = cached ?: runCatching {
        context.packageManager.getPackageInfo(PKG, 0)
        true
    }.getOrElse {
        if (it is PackageManager.NameNotFoundException) false else false
    }.also { cached = it }
}
