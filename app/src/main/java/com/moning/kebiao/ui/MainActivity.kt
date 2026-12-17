package com.moning.kebiao.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.notify.Channels
import com.moning.kebiao.notify.CountdownService
import com.moning.kebiao.ui.theme.KeBiaoTheme
import com.moning.kebiao.widget.TimetableWidget

class MainActivity : ComponentActivity() {
    private val askNotification = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) SettingsStore.current
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Channels.ensure(this)
        requestNotificationIfNeeded()
        setContent {
            KeBiaoTheme {
                AppNav()
            }
        }
    }

    private fun requestNotificationIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) runCatching { askNotification.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    /** 回到前台就顺手刷新桌面小部件，免得看到的是进程上次退出时的旧内容 */
    override fun onStart() {
        super.onStart()
        TimetableWidget.refreshAsync(this)
        // 顺带对一次倒计时：进程本来就活着的时候（划掉后台后被系统按 START_STICKY 拉起来、
        // 或应用升级把常驻通知抹掉）Application.onCreate 不会再跑一遍，
        // 用户"打开课表看一眼"于是成了唯一一次立刻纠正的机会。
        CountdownService.sync(this)
    }
}
