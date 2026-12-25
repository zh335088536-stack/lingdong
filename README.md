# 铃动 (LingDong)

> 轻量、纯净的第三方台铃（TAILG）4G 中控电动车 Android 个人伴侣应用（`com.personal.lingdong`）  
> 基于 **Kotlin + Jetpack Compose + Material 3** 构建，采用原创轻机能智能座舱风格（支持深色 Obsidian Dark / 浅色主题与多套强调色）。

[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-blue.svg)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF.svg)

> **免责声明（使用前必读）**
> 1. 本项目为**非官方开源客户端**，与台铃（TAILG）官方不存在任何从属、合作或授权关系。
> 2. 本项目仅用于个人学习研究及操作**本人合法拥有或获得授权**的车辆，严禁用于未授权车辆、非法破解或任何商业用途。
> 3. 本项目不绕过官方账号登录或车机端安全鉴权，所有控制凭据均通过用户本人账号的官方接口合法获取。
> 4. **实车安全提示**：「靠近自动解锁/启动」「离开自动关机/设防」涉及真实车辆电源与防盗状态切换。请务必先在驻车安全环境下充分测试 RSSI 阈值与延迟参数；任何因信号波动、误触发或环境因素导致的安全与财产风险由使用者自行承担。

---

## 核心特性

### 1. 纯净官方短信登录链路
- 仅支持标准流程：`11 位手机号 → 滑块人机验证 → 6 位短信验证码 → 官方登录`，无手动 Token 注入入口。
- 登录成功后由 Android Keystore + `EncryptedSharedPreferences` 加密保存凭据。

### 2. BLE 近场控车 + 云端 MQTT 双通道协同
- **按车独立三档控车通道模式**：每辆车独立保存「自动（蓝牙优先）」「纯蓝牙（BLE）」「纯云端（MQTT）」三档模式；无云端参数的车辆自动置灰纯云端选项并严禁回退/串用其他车辆的 MQTT 会话。
- **全协议 BLE 真实 GATT 控车**：
  - **QGJ-V2 / V1（Kuyi）**：Service `0000feb0` / `0000ffe1`，完整实现 CCCD 订阅、多策略鉴权握手与缓存、控制帧写入及保活校验。
  - **78 帧 / 85 帧（FEE5）**：Service `0000fee5`（Write `0000feb5`，Notify `0000feb6`），完整实现 AES/ECB/NoPadding 编解码、Token 握手、85 帧登录与控车（互操作密钥按需通过 `local.properties` / 环境变量注入，不硬编码进仓库）。
  - **蓝牙直调 ECU 驾驶参数（`0000fcc0`）**：支持直接读写 `fcc1` / `fbb1` 特征值，离线调节 TCS 防滑、缓启动、定速巡航、推车助力、坡道驻车、能量回收强度与陡坡缓降等级。
- **无感近场守护（按需运行）**：仅在用户主动开启「靠近自动解锁」或「离开/断连处理」时启动前台服务，关闭即立即停止；采用 MAC 精确硬件过滤扫描 + `connectGatt(autoConnect = true)` + 息屏唤醒补扫 + RSSI 迟滞防抖 + 驻车静止位移安全校验。
- **全局唯一 MQTT over TLS 长连接**：`LingDongApp` 持有全局单例 `TailgMqttManager`，切车自动隔离凭据与连接。

### 3. 全功能车况座舱、车库与静默快捷入口
- **车库式多车管理与自定义备注名**：支持多车分页拉取、车库弹窗切换与本机自定义车辆备注名，首页、车库、桌面小组件与快捷方式统一同步。
- **实时车况、电池校准与行程图表**：展示 SOC、预估续航、电压、电池循环次数/健康度、4G SIM 流量、月度骑行统计图表与轨迹回放、电子围栏编辑。
- **桌面静默快捷方式 + 小组件 + 下拉磁贴**：
  - 桌面快捷方式支持自定义名称、6 色动作专属图标与车辆角标，点击经由透明 `ShortcutExecActivity` **后台静默直控，不弹进应用**（辅以 Toast + 轻震动反馈）。
  - 4×2 桌面小组件支持直接静默寻车/开座桶；下拉控制中心磁贴同步遵守车辆通道模式与蓝牙短连直控。
- **应用内检查更新 & GitHub Actions 自动发版**：内置 GitHub Releases 最新版本检查；推送 `v*` 标签自动云端编译签名并发布 `arm64-v8a` 精简正式包（~27 MB）。
- **内置自动脱敏诊断日志中心**：记录网络、MQTT、BLE（含全量 GATT 服务/特征值探测）与异常堆栈，一键导出前强制脱敏所有敏感字段。

