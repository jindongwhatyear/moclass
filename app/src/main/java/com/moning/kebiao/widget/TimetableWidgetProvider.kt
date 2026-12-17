package com.moning.kebiao.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import com.moning.kebiao.AppScope
import kotlinx.coroutines.launch

/**
 * 小部件的系统入口。
 *
 * 系统给的广播时限只有几秒，而读课表要碰 Room，所以一律 `goAsync()` +
 * 后台协程，读完再 `finish()`。
 */
class TimetableWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pending = goAsync()
        AppScope.io.launch {
            try {
                TimetableWidget.refresh(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }

    /** 第一个小部件被加到桌面 */
    override fun onEnabled(context: Context) {
        TimetableWidget.refreshAsync(context)
    }

    /** 用户拖动改变了大小时也要重画（隐藏的行会影响布局） */
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        TimetableWidget.refreshAsync(context)
    }
}
