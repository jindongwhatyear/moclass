import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.moning.kebiao"
    // Live Updates 的 setRequestPromotedOngoing 是 API 36 新增方法。
    // 本工程仍用 compileSdk 35 编译，该方法通过反射调用（见 PromotedNotifications），
    // 这样不必升级 AGP / 安装 platform 36 也能用上超级岛。
    compileSdk = 35

    defaultConfig {
        applicationId = "com.moning.kebiao"
        minSdk = 26
        targetSdk = 35
        versionCode = 53
        versionName = "1.9.25"
        resourceConfigurations += listOf("zh", "en")
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystoreProps.isNotEmpty()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        // 保留：调试期用 BuildConfig.DEBUG 区分 debug/release 行为，排查实时通知时很省事
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

ksp {
    // Room schema 必须与 buildDir 同根，否则 KSP 报 "this and base files have different roots"。
    // 默认沿用 $projectDir/schemas（与 buildDir 在同一个盘时的既有行为）；
    // 若用 KB_BUILD_DIR 把产物挪到别的盘，就把 schema 一起挪过去。
    val externalBuildRoot: String? = System.getenv("KB_BUILD_DIR") ?: System.getenv("GRADLE_BUILD_DIR")
    val schemaDir = if (externalBuildRoot != null) {
        val f = File(externalBuildRoot)
        if (f.isAbsolute) File(f, "$name/schemas") else File(projectDir, "$externalBuildRoot/$name/schemas")
    } else {
        File(projectDir, "schemas")
    }
    arg("room.schemaLocation", schemaDir.absolutePath)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
}
