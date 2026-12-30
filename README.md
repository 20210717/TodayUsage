# 今日使用（TodayUsage）v0.2

只读原型：打开时从系统 `UsageStatsManager` 读当天数据，按前台使用时长排序。不落盘、不常驻、不联网，零第三方依赖，只用 Android framework。

## 它做什么

- 打开 App（`onResume`）时读取今天 0 点到此刻的数据。
- `queryAndAggregateUsageStats` 取每个包的 `totalTimeInForeground`，降序排序。
- `queryEvents` 扫一遍当天事件（配对 `ACTIVITY_RESUMED` / `ACTIVITY_PAUSED`），把系统统计里没有、但事件里还残留的包补进列表。
- 包名用 `PackageManager` 换成应用名；查不到时保留包名并标「已卸载 / Uninstalled」。
- 全部在内存里算完直接渲染，不写数据库、不写文件。

## 多语言（v0.2）

- 跟随系统首选语言：中文系统显示中文，其他语言统一显示英文。
- 默认资源 `values/` 为英文，`values-zh/` 为中文；启动时由 `AppLocale` 按系统首选语言锁定 Locale，不依赖系统回退。
- 界面文案、日期格式、时长单位、权限引导与 Toast 全部本地化。
- 中文界面见 [docs/screenshot_zh.png](docs/screenshot_zh.png)，英文界面见 [docs/screenshot_en.png](docs/screenshot_en.png)。

## 权限

| 权限 | 用途 |
|---|---|
| `PACKAGE_USAGE_STATS` | 读系统使用统计，需要在「设置 → 特殊应用权限 → 使用情况访问」里手动授予 |
| `QUERY_ALL_PACKAGES` | 把包名换成应用名（Android 11+ 包可见性） |

未授权时页面显示引导条，点「去授权 / Grant access」跳到系统设置页；授权后返回自动刷新。

## 已知限制

- **已卸载应用不保证出现**。卸载时系统会移除该包的统计映射并清理它的使用数据；实测在真机上安装一个测试应用、使用约半分钟、卸载后再打开 TodayUsage，该应用已不在列表中，`dumpsys usagestats` 里也只剩任务根信息。只读方案只能碰到「卸载后、系统清理前」的短暂残留。
- 统计口径是系统的 `totalTimeInForeground`，分屏/画中画时可见窗口都算前台，和 ScreenTime「只认焦点应用」的口径不同。
- 当前正在使用的会话可能还没被系统计入最后几秒，重新打开会刷新。
- 只读当前用户的数据。

## 构建

```bash
./gradlew assembleRelease
```

JDK 17 + Android SDK 34，Gradle 8.7 / AGP 8.4.2。签名信息从 `local.properties` 读取，该文件不提交到仓库。

## 目录

```
app/src/main/java/com/yg/todayusage/MainActivity.java   全部逻辑与界面
app/src/main/java/com/yg/todayusage/AppLocale.java      按系统首选语言锁定 Locale
app/src/main/java/com/yg/todayusage/LanguagePolicy.java 中文 / 其余英文
app/src/main/res/values/                                英文资源
app/src/main/res/values-zh/                             中文资源
docs/screenshot_zh.png                                  真机中文截图
docs/screenshot_en.png                                  真机英文截图
GitHub Releases                                          提供已签名安装包 TodayUsage-v0.2.apk
```

## 致谢

感谢 DeepSeek Harness 与 workbuddy 的支持与帮助。
