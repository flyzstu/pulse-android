# Pulse Android

[Pulse](../pulse) 个人通知中心的原生 Android 客户端（Kotlin + Jetpack Compose + Material 3）。

## 界面预览

> 下图为脱敏示例界面，依次展示 4-Tab 收件箱（单排 `#tag` 聚合与验证码一键复制）、管理页（本机数据源与推送模式切换），以及内置本机短信转发与可选 Shizuku 一键放行。

![Pulse Android 界面预览](docs/screenshots/android-overview.png)

## 主要功能

- **4-Tab 极简导航与原生 Tags**：收件箱（单排 `#tag` 弱聚合筛选、视图/频道下拉切换）、概览（Overview）、设备（Devices，支持配置设备级屏蔽标签 `muted_tags`）与管理（Manage，集成频道收敛合并、本机短信源与连接设置）。
- **本机短信源（可选）**：内置短信监听与转发模块，支持广播 + `ContentObserver` 双监听、双卡槽识别、关键词/号码白黑名单规则、自动附带 `#sms` / `#sim1` / `#otp` 标签、跨路径去重防自环、失败指数退避重试与 7 天回扫补发；可选接入 Shizuku 一键授予 SMS/电话权限、放行受限设置与电池优化白名单。
- **多种登录方式**：
  - **浏览器 SSO / OIDC 登录**：调用系统浏览器完成认证后通过 `pulse://auth/callback` 安全回跳；
  - **WebView 会话登录**：与服务端同源登录并校验会话；
  - **令牌登录**：直接粘贴 `pulse_session` 令牌登录。
- **三种后台推送模式（可在设置页随时切换）**：
  - **`FCM_ONLY`**：纯 Firebase FCM 推送，极省电，适合 Google Play 服务连通良好的网络；
  - **`HYBRID`（推荐弱网/无 FCM 环境）**：FCM + 省电型前台长连接保活服务（`PushSyncService`，熄屏自动切换长心跳并监听网络切换）+ WorkManager 15 分钟增量补拉兜底，统一去重不重复弹窗；
  - **`POLL_ONLY`**：纯 WorkManager 定时增量同步，无常驻通知栏。
- **通知增强**：
  - **按频道分组**：每个 Pulse 频道独立系统通知渠道与分组摘要；
  - **一键复制验证码**：自动识别中英文短信/邮件验证码（4~8 位数字），在通知栏首位展示 **「复制 123456」** 按钮，点击即写入剪贴板、收起通知并在后台标为已读；
  - **快捷标为已读**：通知栏直接调用服务端标读，失败保留通知可重试。
- **离线缓存与实时同步**：前台收件箱通过 WebSocket（`/api/v1/ws`）实时刷新，支持游标断点续传；按「服务器地址 + 会话」严格隔离本地缓存。

---

## 安装与首次配置（普通用户）

1. **下载安装**：前往 Releases 页面下载最新的 `pulse-android-vX.Y.Z-android-arm64.apk`（支持 Android 8.0 / API 26 及以上）并安装。
2. **连接服务器**：打开 App，填写你的 Pulse 服务端根地址（例如 `https://pulse.example.com`），按服务端配置选择 SSO 或会话令牌登录。
3. **开启通知与防休眠**（强烈建议）：
   - 允许 **通知权限**（Android 13+ 首次登录后引导授予）；
   - 在 App 的 **设置页** 一键将 Pulse 加入系统 **忽略电池优化（无限制）** 白名单，并在国产 ROM 中允许后台自启动，防止息屏冻结漏推；
   - 按网络环境选择 **推送模式**（能直连 FCM 选 `FCM_ONLY` 或 `HYBRID`，无 Google 服务选 `HYBRID` 或 `POLL_ONLY`）。

---

## 从源码构建（开发者）

### 环境要求
- JDK 17
- Android SDK（`compileSdk 35`，`build-tools 35.0.0`）

```bash
# 运行单元测试
./gradlew testDebugUnitTest

# 构建 Debug APK（无需签名与 Firebase 配置）
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

### 可选：启用 Firebase FCM

工程默认无需 `google-services.json` 即可正常编译运行（缺失时自动跳过 Firebase 初始化，其余功能完整可用）。如需启用 FCM：

1. 在 Firebase 控制台创建 Android 应用（包名 `com.fly97.pulse.android`）并启用 Cloud Messaging；
2. 将下载的 `google-services.json` 放到 `app/google-services.json`（已在 `.gitignore`，切勿提交）；
3. 服务端同步配置 `PULSE_FCM_PROJECT_ID` 与 `PULSE_FCM_CREDENTIALS_FILE`；
4. 重新构建并安装即可。

### 正式签名 Release 构建

Release 构建强制要求提供以下 4 个签名环境变量（缺失时 `checkReleaseSigning` 会显式报错，绝不回退 Debug 签名）：

```bash
ANDROID_KEYSTORE_PATH=/path/to/release.jks \
ANDROID_KEYSTORE_PASSWORD=... \
ANDROID_KEY_ALIAS=... \
ANDROID_KEY_PASSWORD=... \
./gradlew clean testDebugUnitTest assembleRelease
```

---

## CI 与发版

工作流定义在 [.gitea/workflows/android-ci.yml](.gitea/workflows/android-ci.yml)：
- 普通分支 / PR：仅运行 `testDebugUnitTest` 与 `assembleDebug`，不访问任何签名密钥；
- 推送 `vX.Y.Z` 标签：校验 tag 与 `app/build.gradle.kts` 中的 `versionName` 一致 → 注入步骤级 Secrets 构建签名 Release APK → 使用 `apksigner` 校验非 Debug 证书及 APK Signature Scheme v2 → 上传 `pulse-android-vX.Y.Z.apk`、`pulse-android-vX.Y.Z-android-arm64.apk`、`.sha256` 与 `BUILD_INFO.txt`。

需要的仓库 Secrets：
- `ANDROID_KEYSTORE_BASE64`（必填）
- `ANDROID_KEYSTORE_PASSWORD`（必填）
- `ANDROID_KEY_ALIAS`（必填）
- `ANDROID_KEY_PASSWORD`（必填）
- `FIREBASE_GOOGLE_SERVICES_JSON`（可选，启用 FCM）

---

## 安全设计

- 无硬编码凭据；Release 构建强制 HTTPS 与系统默认 TLS 校验，不提供跳过证书校验的开关；
- API 客户端禁用 HTTP 3xx 自动重定向，防止会话 Cookie 跨域泄露；
- 通知快捷操作接收器（`MarkReadReceiver`、`CopyCodeReceiver`）均设置 `android:exported="false"`，并校验消息 UUID 与登录态；
- 会话切换、401 失效或退出登录时自动清空本地缓存、通知栏与 WebView Cookie。

## AI Agent Skill

- [SKILL.md](SKILL.md) — 指导 AI Agent 自动安装 Android SDK、生成签名密钥、可选启用 FCM、构建签名 APK、ADB 安装与触发 CI 发版。

## License

本项目基于 [Apache License 2.0](LICENSE) 开源。
