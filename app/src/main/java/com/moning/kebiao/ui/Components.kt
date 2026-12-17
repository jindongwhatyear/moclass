package com.moning.kebiao.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SectionCard(
    title: String,
    desc: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        // ── 卡片标题条 ──────────────────────────────────────────────────
        // 为什么单独做一条带底色的标题条：以前标题是 16sp 半粗黑、选项是 15sp 常规黑，
        // 两者字号/颜色几乎一样，看不出「上课提醒」是分组、而「课前提醒」是选项。
        // 现在标题 = 主色小标题 + 淡色底 + 下方分隔线，一眼就能和选项分开。
        Column(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.07f))
                .padding(horizontal = 16.dp, vertical = 9.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            if (desc != null) {
                Text(
                    desc,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
        Column(Modifier.padding(vertical = 8.dp)) { content() }
    }
}

/**
 * 设置页的「一组一框」。
 *
 * 抄的是系统设置那张截图（2026-10-09 定的规矩）：
 *
 * - **一组一张卡**，卡与卡之间靠间距分开，不用分隔条；
 * - 框内**第一行是组标题**，标题与下面的设置项**同一个框、中间不做间隔**（只留一条极细分隔线）；
 * - 组标题靠**样式**和设置项区分：无图标、无箭头、灰色加粗小字；
 * - 卡片圆角 16dp（比普通内容卡大一号）。
 *
 * 与 [SectionCard] 的分工：`SectionCard` 是"带主色标题条的内容卡"，留给导入页、体检报告这类
 * 非设置页面；设置类页面一律用这个，视觉上才像系统设置。
 */
@Composable
fun SettingsGroup(
    /** 组标题（一级菜单）。空串表示这张卡不带标题 */
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 5.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        if (title.isNotEmpty()) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
            )
        }
        Column(content = content)
    }
}

/** 组内两行之间的分隔线：缩进到文字起点（系统设置里带图标的行就是这样） */
@Composable
fun GroupLine() = SectionLine(ROW_DIVIDER_INDENT)

/**
 * 二级页面的标题栏。
 *
 * 页面标题用**加粗的 titleLarge + 一条分隔线**，和页面里的分组标题（[SectionCard] 的标题条）、
 * 选项行拉开层次；否则标题和第一张卡片的标题长得一样，用户分不清哪层是哪层。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth()) {
        TopAppBar(
            title = {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            },
            actions = actions,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/**
 * 行与行之间的分隔线。
 *
 * [indent] 用来把线缩进到"文字起点"：系统设置里带图标的行，分隔线是从文字左边开始的，
 * 不是从卡片边缘。传了 [LeadingIcon] 的行，下一行前面就该配 `SectionLine(ROW_DIVIDER_INDENT)`。
 */
@Composable
fun SectionLine(indent: Dp = 0.dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = indent)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    )
}

/** 带图标的行，分隔线要缩进的距离：左内边距 16 + 图标 40 + 图标与文字的间距 16。 */
val ROW_DIVIDER_INDENT = 72.dp

/**
 * 设置行左侧的图标：**实色圆角方块 + 白图标**（40dp / 圆角 11dp），照系统设置那张截图。
 *
 * 颜色建议直接取课程调色板（`colorAt(index)`），这样设置页和课表是同一套色；
 * 同一张卡里各行的颜色可以不同（截图里就是蓝/绿/紫/红混着）。
 *
 * 只有**能点的行**和**开关行**才配图标；纯数值行、纯说明行不配 —— 见 §1.2 定的规矩。
 */
