package com.moning.kebiao.notify.miui

import androidx.core.app.NotificationCompat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 小米「超级岛 / 焦点通知」参数构造器。
 *
 * 走的是本地通知 + extras["miui.focus.param"] 这条路（小米文档：应用进程存活时可按原生
 * 通知方式创建，在 extras 中写入 miui.focus.param）。是否真的成岛取决于该包名+签名是否
 * 拿到小米的焦点通知授权；未授权时系统会把它当普通通知展示，所以这里可以无条件附加。
 */
data class IslandContent(
    /** 状态栏 / 岛上的滚动文案 */
    val ticker: String,
    /** 息屏显示文案，小米限制很短 */
    val aodTitle: String,
    val title: String,
    val content: String,
    /** 与本次岛内容绑定的会话 id，更新与取消必须一致 */
    val orderId: String,
    val sequence: Int,
    val accentHex: String = "#4C8DFF",
    val cancel: Boolean = false,
) {
    fun toJson(protocol: Int): String {
        val param = buildJsonObject {
            // 设备通过 Settings.Global.notification_focus_protocol 声明它期望的协议版本
            put("protocol", protocol)
            put("business", "class")
            put("orderId", orderId)
            put("sequence", sequence)
            put("updatable", !cancel)
            put("cancel", cancel)
            // 焦点通知消失时间，单位分钟；岛内容默认 1 小时后回收
            put("timeout", 120)
            put("islandTimeout", 7200)
            put("ticker", ticker)
            put("aodTitle", aodTitle)
            put("baseInfo", buildJsonObject {
                put("title", title)
                put("content", content)
                put("colorTitle", accentHex)
                put("type", 2)
                put("bigPicUrl", "")
                put("blackBkgIconUrl", "")
                put("bigPicIconUrl", "")
            })
            put("param_island", buildJsonObject {
                put("islandProperty", 1)
                put("islandIcon", buildJsonObject {
                    put("package", "com.moning.kebiao")
                    // 与通知小图标保持一致，用应用插画
                    put("resource", "ic_stat_art")
                })
                put("bigIslandArea", buildJsonObject {
                    put("title", ticker)
                    put("content", content)
                    put("titleColor", accentHex)
                })
                put("smallIslandArea", buildJsonObject {
                    put("title", aodTitle)
                    put("content", title)
                    put("titleColor", accentHex)
                })
            })
        }
        val root = buildJsonObject { put("param_v2", param) }
        return root.toString()
    }
}

object FocusIsland {
    const val EXTRA_KEY = "miui.focus.param"

    /** 澎湃各版本声明的协议号不同，按设备自报的值走 */
    @Volatile
    private var cachedProtocol: Int? = null

    fun protocolVersion(context: android.content.Context): Int = cachedProtocol ?: runCatching {
        android.provider.Settings.Global.getInt(
            context.applicationContext.contentResolver,
            "notification_focus_protocol",
            3,
        )
    }.getOrDefault(3).also { cachedProtocol = it }

    fun attach(
        context: android.content.Context,
        builder: NotificationCompat.Builder,
        content: IslandContent?,
    ): NotificationCompat.Builder {
        if (content == null) return builder
        val json = content.toJson(protocolVersion(context))
        // 小米限制单条 param 不超过 3072 字节，超了直接放弃附加，保证通知本身不受影响
        if (json.toByteArray(Charsets.UTF_8).size > 3000) return builder
        builder.addExtras(
            android.os.Bundle().apply { putString(EXTRA_KEY, json) }
        )
        return builder
    }
}
