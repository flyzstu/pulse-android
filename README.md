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
- **实时刷新（WebSocket）**：前台收件箱连接服务端 `/api/v1/ws`，`message.*` 事件 300ms 去抖后自动刷新列表与统计；断线按指数退避（1s→30s，±20% 抖动）自动重连，重连用 `client.resume{after_sequence}` 补同步缺口；游标过期按服务端 `latest_sequence` **重新 resume 恢复推流**（服务端发完 resync 即停流）并全量重拉；离开前台断开保留进度，退出登录断开并清零游标
- **通知按频道分组 + 快捷标读**：每条通知归入其 Pulse 频道的系统通知分组（独立通知渠道），附"标为已读"操作（成功才取消通知，失败保留）；点击本体进入消息详情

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

`./gradlew testDebugUnitTest` 覆盖：接口契约（MockWebServer：路径、方法、Cookie/CSRF 头、Origin、body、**重定向拒绝且不跟随**、**会话 `data.authenticated` 严格解析与 200 HTML 拒绝**、**ws-ticket 票据接口**）、会话派生、URL 规范化与 **严格同源判定**（前缀/userinfo/仿冒域名）、错误文案映射、**缓存序列化与作用域隔离/在途回写拒绝**、FCM 载荷解析（含频道字段）、**WS 帧解析与同源 URL 构造（凭证不落 URL）**、**RealtimeClient 状态机（连接去退避时序、断开停连、retryable/invalid_sequence 中止、lastSequence 补同步、resync 立即重 resume 与同游标防死循环、水位倒退归一、旧回调纪元隔离、后台保留/退出清零/切服作废游标）**、**退避曲线（指数/封顶/抖动界）**、**通知渠道/分组/摘要 id 归一、消息 id UUID 校验（防伪造 extra）**。共 83 个用例。

## 持续集成与发布（Gitea Actions）

工作流：`.gitea/workflows/android-ci.yml`，约定与工作区 `node-proxy-controller` / `tvplayer-app` 等仓库一致（`ubuntu-latest`、`actions/checkout@v4`、`actions/setup-java@v4`、`set -euo pipefail`、`::error::` 注解、curl 直连 Gitea Release API）。

### 触发与密钥权限边界

| 触发 | 任务 | secrets |
| --- | --- | --- |
| 分支 push / PR | `test`：`testDebugUnitTest` + `assembleDebug` | **不引用任何 secrets** |
| tag push `v*.*.*` | `test` → `release`（`needs` 串联） | 仅 `release` 任务的**必要步骤**注入发布密钥 |

- 普通分支/PR 的 job 从不读取发布密钥；发布仅在 `push` 到 `refs/tags/v*` 时由 job `if` 放行；
- **仓库侧需保护 `v*` 标签**（Gitea 标签保护/仅维护者可推送 tag）：workflow 的 `if` 只是第二道闸，谁能推 `v*` 谁就能触发发布，标签保护才把发布权限真正收口到受信任账号；
- 签名/Firebase secrets 为**步骤级 env**（不设 job 级 env）：`BASE64` 只进解密步骤、口令/别名只进构建步骤、`FIREBASE_*` 只进配置步骤，签名校验/打包/上传步骤看不到任何签名密钥；
- `release` 首步校验 tag 必须为 `vX.Y.Z` 语义化格式，且与 `app/build.gradle.kts` 的 `versionName` 一致，不一致**拒绝发布**（先 bump versionName 再打 tag）。

### 仓库 secrets（只在 release 任务的必要步骤级 env 引用）

| secret | 必填 | 说明 |
| --- | --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 是 | base64 编码的 release 签名库（.jks），解码到 `$RUNNER_TEMP`，步骤结束清理 |
| `ANDROID_KEYSTORE_PASSWORD` | 是 | 签名库口令 |
| `ANDROID_KEY_ALIAS` | 是 | 密钥别名 |
| `ANDROID_KEY_PASSWORD` | 是 | 密钥口令 |
| `FIREBASE_GOOGLE_SERVICES_JSON` | 否 | 存在则写入 `app/google-services.json`，产物能力 `fcm-enabled`；缺省 `fcm-disabled`，构建照常 |

四个签名变量**缺一不可**：Gradle `checkReleaseSigning` 任务在 `assembleRelease` / `bundleRelease` / `packageRelease` 前执行，缺配置/签名库不存在时**显式失败并列出缺失项**，绝不回退 debug 签名、绝不输出未签名 release。

### 签名校验与产物

- `apksigner verify --print-certs`：未签名/损坏直接失败；证书含 `Android Debug` 直接失败（**禁止 debug 冒充 release**）；签名者只断言存在 `Signer #1 certificate DN:` 行，**不假设 DN 以 `CN=` 开头**（真实 DN 可能以 O=/C= 起始）；`verify -v` 必须 `Verifies` 且按 SDK 35.0.0 实测完整行固定匹配 `Verified using v2 scheme (APK Signature Scheme v2): true`（minSdk 26 设备安装依赖 v2；AGP 8 对 minSdk≥24 不产出 v1，故不强制 v1）；
- 产物：`pulse-android-vX.Y.Z.apk` + `pulse-android-vX.Y.Z.apk.sha256` + `BUILD_INFO.txt`（版本、tag、签名结论、`fcm=` 能力），幂等上传 Gitea Release（同名资产先删后传，重跑一致）。