---

## 已实测通过车型

以下车型已通过真机实测（含多车切换与 BLE QGJ-V2 近场控车）：
- **24 款北京台铃苍穹**
- **25 款北京台铃封神**

---

## 控车通道与协议架构

```text
用户触发 / 无感靠近
        │
        ▼
  BLE GATT 是否就绪？
   ├── 是 ──▶ BleAutoControlService.sendBleCommand()
   │            ├── 1. 定位 QGJ-V2 (feb0 -> feb1/feb2) 或 QGJ-V1 (ffe1 -> fee2/fee3)
   │            ├── 2. 写入 CCCD (00002902) 开启 Indicate / Notify
   │            ├── 3. 使用 passwordInfo / linkCode + uid 执行 Login 鉴权握手
   │            └── 4. writeCharacteristic 写入控制帧并等待车机回执 [BLE]
   │                  └── 若写入失败或车机拒收 ──▶ 回退全局 MQTT
   │
   └── 否 ──▶ LingDongApp.mqttManager (全局唯一 TLS 长连接)
                └── 发布至 APP_S/CMD/{imeiGps|imei} 并监听 S_APP/STATUS 回执 [MQTT]
```

---

## 环境要求与构建指南

### 环境要求
- **Android Studio**：Ladybug (2024.2) 及以上
- **JDK**：JDK 17（`compileOptions` / `jvmTarget = 17`）
- **Android SDK**：`compileSdk = 35`，`minSdk = 29`（Android 10+）

### 1. 克隆并配置 `local.properties`（可选高德地图 Key）
复制模板文件：
```bash
cp local.properties.example local.properties
```
在 `local.properties` 中填写你的 Android SDK 路径及可选的高德 Android SDK Key：
```properties
sdk.dir=你的Android_SDK路径
# 可选：若不在此配置，也可在安装后进入 App「我的 -> 地图设置」中动态加密填写
AMAP_API_KEY=
```

### 2. 编译 Debug APK
```bash
# macOS / Linux
./gradlew assembleDebug

# Windows PowerShell
.\gradlew.bat assembleDebug
```
编译产物路径：`app/build/outputs/apk/debug/app-debug.apk`

### 3. 编译 Release APK
在 Android Studio 中通过 **Build → Generate Signed App Bundle / APK** 使用个人签名密钥打包，或自行配置签名后执行 `./gradlew assembleRelease`。

---

## 权限声明与安全隐私说明

详细安全策略见 [SECURITY.md](SECURITY.md)。

| 权限 | 用途说明 | 申请时机 |
| :--- | :--- | :--- |
| `INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` | 访问官方 REST 接口、MQTT over TLS 与地图服务 | 安装默认 |
| `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT`（Android 12+） | 扫描/配对目标车辆蓝牙与 GATT 控车（已声明 `neverForLocation`） | 仅启用 BLE 功能时按需申请 |
| `ACCESS_FINE_LOCATION`（仅 Android 10–11） | Android 11 及以下系统 BLE 扫描必需（`maxSdkVersion="30"`） | 仅旧系统启用 BLE 时按需申请 |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_CONNECTED_DEVICE` | 蓝牙近场无感守护前台服务 | 仅开启靠近解锁/离开处理时运行 |
| `POST_NOTIFICATIONS` | 展示无感控车守护与执行结果通知 | Android 13+ 按需申请 |

- **本地加密存储**：账号 Token、MQTT 密码、BLE 鉴权密码、自定义高德 Key 均通过 `EncryptedSharedPreferences`（AES256-GCM）存储；已设置 `android:allowBackup="false"` 与 `usesCleartextTraffic="false"`。
- **TLS 证书钉扎**：[tailg_mqtt_6668.crt](app/src/main/res/raw/tailg_mqtt_6668.crt) 仅为台铃官方 `*.tailgdd.com:6668` 端口的公开叶子证书（仅公钥，不含私钥），用于在系统默认 CA 校验之外针对该特定端口旧版无 SAN 证书执行精确 CN + SHA-256 指纹钉扎校验，绝不采用 `trust-all`，且不影响全局 HTTPS 校验。

---

## 致谢

- BLE QGJ（Kuyi V1/V2）与多协议 UUID 探测思路参考了开源项目 [100pangci/TL-key](https://github.com/100pangci/TL-key)，特此致谢。

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
