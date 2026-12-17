package com.moning.kebiao.notify

import android.content.Context
import android.os.UserManager
import androidx.core.content.getSystemService

/**
 * Direct Boot 判定。
 *
 * 首次解锁之前，**CE 盘（credential encrypted storage）没有挂载**：
 * Room、DataStore、默认的 SharedPreferences 全都读不了，访问会抛
 * `IllegalStateException: ... not available until after user is unlocked`。
 *
 * 开机直启的广播（LOCKED_BOOT_COMPLETED）恰恰发生在这个窗口里，
 * 所以每条"系统叫醒我们"的路径都要先过这一关。
 * 拿不到 UserManager 时按"已解锁"处理（旧设备/异常情况沿用老行为）。
 */
object UserState {
    fun isUnlocked(context: Context): Boolean = runCatching {
        context.getSystemService<UserManager>()?.isUserUnlocked ?: true
    }.getOrDefault(true)
}