### 产物能力（Firebase 可选，BUILD_INFO 记录）

- `fcm-disabled`（默认）：登录、收件箱、详情、实时 WebSocket、本地缓存、通知权限等全部可用；**无 FCM 推送接收**；
- `fcm-enabled`（release 任务注入 `FIREBASE_GOOGLE_SERVICES_JSON`）：额外具备 FCM 接收、设备注册/轮换与点击详情；端到端投递仍取决于服务端 `PULSE_FCM_*` 配置与真实联调（见上文限制）。

### 本地等价验证（无需任何发布密钥）

```bash
# 1) 临时测试签名构建 release 并校验（正式发布用仓库 secrets 中的签名库）
keytool -genkeypair -keystore /tmp/test.jks -alias test -keyalg RSA -keysize 2048 \
  -validity 30 -dname "CN=Test" -storepass test -keypass test -noprompt
ANDROID_KEYSTORE_PATH=/tmp/test.jks ANDROID_KEYSTORE_PASSWORD=test \
ANDROID_KEY_ALIAS=test ANDROID_KEY_PASSWORD=test ./gradlew clean assembleRelease
/opt/android-sdk/build-tools/35.0.0/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk

# 2) 缺配置必须显式失败（禁止 debug 冒充 release）
./gradlew assembleRelease   # 预期：checkReleaseSigning 失败并列出 4 个缺失变量

# 3) debug 与单测（无需签名变量）
./gradlew clean assembleDebug testDebugUnitTest

# 4) 静态检查工作流
actionlint .gitea/workflows/android-ci.yml
```

## 实时 WebSocket（对照 ../pulse websocket-v1 契约）

- **握手**：`POST /api/v1/ws-ticket`（会话 + CSRF）取一次性票据 → `GET /api/v1/ws?ticket=`；**只携带票据与 `Origin` 头，不带会话 Cookie**，URL 仅由配置的服务器地址同源派生（https→wss），凭证不落 URL、不跨域
- **单连接**：`RealtimeClient.connect()` 在会话存活期间幂等，重复调用/多处触发不会建立第二条连接
- **回放与补同步**：首连 `client.resume` 从服务端水位起；断线重连从本地 `lastSequence` 起回放缺口；`server.resync_required` 后**立即按其 `latest_sequence` 重新 `client.resume`**（服务端 `resumeEvents` 发完 resync 即 return 停流，不重发则永久断流），同一游标二次 resync 视为死循环 → 中止会话走退避重连自愈；恢复后继续收事件，同时触发全量 REST 重同步
- **水位倒退与 invalid_sequence**：`Connected` 取 `min(本地进度, 服务端水位)`（库恢复后不发超前游标）；`server.error{code:"invalid_sequence"}`（游标高于水位，该 resume 后服务端停流）→ 中止会话重连，由水位归一自愈
- **游标生命周期（PulseApp 单例）**：`disconnect()`（后台）保留进度续传；`reset()`（退出登录/会话失效）清零游标；每次开窗比对 `baseUrl`，**切换服务器即作废旧游标**（不跨服务器复用序列）
- **旧回调隔离**：会话纪元（epoch）随开新会话/断开递增，断开后的迟到帧/关闭/失败回调一律丢弃，不推进状态、不发射、不重连
- **心跳**：按 `server.connected.heartbeat_interval_seconds` 发 `client.ping`（随会话取消）
- **生命周期**：收件箱 ON_START 连接 / ON_STOP 断开，`onDispose` 兜底；退出登录在顶层再断一次
- **事件合并**：`message.*` 事件 300ms 尾随去抖，只保留最后一次整表刷新（含统计与缓存回写）

## 通知（按频道分组与标为已读）

- 每个 Pulse 频道对应一个系统通知渠道（`pulse_<slug>`，自动创建）并 `setGroup` 归组；slug 归一化为 `[a-z0-9_-]`
- "标为已读"操作投递给 **非导出** 的 `MarkReadReceiver`（`android:exported=false`，外部应用无法触发）；入口校验消息 id 必须是合法 UUID + 登录态，消息归属由服务端按会话裁定；**调用失败保留原通知**，成功才取消
- 点通知本体进入对应消息详情（immutable PendingIntent，显式组件）
- **频道摘要（setGroupSummary）**：每次发子通知后按系统 `activeNotifications` 实时统计并刷新该频道摘要（标题 `Pulse · <频道>`、计数、点击进收件箱）——用户划掉子通知后计数自动跟上
- **已读/清除同步**：标读成功 → `onChildHandled` 取消子通知并同步摘要（计数减一，清空则撤销摘要）；标读失败摘要保持不变；退出登录 `clearAll` 连摘要一并撤销

## 已知限制

- 离线缓存只保存最近一次各筛选条件下的首页
- FCM 端到端仍需真实 Firebase 联调（见上文"服务端配套与联调状态"）
- 实时刷新覆盖前台收件箱；后台/详情页依赖 FCM 推送（未配置 Firebase 时无后台通知）
- WebSocket 与实时事件无独立 UI 状态指示（连接状态仅内部状态机，退避静默重试）
