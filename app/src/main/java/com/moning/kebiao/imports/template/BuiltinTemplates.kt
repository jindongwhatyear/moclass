package com.moning.kebiao.imports.template

/**
 * 内置学校模板 —— **当前一个都没有**。
 *
 * 为什么清空（2026-10-08）：内置模板会把 App 和某一所学校绑在一起，
 * 而这些东西的正确形态是"用户/社区生成、可以互相分享的 JSON"：
 * 导入页里既能可视化调（`TemplateTuner`），也能一键导出带真实表格的说明交给 AI 写。
 * 所以 App 只提供**格式与工具**，不再预置任何学校。
 *
 * 历史内置模板已移除：App 只提供格式与工具，不再预置任何学校。
 *
 * [TemplateRegistry] 仍然区分"内置"与"用户模板"（[TemplateRegistry.isBuiltin] 等），
 * 只是现在内置集合是空的；将来若真要预置，把模板放回 [all] 即可。
 */
object BuiltinTemplates {

    /** 内置模板列表：目前为空 */
    val all: List<ImportTemplate> = emptyList()

    fun find(id: String): ImportTemplate? = all.firstOrNull { it.id == id }
}