@Composable
fun LeadingIcon(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary) {
    Box(
        Modifier
            .size(40.dp)
            .background(tint, RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** 可点行右侧的箭头，表示"点进去还有内容"。 */
val NavChevron: @Composable () -> Unit = {
    Icon(
        Icons.AutoMirrored.Filled.ArrowForward,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.outline,
        modifier = Modifier.size(19.dp),
    )
}

/**
 * 一行设置。
 *
 * 这里把三种行从外观上彻底分开 —— 之前它们长得一模一样，用户根本分不清哪个能点：
 *
 * | 类型 | 判据 | 长什么样 |
 * |---|---|---|
 * | 能点 | 传了 `onClick` 且 `enabled` | 主色标题 + 右侧箭头（[NavChevron]）或开关，按下有水波 |
 * | 只读状态 | 传了 [value]、没传 `onClick` | 主色标题 + **右侧灰色值**，没有箭头、没有水波 |
 * | 纯说明 | 既没 `onClick` 也没 [value] | 标题就是灰的，一眼看出是段说明而不是选项 |
 * | 不可用 | `enabled = false` | 整行 38% 透明，控件禁用，点了也没反应 |
 */
@Composable
fun SettingRow(
    label: String,
    hint: String? = null,
    leading: (@Composable () -> Unit)? = null,
    /** 右侧只读值。传了它就是"状态行"，不是按钮。 */
    value: String? = null,
    valueColor: Color? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val onTap = if (enabled) onClick else null
    val labelColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        // 能点的行、以及带只读值的状态行，标题用正常亮度
        onTap != null || value != null -> MaterialTheme.colorScheme.onSurface
        // 剩下的都是"说明"，标题本身就调暗，和上面的选项分家
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp), color = labelColor)
            if (hint != null) {
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                    },
                )
            }
        }
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                color = valueColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 168.dp),
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/**
 * 只读状态行：标题在左、灰色值在右，**没有箭头也没有水波**。
 * 和 [SettingRow] 里能点的行放在一起时，用户一眼就能看出这行只是"显示状态"。
 */
@Composable
fun InfoRow(
    label: String,
    value: String,
    valueColor: Color? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    SettingRow(label = label, leading = leading, value = value, valueColor = valueColor)
}

/**
 * 权限行：**已授权的画成只读状态行，未授权的才画成可点按钮**。
 *
 * 这是设置页"像系统设置"的核心一条 —— 系统设置里"已开启"的那一行就是一行字，没有箭头、点不动；
 * 只有还差一步的才给箭头。全画成可点的话，用户点进已授权的行只会跳到一个无事可做的页面，
 * 也分不清自己到底还缺哪几项。
 */
@Composable
fun PermissionRow(
    label: String,
    granted: Boolean,
    grantedText: String,
    deniedHint: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    if (granted) {
        InfoRow(
            label = label,
            value = grantedText,
            leading = { LeadingIcon(icon, MaterialTheme.colorScheme.secondary) },
        )
    } else {
        SettingRow(
            label = label,
            hint = deniedHint,
            leading = { LeadingIcon(icon, MaterialTheme.colorScheme.error) },
            value = "去设置",
            valueColor = MaterialTheme.colorScheme.tertiary,
            trailing = NavChevron,
            onClick = onClick,
        )
    }
}

/**
 * 开关行。整行都可点（点行等于拨开关），和系统设置一致。
 *
 * [enabled] = false 时整行变灰、开关也点不动 —— 用在"功能在当前系统上根本不可用"的场合，
 * 而不是用在"需要用户去授权"的场合（那种要给箭头，引导他去授权）。
 */
@Composable
fun SwitchLine(
    label: String,
    hint: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    onChange: (Boolean) -> Unit,
) {
    SettingRow(
        label = label,
        hint = hint,
        leading = leading,
        enabled = enabled,
        onClick = { onChange(!checked) },
        trailing = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) },
    )
}

@Composable
fun Stepper(
    label: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    suffix: String = "",
    hint: String? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    SettingRow(
        label = label,
        hint = hint,
        leading = leading,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepperButton("－", enabled = value > range.first) { onValueChange((value - 1).coerceIn(range)) }
                Text(
                    "$value$suffix",
                    modifier = Modifier.width(52.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
                StepperButton("＋", enabled = value < range.last) { onValueChange((value + 1).coerceIn(range)) }
            }
        },
    )
}

