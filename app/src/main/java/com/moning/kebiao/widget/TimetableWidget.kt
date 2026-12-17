package com.moning.kebiao.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.moning.kebiao.AppScope
import com.moning.kebiao.R
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.model.colorAt
import com.moning.kebiao.schedule.WidgetPreview
import com.moning.kebiao.schedule.buildWidgetPreview
import com.moning.kebiao.ui.MainActivity
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * 桌面小部件的渲染与刷新。
 *
 * 只做两件事：**读一次课表快照**（[refresh]）和**把快照塞进 RemoteViews**（[render]）。
 * "该显示哪节课"的判断全在 [buildWidgetPreview] 里，是纯函数，单独有单元测试。
 */
object TimetableWidget {

    fun component(context: Context): ComponentName =
        ComponentName(context, TimetableWidgetProvider::class.java)

    fun widgetIds(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(component(context))

    /**
     * 给不便挂起的地方用（广播、Activity 生命周期）：自己起协程，出错也不往外抛，
     * 小部件刷不出来不该连累提醒/界面。
     */
    fun refreshAsync(context: Context) {
        val app = context.applicationContext
        AppScope.io.launch { runCatching { refresh(app) } }
    }

    /** 读一次课表，把所有小部件实例都刷一遍 */
    suspend fun refresh(context: Context) {
        val ids = widgetIds(context)
        if (ids.isEmpty()) return
        val preview = runCatching {
            Repository(context).loadSnapshotNow()
                ?.let { buildWidgetPreview(it.engine, LocalDateTime.now()) }
        }.getOrNull() ?: WidgetPreview.placeholder("还没有课表")
            .copy(footerText = "点一下开始添加")

        val manager = AppWidgetManager.getInstance(context)
        ids.forEach { id -> manager.updateAppWidget(id, render(context, preview)) }
    }

    /** 把快照绑到布局上；没有的字段直接整行藏掉，不留空行 */
    fun render(context: Context, p: WidgetPreview): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_next_course)
        val accent = if (p.accentIndex >= 0) {
            colorAt(p.accentIndex).toArgb()
        } else {
            context.getColor(R.color.widget_accent_default)
        }

        views.setTextViewText(R.id.widget_day, p.dayLabel)
        views.setTextViewText(R.id.widget_week, p.weekLabel)
        views.setTextViewText(R.id.widget_title, p.title)
        views.setTextViewText(R.id.widget_time, p.timeText)
        views.setTextViewText(R.id.widget_location, p.locationText)
        views.setTextViewText(R.id.widget_footer, p.footerText)

        // 正在上课时把"现在"染成课程颜色，和课表里的色块对得上
        views.setTextColor(
            R.id.widget_day,
            if (p.inClass) accent else context.getColor(R.color.widget_dim),
        )
        views.setInt(R.id.widget_dot, "setColorFilter", accent)

        views.setViewVisibility(R.id.widget_time_row, if (p.hasTime) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_loc_row, if (p.hasLocation) View.VISIBLE else View.GONE)
        views.setViewVisibility(
            R.id.widget_footer_row,
            if (p.footerText.isNotBlank()) View.VISIBLE else View.GONE,
        )

        views.setOnClickPendingIntent(R.id.widget_root, openApp(context))
        return views
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
