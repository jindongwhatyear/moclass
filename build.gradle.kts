plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

// 工作区目录含中文，Windows 下会把 forked JVM 的 classpath 编码搞坏（单元测试找不到类），
// 因此把所有构建产物输出到纯 ASCII 目录。
//
// 注意：buildDir 与工程目录**跨盘**时，KSP 会崩在
// `lateinit property cleanFilenames has not been initialized`（实测 D:/… + F:/课表 必现）。
// 换盘/换机器时用 KB_BUILD_DIR 覆盖，同盘即可，例如 KB_BUILD_DIR=F:/kb-build。
val buildRoot: String =
    System.getenv("KB_BUILD_DIR")
        ?: System.getenv("GRADLE_BUILD_DIR")
        ?: "D:/dev/kb-build"

subprojects {
    layout.buildDirectory.set(File("$buildRoot/${project.name}"))
}
