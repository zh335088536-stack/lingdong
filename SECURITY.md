# 安全与隐私说明（Security Policy）

## 安全设计基线

1. **零硬编码凭据**
   - 源码仓库不包含任何个人账号 Token、手机号、IMEI、车架号、蓝牙密钥、高德 API Key 或签名证书。
   - 高德 Android Key 通过本地 `local.properties`（已忽略）或 App 内加密设置注入。

2. **本地加密存储**
   - 所有凭据、车辆元数据与控车记录均存储于 Android Keystore 保护的 `EncryptedSharedPreferences`（`AES256_SIV` Key + `AES256_GCM` Value）。
   - `AndroidManifest.xml` 已禁用云端/ADB 备份（`android:allowBackup="false"`）并禁止明文 HTTP 流量（`android:usesCleartextTraffic="false"`）。

3. **网络安全与 TLS 钉扎**
   - 所有 REST API 请求严格遵循系统默认 CA 信任链与标准 HTTPS 主机名校验。
   - 仅针对台铃官方 `*.tailgdd.com:6668` MQTT TLS 端口的旧版无 SAN 私有证书，通过内置公开叶子证书（`app/src/main/res/raw/tailg_mqtt_6668.crt`）执行精确 CN + SHA-256 指纹钉扎与有效期校验，严禁信任所有证书（trust-all）。

4. **日志自动脱敏**
   - 内置 `DiagnosticLogger` 在写入与导出前会自动脱敏 `authorization`、`token`、`phone`、`smsCode`、`imei`、`imeiGps`、`frame`、`iccId`、`mqUsername`、`mqPassword`、`passwordInfo`、`linkCode`、`apiKey`、MAC 地址及精确经纬度。
   - BLE 鉴权流程仅记录布尔状态与回包字节长度，绝不打印明文密钥或原始鉴权帧。

## 漏洞反馈

如发现本项目的安全隐患或敏感信息泄露风险，请勿在公开 Issue 中直接披露可复现的敏感凭据，建议通过仓库私密安全公告（GitHub Security Advisories）联系维护者处理。
