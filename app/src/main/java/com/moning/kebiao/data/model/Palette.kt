package com.moning.kebiao.data.model

import androidx.compose.ui.graphics.Color

/** 课程颜色调色板，下标即 [Course.colorIndex] */
val CoursePalette: List<Color> = listOf(
    Color(0xFF4C8DFF),
    Color(0xFF2FB57C),
    Color(0xFFFFA23E),
    Color(0xFFF2607C),
    Color(0xFF8E6BE6),
    Color(0xFF22B3C9),
    Color(0xFFE255A0),
    Color(0xFF7A8B12),
    Color(0xFF5C6BC0),
    Color(0xFFEF6C33),
    Color(0xFF00A3A3),
    Color(0xFF9C6BD6),
)

fun colorAt(index: Int): Color = CoursePalette[((index % CoursePalette.size) + CoursePalette.size) % CoursePalette.size]
