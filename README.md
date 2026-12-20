# MoClass

**本项目为纯AI项目，若有做得不好的地方还请各位大佬理解，这是大学生的第一个AI项目**

## 这是什么

<p align="center">
  <img src="docs/images/app-icon.png" width="128" alt="莫莫的表应用图标">
</p>

图标由Chat GPT绘制

<p align="center">
  <img src="docs/images/app-screenshot.jpg" width="320" alt="莫莫的表应用界面">
</p>

本人是一位大学生，平时课前看课程表的需求较高（因为跟本不记在哪上课）

市面上的课程表软件多数极为臃肿 **比如我一开始用的`超级课程表`** 非常的臃肿，体积大打开慢内置广告以及一堆用不上的功能等问题

`小爱同学`自带的课程表又有问题，它是一个类web的形式，导致临近教学楼的时候网络不好经常打不开，其他的功能挺好的

因此在大二学年的第一个学期（又正好赶上大AI时代）让Deep Seek帮我搓了一个离线小体积启动快功能简单的安卓端课表软件


当前最新版本 **v1.9.25（versionCode 53）**。 **想直接下载？见 [版本发布](https://github.com/jindongwhatyear/moclass/releases)。**


---

## 功能

这个课表软件能做什么呢， 它当然有最基础课程表的功能（这是废话）

- **课前提醒** 课前20分钟主动调用系统通知提醒你下节课在哪上，是什么课；在上课前十分钟在高版本安卓设备上可以进化为焦点通知，小米的hyper os可以借助[hyper island](https://github.com/1812z/HyperIsland) 实现上岛，优先级比音乐低。每个提醒的时间均可单独设置。

- **假期模式** 可以快速的设置假期，比如说你的课表安排到了国庆，但但是众所周知国庆是放假的，你又不想被上课的提醒打扰（还有一个其他的原因，下面会说），这个时候打开假期这个界面选择假期的日期，最多可以一次性把未来两周的假期提前选择好，这样到了假期的那天将不会有任何通知打扰你。

- **上课不许出音** 这个功能可以在你到上课的时间内自动开启免打扰和静音，下课自动解除，如果上面不设置假期的话，他会照常生效，在你假期快乐开黑的时候把你的声音全掐了。当然这套静音做的很绝，不仅仅是免打扰这么简单，他会把媒体音量静音，只要你不手动改回来，基本能杜绝意外的出音。当然我的印象中小爱课程表也有这个功能，但是要你手动去通知栏点击“上课免打扰”才生效，且并非100%触发这个提醒&静音并不是全局，仅仅免打扰。

- **超小体积** 在安卓17的hyper os4机器上安装仅占用20MB的存储空间（我觉得还是有点大了）；启动特别快，只要不是配置特别低的手机基本都能做到秒开，绝对干净无广告，对于现代的手机把它挂在后台跟没有一样。

- **会一直呆在你的手机后台** 它自带看门狗，理论上只要你的权限给够他就能在被你手动杀死之后自动拉起（但是只要你不手动打开它在后台是看不见的），这是为了实现他的一系列功能

- **自带模板** 这个算是一个劣势，主流的课程表软件基本支持直接登陆学校的教务系统直接导入，我们只能选择手动导入或者将内置的模板和从教务系统上的整个学期课表下载下来扔给AI然后输出软件能识别的形式导入。不过一个学期基本只用导入这一次，麻烦麻烦就过去了。


## 给使用者的话

- 这个软件从出发开始的目标就是满足作者个人的课程表需求，达到这个需求之后基本不会再选择继续更新，因此如有其他需求的话还请慎重考虑使用，若想融入其他功能欢迎随意在此基础上进行开发。

- 若使用的过程中遇到什么问题欢迎发送反馈到邮箱，不建议直接提issue(因为GitHub不常上)，[点此与我取得联系](mailto:chenchen11881@outlook.com) 这是我的outlook


## 构建

**涉及到构建应用和测试的部分均为AI编写**

本项目是 Kotlin + Jetpack Compose 的 Android 工程，使用项目自带的 Gradle Wrapper 构建，无需手动安装 Gradle。

### 环境要求

- **JDK 21**：请确保 `JAVA_HOME` 指向 JDK 21（Gradle / AGP 不接受过低或过高的 JDK）
- **Android SDK 35**：安装 Android 35（API 35）平台及对应 Build-Tools；可通过 Android Studio 的 SDK Manager 或 `sdkmanager` 安装
- 首次构建需要联网下载依赖（工程已配置阿里云、Google、Maven Central 仓库）

### 配置 Android SDK

任选一种方式：

1. 设置环境变量 `ANDROID_HOME`（或 `ANDROID_SDK_ROOT`）指向 Android SDK 根目录；
2. 在工程根目录创建 `local.properties`（该文件不入库）：

```properties
sdk.dir=C:/Users/你的用户名/AppData/Local/Android/Sdk
```

### 命令行构建

Linux / macOS：

```bash
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/Android/Sdk
# 可选：自定义构建输出目录
# export KB_BUILD_DIR=/path/to/kb-build

./gradlew :app:assembleDebug      # 调试包
./gradlew :app:assembleRelease    # 正式包
```

Windows（PowerShell）：

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-21"
$env:ANDROID_HOME = "C:\path\to\Android\Sdk"
# $env:KB_BUILD_DIR = "F:\kb-build"

.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:assembleRelease
```

也可以直接用 Android Studio 打开工程：确认 Gradle JDK 为 21、Android SDK 为 API 35，等待 Gradle 同步完成后，通过 **Build → Build App Bundle(s) / APK(s)** 构建 APK。

### 构建产物

工程通过根目录 `build.gradle.kts` 统一设置构建输出目录（默认 `D:/dev/kb-build`，可通过环境变量 `KB_BUILD_DIR` 或 `GRADLE_BUILD_DIR` 覆盖）：

- 调试包：`<构建目录>/app/outputs/apk/debug/app-debug.apk`（applicationId 带 `.debug` 后缀，可与正式包共存）
- 正式包：`<构建目录>/app/outputs/apk/release/app-release.apk`

> 提示：使用自定义构建目录时，Windows 下该目录需要与工程目录位于同一磁盘，否则 KSP 会报错；不设置时使用根 `build.gradle.kts` 里的默认路径。

### 版本号

版本号在 `app/build.gradle.kts` 的 `defaultConfig` 中维护：

- `versionName`：展示给用户的版本号，如 `1.9.25`
- `versionCode`：整数版本号，每次发版必须单调递增

### 签名配置

- **调试包**：自动使用本机 debug 证书签名，可直接安装。
- **正式包**：根目录没有 `keystore.properties` 时会回落到 debug 签名，方便直接 clone 构建；要发布正式签名包，请准备 keystore 并在根目录创建 `keystore.properties`：

```properties
storeFile=keystore/release.jks
storePassword=你的仓库密码
keyAlias=你的密钥别名
keyPassword=你的密钥密码
```

可用 `keytool` 生成密钥：

```bash
keytool -genkeypair -v -keystore keystore/release.jks -alias release -keyalg RSA -keysize 2048 -validity 10000
```

**不要提交** `local.properties`、`keystore.properties` 和 `keystore/` 到版本库（这些文件已在 `.gitignore` 中忽略）。

## 代码结构

```
.
├── app/
│   ├── build.gradle.kts                  应用模块构建脚本
│   ├── proguard-rules.pro                混淆规则
│   ├── schemas/                          Room 数据库结构快照
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/moning/kebiao/
│       │   │   ├── KeBiaoApp.kt          应用入口
│       │   │   ├── data/                 设置、仓库、迁移、备份、数据库与数据模型
│       │   │   ├── imports/              导入层：sheet/、xls/、xlsx/、html/、template/
│       │   │   ├── notify/               闹钟排期、通知、免打扰、保活自检、超级岛适配（含 miui/）
│       │   │   ├── schedule/             课表计算（当前课、下一节、周次、倒计时）
│       │   │   ├── ui/                   界面：week/、settings/、semester/、importer/、course/、theme/
│       │   │   └── widget/               桌面小部件
│       │   └── res/                      图标、布局、颜色、字符串等资源
│       └── debug/                        仅调试变体：悬浮岛预览广播及清单
├── gradle/                               Gradle Wrapper 与依赖版本目录
├── gradlew / gradlew.bat                 Gradle Wrapper 启动脚本
├── build.gradle.kts                      根构建脚本
├── settings.gradle.kts                   工程设置与仓库配置
├── gradle.properties                     Gradle / Android 构建参数
├── LICENSE
└── README.md
```


## 权限

应用申请的全部权限如下（均来自 `app/src/main/AndroidManifest.xml`）：

| 权限 | 权限代码 | 用途 |
|---|---|---|
| 通知 | `POST_NOTIFICATIONS` | 发送上课提醒、课前/课中通知 |
| 置顶通知 | `POST_PROMOTED_NOTIFICATIONS` | 实时通知（超级岛/焦点通知） |
| 振动 | `VIBRATE` | 提醒触发时振动 |
| 唤醒锁 | `WAKE_LOCK` | 提醒触发时保持唤醒，确保按时响铃/震动 |
| 开机广播 | `RECEIVE_BOOT_COMPLETED` | 重启后重建闹钟（闹钟不跨重启） |
| 精确闹钟 | `SCHEDULE_EXACT_ALARM` | 按设定时间准点触发提醒 |
| 使用精确闹钟 | `USE_EXACT_ALARM` | Android 13+ 精确闹钟权限，保证提醒准点 |
| 前台服务 | `FOREGROUND_SERVICE` | 上课时段保持状态栏倒计时服务运行 |
| 特殊用途前台服务 | `FOREGROUND_SERVICE_SPECIAL_USE` | 上课时段的状态栏倒计时 |
| 忽略电池优化 | `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 保活引导：不忽略电池优化时厂商可能冻结后台导致提醒丢失 |
| 勿扰模式访问 | `ACCESS_NOTIFICATION_POLICY` | 上课自动静音、下课恢复（免打扰） |
| 显示在其他应用上层 | `SYSTEM_ALERT_WINDOW` | 自带悬浮岛在状态栏区域绘制胶囊（需用户单独授权） |

此外，应用通过 `<queries>` 声明了小米、华为、荣耀、OPPO、vivo、三星、魅族等厂商的权限/省电设置页包名以及 `io.github.hyperisland`，用于跳转到系统保活设置页和检测 HyperIsland 是否安装，不额外申请权限。

App 不联网（除了拉起系统分享面板），不收集任何数据；课表与设置全部存在本机。

## 测试

当前仓库仅保留构建 APK 所需的源码，不包含 `app/src/test` 单元测试代码与测试样例文件，因此无法直接运行单元测试；如需测试，可在本地补充测试用例后运行：

```bash
./gradlew :app:testDebugUnitTest
```

## 贡献者

- **jindongwhatyear** AI使用者 —— 产品定位、需求、全部取舍与验收
- **DeepSeek Harness&Qoder**（AI 编程助手，deepseek-flash&Qwen 3.8-flash 模型）—— 代码实现、重构、文档与真机调试

  本项目始于2026年9月中，大部分时间使用deepseek-Flash 0910版本构建



## 许可

MITNC-1.0（MIT + NO CLAUDE License），见 [LICENSE](LICENSE)。
