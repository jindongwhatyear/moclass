package com.moning.kebiao.data

import android.content.Context
import android.content.SharedPreferences
import com.moning.kebiao.data.model.Period
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

data class AppSettings(
    // ────────────────────────────────────────────────────────────────
    // 通知提醒的三层（2026-10-09 设置改造阶段 3）
    //
    // 总开关 → 弹窗提醒（带课前推送时间）→ 焦点通知（课前 / 课中各自开关 + 各自时间）。
    // 关掉上层，下层在界面上整块置灰且不可点。功能实现一行没重做，只是把"什么时候显示"
    // 这件事拆成了几个开关（见 docs/设置逻辑方案.md §3.7）。
    // ────────────────────────────────────────────────────────────────

    /** 提醒总开关：关掉后下面所有提醒都不生效（闹钟也不再排） */
    val reminderMasterEnabled: Boolean = true,
    /** 弹窗提醒：课前/课后那条通知，以及锁屏时的全屏提醒 */
    val popupEnabled: Boolean = true,
    /** 焦点通知 · 课前通知 */
    val focusBeforeEnabled: Boolean = true,
    /**
     * 焦点通知 · 课中通知：上课期间常驻显示"距下课还有多少时间"。
     *
     * 前身就是 `countdownEnabled`（状态栏倒计时），所以读取时以它为默认值 ——
     * 老用户升级后行为不变。
     */
    val focusDuringEnabled: Boolean = true,
    /** 课中通知在"上课后几分钟"才挂上去（0 = 一上课就显示） */
    val classFocusAfterMinutes: Int = 5,
    /** 上课前多少分钟提醒（弹窗提醒的推送时间） */
    val leadMinutes: Int = 20,
    /** 下课后播报今日下一节 */
    val notifyAfterClass: Boolean = true,
    /** 状态栏常驻倒计时 */
    val countdownEnabled: Boolean = true,
    /**
     * 超级岛渲染方式，三选一互斥：
     * - `off`：不用岛，倒计时/提醒就是普通常驻 / 横幅通知
     * - `native`：走系统官方实时通知（Android 16+ Live Updates / 小米焦点通知降级）
     * - `hyperisland`：交给 HyperIsland 渲染（左状态、右倒计时，带进度/按钮）；需本机装了 HyperIsland
     *
     * 关键：`hyperisland` 下**绝不发 promoted**，否则系统原生岛会和 HyperIsland 抢着显示。
     */
    val islandMode: String = "native",
    /** 距离上课多少分钟内才开始显示倒计时 */
    val countdownLeadMinutes: Int = 90,
    /** 周次手动校准（学校放假导致错位时用） */
    val weekAdjust: Int = 0,
    val vibrate: Boolean = true,
    /** 上课期间自动开启系统免打扰 */
    val dndEnabled: Boolean = false,
    /**
     * 课表每格高度（dp）。**0 = 按节数自动**。
     *
     * 为什么让用户能改：一天只有四节大课的学期，自动格高偏紧、课表下面会空一大片；
     * 调高之后格子更清楚，整张表也铺得满。建议值见 `GridMetrics.suggestedRowHeightDp`。
     */
    val rowHeightDp: Int = 0,
    /**
     * 假期模式：逗号分隔的 ISO 日期（`2026-10-01,2026-10-02`）。
     *
     * 存字符串而不是 `StringSet`，是为了和 `AlarmPlan` 一样能被设置页直接读改写，
     * 也方便以后跟着备份走。
     */
    val holidays: String = "",

    // ────────────────────────────────────────────────────────────────
    // 全局作息（2026-10-09 从「学期」提到这里：切换课表不许动作息）
    //
    // 以前这些字段挂在 Semester 上，于是"换一份课表"就会把节数、上下课时间一起换掉。
    // 现在它们是**全局的**：所有课表共用一套作息，`Repository` 在读学期时把这里的值
    // 覆盖到 Semester 的对应字段上，因此下游（周视图/调度/小部件）一行都不用改。
    // ────────────────────────────────────────────────────────────────

    /** 上午节数 */
    val morningCount: Int = 4,
    /** 下午节数 */
    val afternoonCount: Int = 4,
    /** 晚上节数 */
    val eveningCount: Int = 2,
    /** 每节课起止的 JSON（形状同 `SemesterEntity.periodsJson`）；空或坏数据按默认作息兜底 */
    val periodsJson: String = "",
    /** 默认课时时长（分钟）。配合课间，供「按上面的设置重排时间」使用 */
    val lessonMinutes: Int = 45,
    /** 有没有课间休息 */
    val hasBreak: Boolean = true,
    /** 课间休息分钟数（[hasBreak] 为 false 时忽略） */
    val breakMinutes: Int = 10,
    /**
     * 每周起始日：1 = 周一，7 = 周日。
     *
     * 只影响周视图的**排列顺序**，`第 N 周` 的算法不动（仍以开学那天所在周为第 1 周）。
     * 课表不含周末时强制按周一排（见 `effectiveWeekStartsOn`）。
     */
    val weekStartsOn: Int = 1,
    /**
     * 课表里是否显示"非本周的课"。
     *
     * 关掉后，那些"别的周才上"的课不再画成灰底占位 —— 看着干净，代价是看不出某格以后会有课。
     * 默认开着（老行为）。
     */
    val showOtherWeeks: Boolean = true,
    /**
     * 一次性迁移标记：作息是否已经从「学期」提到全局（2026-10-09，见 [ScheduleMigration]）。
     *
     * 放在这里而不是另开一个 prefs 键，是因为它本来就要跟设置一起被读写，
     * 而且单测里造数据方便。
     */
    val scheduleMigrated: Boolean = false,
) {
    /** 弹窗提醒此刻是否生效 */
    val popupActive: Boolean get() = reminderMasterEnabled && popupEnabled

    /** 焦点通知此刻是否有任何一部分要显示 */
    val focusActive: Boolean get() = reminderMasterEnabled && (focusBeforeEnabled || focusDuringEnabled)

    /** 超级岛：关闭 / 走系统原生 / 交给 HyperIsland / 自带悬浮岛（四选一互斥） */
    val islandOff: Boolean get() = islandMode == "off"
    val islandNative: Boolean get() = islandMode == "native"
    val islandHyperIsland: Boolean get() = islandMode == "hyperisland"

    /** 自带悬浮岛：本应用用悬浮窗自己画，不依赖 LSPosed / HyperIsland */
    val islandOverlay: Boolean get() = islandMode == "overlay"

    /** 总节数 = 上午 + 下午 + 晚上 */
    val totalUnits: Int get() = morningCount + afternoonCount + eveningCount

    /**
     * 解析后的每节时间。
     *
     * **条数必须和总节数严格相等**，否则整份退回默认作息。
     * 多一条也不能凑合：`resizePeriods` 是按"前 morning 个是上午、接着 afternoon 个是下午"
     * 来切片的，长度对不上就会切出错位的时段（真机上踩过：三条都停在 12:00）。
     */
    fun resolvedPeriods(): List<Period> {
        val parsed = decodePeriods(periodsJson)
        return if (totalUnits > 0 && parsed.size == totalUnits) {
            parsed
        } else {
            generateDefaultPeriods(morningCount, afternoonCount, eveningCount)
        }
    }

    /**
     * 实际生效的每周起始日。
     *
     * 不含周末的课表只能从周一排：一周只显示周一到周五，再从周日排起会多出一个孤零零的空列。
     */
    fun effectiveWeekStartsOn(weekendEnabled: Boolean): Int =
        if (weekendEnabled) weekStartsOn else 1

    /**
     * 这些日期里**不排任何提醒、免打扰也不生效**。
     *
     * 解析失败的片段直接丢掉：设置项是用户点出来的，不该有非法值；真出现脏数据时
     * 宁可当作没放假，也不能让整页设置读不出来（踩过一行坏 `periodsJson` 让 App 启动即崩）。
     */
    val holidayDates: Set<LocalDate>
        get() = holidays.split(',').mapNotNull { raw ->
            runCatching { LocalDate.parse(raw.trim()) }.getOrNull()
        }.toSet()

    fun isHoliday(date: LocalDate): Boolean = holidayDates.contains(date)
}

