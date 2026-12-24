# 铃动 (LingDong) — 台铃电动车个人伴侣 App (`com.personal.lingdong`)

基于 Kotlin + Jetpack Compose + Material 3 构建的纯净版个人台铃 4G 中控电动车伴侣应用，采用黑曜石深色（Obsidian Dark）设计系统（支持切换 Crisp Platinum 浅色主题）。

## 1. 核心特性与规范对齐
- **无 Token 纯净短信登录链路**：
  - 严格仅支持「手机号（自动格式化 `138 0000 0000`）→ 圆角滑块验证 `ModalBottomSheet` → 6 位短信验证码 → 安全登录」，无任何手动 Token 输入入口。
  - WebView 注册 `tailgAppJsInterface`（`getAppLoginToken` / `getDeviceId` / `setError` / `setSmsInfo` / `setToken`），在 `DisposableEffect.onDispose` 中自动移除；域名白名单仅放行 `tailgdd.com`、`253.com`、`qq.com`、`qcloud.com`、`gtimg.com`、`tencentcs.com`、`tencent.com`。
  - `app/sms/loginCode` 采用 URL Query 参数 + 0 字节空请求体；`app/login` 从 HTTP Response Header 读取 `Authorization` 令牌并立即拉取 `app/getUserProfile` 与 `app/centralControl/carStatus`。
- **Obsidian Dark 高质感视觉与交互**：
  - 完整落实 `#090B0E` / `#12161C` / `#1A2029` / `#2ED3A6` 色彩 Token 与全站 `fontFeatureSettings = "tnum"` 等宽数字排版。
  - 首页配备自定义 Canvas 弧形能量进度条、2×2 触觉反馈控制瓷砖（寻车 `search`、设防/撤防 `lock`/`unlock`、座桶锁 `openCushion`、静音）、双列电池健康卡与 SIM 单行细进度条。
  - 行程页提供月度三列汇总卡、按日分组列表及轨迹 Canvas 预览弹窗；我的页支持车辆档案、电子围栏编辑保存（`app/device/updFenceData`）、MQTT over TLS 通道控制及二次确认安全退出。
  - 内置 **4×2** 与 **2×2** 两款深色半透明桌面小组件，支持点击手动刷新。
- **安全基线**：
  - 所有凭据均由 Android Keystore + `EncryptedSharedPreferences` 加密保存，无明文 `SharedPreferences`。
  - `allowBackup="false"` + `dataExtractionRules` 排除凭据目录 + `usesCleartextTraffic="false"` + 系统默认 TLS 证书与主机名校验。
  - 仅声明 `INTERNET` 与 `ACCESS_NETWORK_STATE` 权限，零通知监听、零未知来源安装、零第三方自动更新。

## 2. 编译与安装
- **环境要求**：Android Studio Ladybug+、JDK 17/21、`compileSdk = 35`、`minSdk = 29`（兼容 Android 10 / Android 11 一加 8T 及以上）。
- **构建 Debug APK**：
  ```bash
  ./gradlew assembleDebug
  ```
  产物路径：`app/build/outputs/apk/debug/app-debug.apk`
- **构建签名 Release APK**：
  在 Android Studio 中使用 **Build → Generate Signed App Bundle / APK → APK** 生成个人密钥签名包，或配置环境变量后执行 `./gradlew assembleRelease`。
