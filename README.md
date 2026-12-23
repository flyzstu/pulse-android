# Pulse Android

Pulse 消息中心的原生 Android 客户端（Kotlin + Jetpack Compose + Material 3）。
服务端接口以真实项目 `../pulse`（`/api/v1`）为准实现，本仓库不改动服务端。

## 功能

- **登录**：两种模式，服务端地址可配置（设置页可改）
  - **会话登录（推荐）**：WebView 打开服务端登录页（表单/OIDC 均可），读取服务端会话 Cookie `pulse_session` + `pulse_csrf` 完成登录，与浏览器登录完全同源
  - **令牌登录**：粘贴已复制的 `pulse_session` 值，服务端自行派生 CSRF
- **收件箱**：未读统计、搜索、筛选（全部/未读/已读/已归档）、游标分页、下拉刷新、全部标已读
- **消息详情**：打开即自动标已读（可改回）、手动已读/未读、归档/取消归档、删除（二次确认）、原始 payload 展示
- **设置**：查看/修改服务器地址、退出登录（服务端撤销 + 本地清理）
- **错误处理**：401/403 会话失效自动回到登录页；`csrf_failed` 明确提示；网络错误与服务端错误中文映射；带 `request_id` 便于排查
- **本地缓存**：最近浏览的列表页与统计缓存在本地，网络不可用时回退展示；缓存键按 **服务器地址 + 会话令牌摘要** 隔离，切换服务/用户读不到旧域数据；写入前校验请求发起时捕获的隔离域，域已变化（切换/401/退出）则拒绝在途请求回写；退出登录、401 失效均清除缓存与 WebView Cookie
- **推送（可选 Firebase）**：见下文"推送通知"

## 构建

要求：JDK 17、Android SDK（compileSdk 35）。Gradle wrapper、依赖缓存均在本地可用。

```bash
./gradlew assembleDebug        # 产出 app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # 单元测试
```

## 推送通知（Firebase 可选，缺失仍可构建）

- 工程**始终**包含 `firebase-messaging` 依赖并完成接线：
  - `PulseFcmService` 接收数据消息 → 本地通知（渠道 `消息通知`）→ 点击跳转对应消息详情
  - Android 13+ 仅在 Firebase 已配置时申请 `POST_NOTIFICATIONS` 权限，未配置不打扰用户
  - 缺少 `google-services.json` 时：`google-services` 插件不启用、Firebase 不初始化，应用照常构建运行（manifest 已 `tools:node="remove"` 移除自动初始化 Provider，由 `PushManager` 在确认配置存在后手动初始化）
- **启用步骤**：把 Firebase 控制台的 `google-services.json` 放到 `app/google-services.json`（已在 `.gitignore`，不会入库），重新构建即可。项目需在 Firebase 控制台启用 Cloud Messaging。

### 服务端配套与联调状态（P4）

服务端（pulse 仓库）已实现 FCM 配套能力：

| 能力 | 状态 |
| --- | --- |
| FCM token 注册/轮换/注销 | ✅ `POST /api/v1/devices` 携带 `fcm_token`（同一 `installation_id` 再次上报即轮换）、`DELETE /api/v1/devices/{id}/fcm`，均为会话 + CSRF。客户端：登录后注册（`DeviceRegistrar.registerAfterLogin`）、`onNewToken` 轮换、退出登录解绑（`unregisterOnLogout`，先于会话撤销） |
| 服务端向 FCM 下发推送 | ✅ 服务端配置 `PULSE_FCM_PROJECT_ID` + `PULSE_FCM_CREDENTIALS_FILE` 后启用（FCM HTTP v1，标准 OAuth2 服务账号流）；**未配置时 FCM 关闭，Web Push / Bark / ntfy / Webhook 不受影响** |

**未联调限制（重要，不虚构可用推送）**：

- 服务端投递与令牌失效链路仅用本地 `httptest` 模拟 OAuth2 token 端点与 FCM v1 端点完成单元测试，**未与真实 Firebase 项目联调、未发送任何真实通知**；
- 客户端的注册/轮换/注销仅以 MockWebServer 契约测试覆盖，**未在真实设备与 Play 服务上端到端验证**；
- 端到端可用性（本机令牌获取、后台数据消息送达、通知展示与点击详情）需在配置真实 `google-services.json`（客户端）与服务端 FCM 凭据后实测；
- 载荷字段约定 `message_id/title/body/priority`（数据消息），与服务端 Web Push 载荷一致，客户端据此渲染通知并跳转详情。

## 安全设计

- 无任何硬编码凭证；服务器地址、令牌均由用户输入或登录流程获得
- 默认 OkHttp TLS 校验，**不提供**禁用证书校验的开关（仅 Android 模拟器调试时允许显式输入 `http://` 地址，release 构建强制 HTTPS）
- 不嵌入任何管理员密钥
- 会话令牌存应用私有 `SharedPreferences`；CSRF 令牌按服务端派生规则 `sha256("pulse-csrf:" + token)` 现算，不落盘；退出登录清除令牌、Cookie 与本地缓存
- API 客户端**禁用重定向跟随**：3xx 一律拒绝（`redirect_blocked`），防止会话 Cookie 随重定向跨域发送；会话校验必须解析出 `data.authenticated=true` 才算通过，200 HTML 等非 JSON 响应一律拒绝（`PulseProtocolException`）
- WebView 登录落地页按 **严格同源**（scheme + host + 有效端口，缺省端口归一）判定，拒绝 `startsWith` 类前缀/`userinfo`/仿冒域名绕过；令牌在 `verifySession` 通过前**不持久化**，失败与取消均回到可重试步骤且不落盘

## 项目结构

```
app/src/main/kotlin/com/fly97/pulse/android/
├── PulseApp.kt / MainActivity.kt      # 应用入口、通知点击分发
├── data/
│   ├── api/PulseApi.kt                # /api/v1 客户端（Retrofit 风格手写 + kotlinx.serialization）
│   ├── session/SessionStore.kt        # 令牌与服务器地址存储
│   ├── cache/MessageCache.kt          # 列表/统计本地缓存
│   └── push/                          # PushManager / PulseFcmService / PushPayload
├── ui/
│   ├── screens/                       # Login / Inbox / Detail / Settings
│   ├── viewmodels/                    # 四个页面的 ViewModel
│   └── nav/PulseNavHost.kt            # 登录态顶层导航 + 通知跳转
```

## 测试

`./gradlew testDebugUnitTest` 覆盖：接口契约（MockWebServer：路径、方法、Cookie/CSRF 头、Origin、body、**重定向拒绝且不跟随**、**会话 `data.authenticated` 严格解析与 200 HTML 拒绝**）、会话派生、URL 规范化与 **严格同源判定**（前缀/userinfo/仿冒域名）、错误文案映射、**缓存序列化与作用域隔离/在途回写拒绝**、FCM 载荷解析。共 51 个用例。

## 已知限制

- 未接入服务端 SSE 实时流（`GET /api/v1/stream`），消息到达靠手动下拉刷新
- 离线缓存只保存最近一次各筛选条件下的首页
- FCM 端到端依赖服务端接入（见上文）
