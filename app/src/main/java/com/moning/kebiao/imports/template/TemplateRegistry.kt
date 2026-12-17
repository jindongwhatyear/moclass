package com.moning.kebiao.imports.template

import com.moning.kebiao.imports.ImportedTimetable

/**
 * 模板仓库：内置模板 + 用户自建模板的合并视图。
 *
 * 用户模板的持久化由上层（`TemplateStore`）负责，这里只做内存管理，便于单测与复用。
 *
 * 2026-10-08 起 [BuiltinTemplates.all] 是空的 —— App 不预置任何学校，
 * 但"内置 / 用户"这两层仍然保留：将来真要随包发模板，放回 `BuiltinTemplates.all` 即可，
 * 上层（`TemplateStore`、模板列表页、导入页）都不用改。
 */
class TemplateRegistry(
    builtin: List<ImportTemplate> = BuiltinTemplates.all,
) {
    private val builtinById = builtin.associateBy { it.id }
    private val user = LinkedHashMap<String, ImportTemplate>()

    /** 全部模板：内置在前，用户模板在后 */
    fun all(): List<ImportTemplate> = builtinById.values.toList() + user.values

    fun byId(id: String): ImportTemplate? = builtinById[id] ?: user[id]

    fun isBuiltin(id: String): Boolean = builtinById.containsKey(id)

    /** 新增/覆盖用户模板；不允许覆盖内置模板（要改请复制成新 id） */
    fun putUser(template: ImportTemplate) {
        require(!builtinById.containsKey(template.id)) { "内置模板不可被覆盖，请使用新的 id" }
        user[template.id] = template
    }

    fun removeUser(id: String): Boolean = user.remove(id) != null

    fun userTemplates(): List<ImportTemplate> = user.values.toList()

    /** 载入持久化的用户模板（启动时调用） */
    fun loadUser(templates: List<ImportTemplate>) {
        user.clear()
        for (t in templates) if (!builtinById.containsKey(t.id)) user[t.id] = t
    }

    /**
     * 按模板依次尝试解析，返回第一个成功的结果。
     * 用于"用户没选模板，让 App 自己认"的场景。
     */
    fun autoDetect(
        fileName: String,
        bytes: ByteArray,
        parse: (ByteArray, ImportTemplate) -> ImportedTimetable =
            { b, t -> TemplateParser.parse(fileName, b, t) },
    ): Pair<ImportTemplate, ImportedTimetable>? {
        for (t in all()) {
            val r = runCatching { parse(bytes, t) }.getOrNull()
            if (r != null && r.courses.isNotEmpty()) return t to r
        }
        return null
    }
}
