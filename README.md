# 今日使用（TodayUsage）v0.3

只读 Android 系统使用记录：打开即读系统 `UsageStatsManager`，按应用前台使用时长排序。不落盘、不常驻、不联网，零第三方依赖。

## 功能

- **今日 / 最近 7 天**：顶部切换，今日读当天 0 点至今；最近 7 天读 6 天前 0 点至今（共 7 个自然日）。
- **汇总**：总前台时长；7 天模式显示日均和应用数。
- **每日分布**：7 天模式显示 7 根柱状条，今天高亮，并标注峰值。
- **应用排行**：按区间内前台时长降序，每行带相对第一名时长的比例条；已卸载但仍留有记录的包显示「已卸载」。
- **明暗跟随系统**：默认跟随系统浅色 / 深色模式，不提供应用内开关。
- **多语言**：跟随系统首选语言，中文系统显示中文，其他语言统一显示英文。

## 数据口径

- 排行用 `queryAndAggregateUsageStats` 的 `totalTimeInForeground`，`queryEvents` 补充系统统计里没有但事件仍残留的包。
- 7 天每日分布用 `queryUsageStats(INTERVAL_DAILY)` 按桶拆分。
- 不写数据库、不写文件。

## 多语言

- 默认资源 `values/` 为英文，`values-zh/` 为中文；启动时由 `AppLocale` 按系统首选语言锁定 Locale。
- 界面文案、日期格式、时长单位、权限引导与 Toast 全部本地化。

## 明暗模式

- `values/themes.xml` 浅色主题，`values-night/themes.xml` 深色主题。
- 代码侧 `Palette` 按 `Configuration.uiMode` 选择浅色 / 深色配色，并同步状态栏、导航栏图标明暗。
- 系统切换深浅色时 Activity 自动重建，保留当前时间范围。

## 权限

| 权限 | 用途 |
|---|---|
| `PACKAGE_USAGE_STATS` | 读系统使用统计，需要在「设置 → 特殊应用权限 → 使用情况访问」里手动授予 |
| `QUERY_ALL_PACKAGES` | 把包名换成应用名（Android 11+ 包可见性） |

## 截图

- 浅色今日：[docs/screenshot_zh.png](docs/screenshot_zh.png)
- 浅色 7 天：[docs/screenshot_week_zh.png](docs/screenshot_week_zh.png)
- 深色 7 天：[docs/screenshot_week_dark.png](docs/screenshot_week_dark.png)
- 英文 7 天（深色）：[docs/screenshot_en.png](docs/screenshot_en.png)

## 已知限制

- **已卸载应用不保证出现**：卸载时系统会移除该包的统计映射并清理它的使用数据，只读方案只能碰到清理前的短暂残留。
- 7 天视图依赖系统的每日聚合数据（AOSP 大约保留 100 天）；事件明细保留时间通常只有几天且官方不保证，`queryEvents` 仅用于补充。
- 统计口径是系统的 `totalTimeInForeground`，分屏/画中画时可见窗口都算前台。
- 只读当前用户的数据。

## 构建

```bash
./gradlew assembleRelease
```

JDK 17 + Android SDK 34，Gradle 8.7 / AGP 8.4.2。签名信息从 `local.properties` 读取，该文件不提交到仓库。

## 目录

```
app/src/main/java/com/yg/todayusage/MainActivity.java   界面、读取与排序
app/src/main/java/com/yg/todayusage/AppLocale.java      按系统首选语言锁定 Locale
app/src/main/java/com/yg/todayusage/LanguagePolicy.java 中文 / 其余英文
app/src/main/java/com/yg/todayusage/Palette.java        浅色 / 深色调色板
app/src/main/java/com/yg/todayusage/UsageBar.java       排行时长比例条
app/src/main/res/values/                                英文资源与浅色主题
app/src/main/res/values-zh/                             中文资源
app/src/main/res/values-night/                          深色主题
docs/                                                   真机截图
GitHub Releases                                         已签名安装包 TodayUsage-v0.3.apk
```

## 致谢

感谢 DeepSeek Harness 与 workbuddy 的支持与帮助。
