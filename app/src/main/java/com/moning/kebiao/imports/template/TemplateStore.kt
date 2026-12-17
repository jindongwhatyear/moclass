package com.moning.kebiao.imports.template

import android.content.Context
import kotlinx.serialization.json.Json

/**
 * 用户自建模板的本地持久化。
 *
 * 存在独立的 SharedPreferences 文件里（没有敏感信息，不需要加密）。
 * 内置模板不落盘——它们编译在 [BuiltinTemplates] 里，升级 App 时会一起更新。
 */
class TemplateStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("kebiao_import_templates", Context.MODE_PRIVATE)

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 载入用户模板并装配成仓库 */
    fun registry(): TemplateRegistry {
        val reg = TemplateRegistry()
        reg.loadUser(readAll())
        return reg
    }

    fun readAll(): List<ImportTemplate> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(ImportTemplate.serializer()), raw)
        }.getOrElse { emptyList() }
    }

    fun writeAll(list: List<ImportTemplate>) {
        val raw = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ImportTemplate.serializer()), list)
        prefs.edit().putString(KEY, raw).apply()
    }

    /** 保存/覆盖一个用户模板（内置 id 会被拒绝） */
    fun save(template: ImportTemplate): Result<Unit> = runCatching {
        val reg = registry()
        reg.putUser(template)
        writeAll(reg.userTemplates())
    }

    fun delete(id: String) {
        writeAll(readAll().filterNot { it.id == id })
    }

    fun toJson(template: ImportTemplate): String =
        json.encodeToString(ImportTemplate.serializer(), template)

    fun fromJson(text: String): ImportTemplate =
        json.decodeFromString(ImportTemplate.serializer(), text)

    private companion object {
        const val KEY = "user_templates"
    }
}