@Composable
private fun StepperButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(9.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 15.sp,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
        )
    }
}

/**
 * 数值行：**既能直接输入，也保留加减按钮**。
 *
 * 用 [Stepper] 时改个大数值要点很多次加号（比如把提前量从 10 调到 120），
 * 直接输入更快；但也有人喜欢点两下微调，所以两者都留着。
 *
 * 外观刻意和 [Stepper] 对齐：数字只是排在两个按钮中间的一段居中文本，
 * 不额外画输入框——画了框会无谓地占掉横向空间，把左侧说明挤成好几行，
 * 而且看起来比加减按钮还"重"。只有聚焦时才浮出一层浅底表示可编辑。
 *
 * 取值：解析出的数字落在 [range] 内就立即写回；越界或输空时先留在本地，
 * 等失焦/回车由 commit() 夹到边界或回退，避免把半截输入当有效值存下来。
 */
@Composable
fun NumericInputRow(
    label: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    suffix: String = "",
    hint: String? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    var text by remember { mutableStateOf(value.toString()) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    // 外部值变化时同步（例如切了另一门课）
    LaunchedEffect(value) {
        if (text.toIntOrNull() != value) text = value.toString()
    }

    /**
     * 把输入收敛成合法值：
     * - 空 -> 回退到当前值（不留下空状态）
     * - 超出区间 -> 夹到边界（比静默忽略更容易理解）
     */
    fun commit() {
        val v = text.toIntOrNull()
        val fixed = when {
            v == null -> value
            v < range.first -> range.first
            v > range.last -> range.last
            else -> v
        }
        text = fixed.toString()
        if (fixed != value) onValueChange(fixed)
    }

    SettingRow(
        label = label,
        hint = hint,
        leading = leading,
        enabled = enabled,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepperButton("－", enabled = enabled && value > range.first) {
                    onValueChange((value - 1).coerceIn(range))
                }
                // 数字直接摆在两个按钮中间，和 [Stepper] 长得一样（不画框，
                // 画框会白白占掉横向空间，把左边的说明挤成好几行）；
                // 只有正在输入时才浮出一层浅底提示"这里能改"。
                Box(
                    modifier = Modifier
                        .width(52.dp)
                        .height(34.dp)
                        .background(
                            color = if (focused) {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            } else {
                                Color.Transparent
                            },
                            shape = RoundedCornerShape(9.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(3)
                            text = digits
                            // 落进合法区间就先写回去，避免"输完直接退出页面"丢值；
                            // 越界/空的中间态留给 commit() 收尾
                            digits.toIntOrNull()?.let { if (it in range) onValueChange(it) }
                        },
                        singleLine = true,
                        enabled = enabled,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { commit(); focusManager.clearFocus() },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged {
                                focused = it.isFocused
                                if (!it.isFocused) commit()
                            },
                    )
                }
                if (suffix.isNotBlank()) {
                    Spacer(Modifier.width(2.dp))
                    Text(suffix, style = MaterialTheme.typography.labelMedium)
                }
                StepperButton("＋", enabled = enabled && value < range.last) {
                    onValueChange((value + 1).coerceIn(range))
                }
            }
        },
    )
}

val WeekDayNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

@Composable
fun ChipRow(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEachIndexed { index, label ->
            FilterChip(
                selected = index == selected,
                onClick = { onSelect(index) },
                label = { Text(label, fontSize = 13.sp) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.width(66.dp),
            )
        }
    }
}

@Composable
fun ColorPicker(selected: Int, onSelect: (Int) -> Unit, palette: List<Color>) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        palette.forEachIndexed { index, color ->
            Box(
                Modifier
                    .size(26.dp)
                    .background(color, CircleShape)
                    .border(
                        width = if (index == selected) 2.5.dp else 0.dp,
                        color = MaterialTheme.colorScheme.onSurface,
                        shape = CircleShape,
                    )
                    .clickable { onSelect(index) },
            )
        }
    }
}
