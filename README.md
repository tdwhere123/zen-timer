# 一念禅修 · ZenTimer

给日常静坐用的计时器。入座前留几秒调息，以木鱼开座、引磬收座；结束后可把时长和一段随笔留在修习日历里。

当前仓库为 **Android 源码**（Kotlin + Jetpack Compose）；iPhone 版是移植计划，尚无安装包或商店链接。

Android 安装包在 [GitHub Releases](https://github.com/tdwhere123/zen-timer/releases) 发布。公开发行包与旧 AI Studio 试装版使用不同的应用 ID，不能覆盖升级或迁移旧数据，可以并存。

## 现在有哪些功能

- 倒计时和自由正计时；可设置入座缓冲、阶段报时，支持暂停、继续和提前结束。
- 开座与收座可独立选择法器；内置木鱼、引磬等音色，亦可从文件导入引导音频或法器声。
- 静坐中可显示呼吸微光；结束后可选择记录时长与随笔，或不保存。
- 修习记录和音频保存在应用本地。Android 当前启用了系统备份配置，本地存储不表示一定排除了系统备份。现有计时主流程不需要 Gemini API Key。

## 构建 Android

用支持项目 Gradle 插件的 Android Studio 打开仓库根目录。Gradle 和测试使用 JDK 21、项目自带的 Wrapper（9.3.1）；安装 Android SDK 36.1。当前最低 Android API 24，target API 36。Windows 可用 Git Bash 从根目录运行 Wrapper；仓库目前没有 `gradlew.bat`。

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

干净克隆使用 Android Gradle 默认调试签名。向公众发行的 APK 使用独立发布签名；调试包不用于分发。用 `./gradlew -PzenUnsignedRelease :app:assembleRelease` 生成待签名包，随后使用 `apksigner` 签名并验证。不要提交 keystore 或密码。正式 AAB 使用 `./gradlew :app:bundleRelease`，由受控的发布环境提供 `KEYSTORE_PATH`、`STORE_PASSWORD` 和 `KEY_PASSWORD`。每次升级应保留分发渠道的原 app ID 和签名，并递增 versionCode。

代码入口：`app/src/main/java/com/example/` 下的 `ui/`（界面和计时状态）、`audio/`（音源合成与播放）、`data/`（本地存储）。UI 文案见 `app/src/main/res/values/strings.xml`。

## iPhone 版怎么做

建议在同仓增设 `ios/`，用 **SwiftUI** 做原生 iPhone 版，Android 暂不重构。复用页面布局、中文文案、色彩、音色和功能规则，先核清素材授权；不直接照搬 Android 的 ViewModel、MediaPlayer 或 Room。暂以 iOS 17 为部署下限，上传用当时满足 Apple 要求的 Xcode/SDK，两者分别设置。

1. **先打通静坐主线。** 做「静坐／记录」两页。用独立 Swift 计时状态机处理调息、静坐、暂停和结束。开座冻结本次设置；前台显示按经过时间计算，不靠定时器每秒减一。保存可恢复的会话快照及结束时间；用可替换时钟测暂停、锁屏回来、结束一次和跨日。SwiftData 存会话与随笔，草稿和设置留本机。
2. **把锁屏报时和音频分开。** 前台用 AVFoundation 播放开座、阶段和收座法器；确实播放引导或环境音时，才使用播放类音频会话与后台音频能力。无背景音时不靠静音音轨保活；倒计时结束交给系统本地通知。请求权限前说明用途，暂停、提前结束、放弃时取消旧通知，继续时重排；回到前台时对账，避免同一时点通知与应用各响一次。专注模式、静音和权限会影响提示，不承诺必响；未授权时明确显示「锁屏可能没有声音」。自由正计时的后台阶段报时比固定截止时间复杂，未真机验证前不列为首版承诺。
3. **再加自定义音频。** 用系统「文件」选择器导入，复制到应用沙盒；导入时校验格式、时长、失败提示，通话和耳机拔插单独测试。自定义引导音不会自动成为通知声音，首版锁屏提醒可先用内置短声；后续如允许自定义通知声，需符合 Apple 的 [通知声音格式、位置与时长要求](https://developer.apple.com/documentation/usernotifications/unnotificationsound)。佛历扩展、Apple Watch、云同步和跨平台历史迁移留到后面。

**第一道真机验收：** 设一个短倒计时，不播放背景音，锁屏等到结束；解锁后只出现一次完成回执，保存一笔随笔后杀掉 App 再开仍可查。再测通知拒绝、暂停跨过原截止时间、结束后重新开座，以及播放引导音时接电话。模拟器跑通不能代替这些验证。相关 Apple 文档：[本地通知](https://developer.apple.com/documentation/usernotifications/scheduling-a-notification-locally-from-your-app) · [审核规则：后台服务与隐私](https://developer.apple.com/app-store/review/guidelines/)。

## 发版前检查

- **工程：** 从干净克隆验证 Android 测试、签名 AAB 和安装。核对现有 AI Studio 占位配置（包括 `metadata.json` 的 Gemini 能力与 `.env.example`），确认无运行依赖再清理；不要以模板中的声明充当隐私披露。
- **素材与隐私：** 清点字体、插画、图标、默认音色的来源与分发许可，随包保留所需许可；仓库目前没有项目许可证，不默认授予开源许可。明确随笔和导入音频的留存、删除与系统备份策略；核查实际 SDK/网络行为后再填写商店隐私信息。
- **商店材料：** 准备正式图标、实机截图、简介、支持渠道和公开隐私政策。用合规 Xcode 签名并上传 TestFlight，再提交审核；构建前检查 [Apple 当期上传要求](https://developer.apple.com/support/upcoming-requirements/)。
- **仓库识别：** 仓库目前名为 `-`，对外发版前可考虑用 `zen-timer`。建议 About：`离线静坐计时器，支持调息、法器报时、自定义音频和修习日历。` 关于“离线”的对外声明仍以最终发布构建验证为准。
