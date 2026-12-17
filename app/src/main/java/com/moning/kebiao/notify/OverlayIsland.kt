package com.moning.kebiao.notify

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.moning.kebiao.R
import com.moning.kebiao.schedule.Countdown
import com.moning.kebiao.schedule.CountdownKind
import kotlin.math.ceil
import kotlin.math.max

/** 自带悬浮岛要画的内容；[progress] 为 null 时不画圈（课前没有进度可言）。 */
data class OverlayIslandState(
    val status: String,
    val right: String,
    val progress: Float? = null,
)

fun Countdown.toOverlayIslandState(): OverlayIslandState {
    val status = when (kind) {
        CountdownKind.IN_CLASS -> "上课中"
        CountdownKind.BEFORE_CLASS -> "即将上课"
        CountdownKind.IDLE -> "空闲"
    }
    val progress = if (kind == CountdownKind.IN_CLASS) {
        val total = (elapsedMinutes + minutes).coerceAtLeast(1)
        elapsedMinutes.toFloat() / total
    } else {
        null
    }
    return OverlayIslandState(status = status, right = "${minutes}分", progress = progress)
}

/**
 * 自带"超级岛"：用悬浮窗（`TYPE_APPLICATION_OVERLAY`）在状态栏那一带自己画一个黑色胶囊，
 * 不依赖 LSPosed、也不依赖 HyperIsland，布局完全由我们说了算。
 *
 * 为什么要自带（2026-10-18 讨论）：官方 Live Updates 只有一个文字槽，HyperIsland 也只读
 * title + subText；想做"摄像头左=状态、右=倒计时+进度圈，还想加别的信息"就只能自己画。
 *
 * ⚠️ 它和真岛抢同一片像素，所以只在 [com.moning.kebiao.data.AppSettings.islandOverlay]
 * 被选中时启用；选中时通知侧走普通常驻通知（不发 promoted），两边不会打架。
 *
 * 线程：所有 WindowManager/View 操作都 post 到主线程，调用方（倒计时服务的心跳协程）随便调。
 */
class OverlayIsland(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private var view: PillView? = null
    private var failedAt = 0L

    fun canDraw(): Boolean = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    fun show(state: OverlayIslandState) {
        main.post {
            if (!canDraw()) {
                removeNow()
                return@post
            }
            // 刚失败过就别每 5 秒重试一次刷日志，隔一分钟再试
            if (view == null && System.currentTimeMillis() - failedAt < 60_000L) return@post
            val wm = context.getSystemService(WindowManager::class.java) ?: return@post
            val pill = view ?: create(wm) ?: return@post
            pill.state = state
        }
    }

    fun hide() {
        main.post { removeNow() }
    }

    private fun create(wm: WindowManager): PillView? {
        val pill = PillView(context).apply {
            alpha = 0f
            translationY = -dp(8f)
            setOnClickListener { openApp() }
            cameraGap = cameraGapDp()
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(6f).toInt()
            // 允许画进挖孔/状态栏那一条；不设的话窗口会被压到状态栏下面
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            title = "kebiao-island"
        }
        return runCatching {
            wm.addView(pill, params)
            pill.animate().alpha(1f).translationY(0f).setDuration(160).start()
            pill
        }.onFailure {
            failedAt = System.currentTimeMillis()
            Log.w(TAG, "悬浮岛添加失败：${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()?.also { view = it }
    }

    private fun removeNow() {
        val pill = view ?: return
        view = null
        runCatching {
            context.getSystemService(WindowManager::class.java)?.removeViewImmediate(pill)
        }
    }

    /** 中间留给摄像头的那段宽度（dp）：挖孔宽 + 两边各留 8dp，没有挖孔就按 56dp */
    private fun cameraGapDp(): Float {
        val widthPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val dm = context.getSystemService(android.hardware.display.DisplayManager::class.java)
            val cutout = dm?.getDisplay(Display.DEFAULT_DISPLAY)?.cutout
            cutout?.boundingRects?.maxOfOrNull { it.width() } ?: 0
        } else {
            0
        }
        val density = context.resources.displayMetrics.density
        return if (widthPx > 0) widthPx / density + 16f else 56f
    }

    private fun openApp() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { context.startActivity(intent) }
    }

    private fun dp(value: Float): Float = value * context.resources.displayMetrics.density

    private class PillView(context: Context) : View(context) {

        var state: OverlayIslandState? = null
            set(value) {
                field = value
                requestLayout()
                invalidate()
            }

        /** 中间给摄像头留白的宽度（dp） */
        var cameraGap: Float = 56f
            set(value) {
                field = value
                requestLayout()
                invalidate()
            }

        private val density = resources.displayMetrics.density
        private val scaled = resources.displayMetrics.scaledDensity
        private fun dp(v: Float) = v * density

        private val pillHeight = dp(40f)
        private val padH = dp(14f)
        private val iconSize = dp(18f)
        private val gapIcon = dp(7f)
        private val gapRing = dp(6f)
        private val ringSize = dp(15f)

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xF5000000.toInt()
        }
        private val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 14.5f * scaled
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        private val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 14.5f * scaled
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = dp(2.5f)
        }
        private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dp(2.5f)
            strokeCap = Paint.Cap.ROUND
        }
        private val icon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_app_icon)
        private val ringRect = RectF()
        private val pillRect = RectF()

        private fun leftWidthOf(s: OverlayIslandState): Float =
            iconSize + gapIcon + statusPaint.measureText(s.status)

        private fun rightWidthOf(s: OverlayIslandState): Float =
            rightPaint.measureText(s.right) + if (s.progress != null) gapRing + ringSize else 0f

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val s = state
            val half = if (s == null) {
                dp(60f)
            } else {
                cameraGap / 2f + padH + max(leftWidthOf(s), rightWidthOf(s))
            }
            setMeasuredDimension(ceil(half * 2f).toInt(), pillHeight.toInt())
        }

        override fun onDraw(canvas: Canvas) {
            val s = state ?: return
            val h = height.toFloat()
            val cy = h / 2f
            pillRect.set(0f, 0f, width.toFloat(), h)
            canvas.drawRoundRect(pillRect, cy, cy, bgPaint)

            val baseline = cy - (statusPaint.ascent() + statusPaint.descent()) / 2f
            val leftAnchor = width / 2f - cameraGap / 2f
            val rightAnchor = width / 2f + cameraGap / 2f

            val iconLeft = leftAnchor - leftWidthOf(s)
            icon?.let {
                it.setBounds(
                    iconLeft.toInt(),
                    (cy - iconSize / 2f).toInt(),
                    (iconLeft + iconSize).toInt(),
                    (cy + iconSize / 2f).toInt(),
                )
                it.draw(canvas)
            }
            canvas.drawText(s.status, iconLeft + iconSize + gapIcon, baseline, statusPaint)

            val rightText = s.right
            canvas.drawText(rightText, rightAnchor, baseline, rightPaint)
            val progress = s.progress
            if (progress != null) {
                val ringLeft = rightAnchor + rightPaint.measureText(rightText) + gapRing
                ringRect.set(ringLeft, cy - ringSize / 2f, ringLeft + ringSize, cy + ringSize / 2f)
                canvas.drawArc(ringRect, 0f, 360f, false, trackPaint)
                canvas.drawArc(ringRect, -90f, 360f * progress.coerceIn(0f, 1f), false, progressPaint)
            }
        }
    }

    private companion object {
        const val TAG = "KeBiaoIsland"
    }
}
