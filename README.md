# 莫莫的表

一个 Android 课表 App：周课表、上下课提醒、超级岛/焦点通知、上课自动静音、多份课表，
以及一套可由用户自己生成、互相分享的导入模板（不内置任何学校）。

当前版本 **v1.9.25（versionCode 53）**。

## 功能

| 模块 | 做了什么 |
|---|---|
| 周课表 | 周次（含单双周、断档周次）、左右滑动切换周、非本周的课画灰底（可关）、点格子加课 |
| 作息 | 节数（上午/下午/晚上）、每节课起止、默认课时时长、课间休息、每周起始日（周日/周一） |
| 提醒 | 课前弹窗（可设提前量）、锁屏全屏提醒、下课后播报下一节；总开关与各提醒开关分层控制 |
| 实时通知 | 状态栏常驻倒计时、超级岛/焦点通知（原生 AOSP / HyperIsland / 自带悬浮岛），不支持的系统自动降级成普通常驻通知 |
| 免打扰 | 上课时段自动静音、下课恢复（系统勿扰权限），以课表为准实时对账 |
| 假期模式 | 指定日期不排提醒、不静音、倒计时也不挂 |
| 多份课表 | 新建/切换/编辑/归档/删除/逐张导出 JSON；切换课表不动作息 |
| 导入 | 三步向导（选文件 → 核对 → 导入方式），支持 `.xls`（BIFF8）、`.xlsx` 以及网页表格格式 |
| 模板 | App 不预置任何学校模板；支持导入/导出/分享 JSON 模板，可生成给 AI 的说明辅助制作模板 |
| 其他 | 桌面小部件（下一节课）、导入可撤销、备份导出/导入、提醒自检与保活引导 |

## 构建

需要 **JDK 21** 和 **Android SDK 35**（`local.properties` 里写 `sdk.dir=...`，该文件不入库）。

```bash
# 调试包（applicationId 带 .debug 后缀，可与正式包共存）
./gradlew :app:assembleDebug

# 正式包（默认回落 debug 签名；提供 keystore.properties 后使用正式签名）
./gradlew :app:assembleRelease
```

签名：把 `keystore.properties`（`storeFile` / `storePassword` / `keyAlias` / `keyPassword`）
放在工程根目录即可；没有它时正式包会回落到 debug 签名。
`keystore/`、`keystore.properties`、`local.properties` 都在 `.gitignore` 里。

## 代码结构

```
app/src/main/java/com/moning/kebiao/
├── data/        设置、仓库、迁移、备份（AppSettings 里放着全局作息）
├── imports/     导入层：sheet/（三种表格读取）、xls/、xlsx/、html/、template/（模板模型与说明）
├── notify/      闹钟排期、通知、免打扰、保活自检、超级岛适配
├── schedule/    课表计算（当前课、下一节、周次、倒计时）
├── ui/          界面：week/（周课表）、settings/、semester/、importer/
└── widget/      桌面小部件
```

## 权限

| 权限 | 为什么 |
|---|---|
| `POST_NOTIFICATIONS`、`POST_PROMOTED_NOTIFICATIONS` | 上课提醒；后者用于实时通知（超级岛） |
| `SCHEDULE_EXACT_ALARM`、`USE_EXACT_ALARM` | 提醒必须准点，晚几分钟就没意义了 |
| `RECEIVE_BOOT_COMPLETED` | 重启后重建闹钟（闹钟不跨重启） |
| `WAKE_LOCK`、`VIBRATE` | 提醒响铃/震动 |
| `FOREGROUND_SERVICE`、`…SPECIAL_USE` | 上课时段的状态栏倒计时 |
| `SYSTEM_ALERT_WINDOW` | 自带悬浮岛在状态栏区域绘制胶囊（需用户单独授权） |
| `ACCESS_NOTIFICATION_POLICY` | 上课自动静音（免打扰） |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 保活引导：不忽略电池优化的话，厂商会冻结后台导致提醒丢失 |

App 不联网（除了拉起系统分享面板），不收集任何数据；课表与设置全部存在本机。

## 贡献者

- **莫莫的表** 作者 —— 产品定位、需求、全部取舍与验收
- **DeepSeek Harness**（AI 编程助手，deepseek-flash 模型）—— 代码实现、重构、文档与真机调试

## 许可

MIT，见 [LICENSE](LICENSE)。
