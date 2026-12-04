# 一念禅修 · ZenTimer

给日常静坐用的计时器。入座前留几秒调息，以木鱼开座、引磬收座；结束后可把时长和一段随笔留在修习日历里。

当前仓库为 **Android 源码**（Kotlin + Jetpack Compose）；iPhone 版是移植计划，尚无安装包或商店链接。

## 现在有哪些功能

- 倒计时和自由正计时；可设置入座缓冲、阶段报时，支持暂停、继续和提前结束。
- 开座与收座可独立选择法器；内置木鱼、引磬等音色，亦可从文件导入引导音频或法器声。
- 静坐中可显示呼吸微光；结束后可选择记录时长与随笔，或不保存。
- 修习记录和音频保存在应用本地。Android 当前启用了系统备份配置，本地存储不表示一定排除了系统备份。现有计时主流程不需要 Gemini API Key。

## 构建 Android

用支持项目 Gradle 插件的 Android Studio 打开仓库根目录。Gradle 使用 JDK 21（Android 16 的 Robolectric 测试需要 Java 21）、项目自带的 Wrapper（9.3.1）；安装 Android SDK 36.1。当前最低 Android API 24，target API 36。Windows 可用 Git Bash 从根目录运行 Wrapper；仓库目前没有 `gradlew.bat`。

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

干净克隆使用 Android Gradle 默认 debug 签名；如本地提供原 AI Studio `debug.keystore`，保留既有 debug 签名。不要提交任何 keystore 或密码。正式 Android AAB 使用 `./gradlew :app:bundleRelease`，由发布环境提供 `KEYSTORE_PATH`、`STORE_PASSWORD` 和 `KEY_PASSWORD`；已有分发包升级时保留原 app ID 和签名关系。当前源码声明版本为 `3.0`（versionCode `3`），不表示已发布。

代码入口：`app/src/main/java/com/example/` 下的 `ui/`（界面和计时状态）、`audio/`（音源合成与播放）、`data/`（本地存储）。UI 文案见 `app/src/main/res/values/strings.xml`。

## 原生 iPhone 版（开发中）

在 [`ios/`](ios/README.md) 提供 SwiftUI 应用与锁屏实时活动扩展。用 Xcode 打开 `ios/ZenTimer.xcodeproj`，选择 ZenTimer scheme。最低 iOS 17。支持锁屏倒计时／正计时、暂停、继续、结束、法器提醒和真实背景音；系统权限与实机验收见 [iPhone 文档](ios/README.md)。这是开发版，不是已签名或已发布的 iOS 安装包。

## 持续集成

- **Android**：Linux + JDK 21，执行 lint、单测、APK 构建，上传仅用于测试的 debug APK。
- **iPhone**：标准 macOS runner 执行 Swift 单测与模拟器编译，检查锁屏扩展已嵌入。模拟器编译不等于 iPhone 实机验证，也不产生可直接安装的签名包。
- 两套流程按改动路径触发，互不占用对方 runner；都可在 Actions 手动运行。

## 发版前检查

- **工程：** CI 从干净检出执行 Android lint、单测与 debug APK 打包；正式签名 AAB 与实机安装另验。核对现有 AI Studio 占位配置（包括 `metadata.json` 的 Gemini 能力与 `.env.example`），确认无运行依赖再清理；不要以模板中的声明充当隐私披露。
- **素材与隐私：** 清点字体、插画、图标、默认音色的来源与分发许可，随包保留所需许可；仓库目前没有项目许可证，不默认授予开源许可。明确随笔和导入音频的留存、删除与系统备份策略；核查实际 SDK/网络行为后再填写商店隐私信息。
- **商店材料：** 准备正式图标、实机截图、简介、支持渠道和公开隐私政策。用合规 Xcode 签名并上传 TestFlight，再提交审核；构建前检查 [Apple 当期上传要求](https://developer.apple.com/support/upcoming-requirements/)。