object SettingsStore {
    private const val FILE = "kebiao_settings"

    private lateinit var prefs: SharedPreferences
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        // 未解锁时 CE 盘不可用，getSharedPreferences 会抛异常。
        // 这时保持默认值即可，等解锁后再 init 一次（Application / 各页面都会调用）。
        val store = runCatching {
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        }.getOrNull() ?: return
        prefs = store
        _settings.value = AppSettings(
            reminderMasterEnabled = prefs.getBoolean("reminderMasterEnabled", true),
            popupEnabled = prefs.getBoolean("popupEnabled", true),
            focusBeforeEnabled = prefs.getBoolean("focusBeforeEnabled", true),
            // 老的 countdownEnabled 就是"课中常驻倒计时"，用它当默认值 → 升级后行为不变
            focusDuringEnabled = prefs.getBoolean(
                "focusDuringEnabled",
                prefs.getBoolean("countdownEnabled", true),
            ),
            classFocusAfterMinutes = prefs.getInt("classFocusAfterMinutes", 5),
            leadMinutes = prefs.getInt("leadMinutes", 20),
            notifyAfterClass = prefs.getBoolean("notifyAfterClass", true),
            countdownEnabled = prefs.getBoolean("countdownEnabled", true),
            // 迁移：老的 islandEnabled 布尔 → 新的 islandMode（true→native，false→off）
            islandMode = prefs.getString("islandMode", null)
                ?: if (prefs.getBoolean("islandEnabled", true)) "native" else "off",
            countdownLeadMinutes = prefs.getInt("countdownLeadMinutes", 90),
            weekAdjust = prefs.getInt("weekAdjust", 0),
            vibrate = prefs.getBoolean("vibrate", true),
            dndEnabled = prefs.getBoolean("dndEnabled", false),
            rowHeightDp = prefs.getInt("rowHeightDp", 0),
            holidays = prefs.getString("holidays", "").orEmpty(),
            morningCount = prefs.getInt("morningCount", 4),
            afternoonCount = prefs.getInt("afternoonCount", 4),
            eveningCount = prefs.getInt("eveningCount", 2),
            periodsJson = prefs.getString("periodsJson", "").orEmpty(),
            lessonMinutes = prefs.getInt("lessonMinutes", 45),
            hasBreak = prefs.getBoolean("hasBreak", true),
            breakMinutes = prefs.getInt("breakMinutes", 10),
            weekStartsOn = prefs.getInt("weekStartsOn", 1),
            showOtherWeeks = prefs.getBoolean("showOtherWeeks", true),
            scheduleMigrated = prefs.getBoolean("scheduleMigrated", false),
        )
    }

    val current: AppSettings get() = _settings.value

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        if (!::prefs.isInitialized) return
        prefs.edit()
            .putBoolean("reminderMasterEnabled", next.reminderMasterEnabled)
            .putBoolean("popupEnabled", next.popupEnabled)
            .putBoolean("focusBeforeEnabled", next.focusBeforeEnabled)
            .putBoolean("focusDuringEnabled", next.focusDuringEnabled)
            .putInt("classFocusAfterMinutes", next.classFocusAfterMinutes)
            .putInt("leadMinutes", next.leadMinutes)
            .putBoolean("notifyAfterClass", next.notifyAfterClass)
            .putBoolean("countdownEnabled", next.countdownEnabled)
            .putString("islandMode", next.islandMode)
            .putInt("countdownLeadMinutes", next.countdownLeadMinutes)
            .putInt("weekAdjust", next.weekAdjust)
            .putBoolean("vibrate", next.vibrate)
            .putBoolean("dndEnabled", next.dndEnabled)
            .putInt("rowHeightDp", next.rowHeightDp)
            .putString("holidays", next.holidays)
            .putInt("morningCount", next.morningCount)
            .putInt("afternoonCount", next.afternoonCount)
            .putInt("eveningCount", next.eveningCount)
            .putString("periodsJson", next.periodsJson)
            .putInt("lessonMinutes", next.lessonMinutes)
            .putBoolean("hasBreak", next.hasBreak)
            .putInt("breakMinutes", next.breakMinutes)
            .putInt("weekStartsOn", next.weekStartsOn)
            .putBoolean("showOtherWeeks", next.showOtherWeeks)
            .putBoolean("scheduleMigrated", next.scheduleMigrated)
            .apply()
    }
}
