---
name: pulse-android-build
description: >-
  One-click build, test, sign, and release Pulse Android (Kotlin + Jetpack
  Compose) APK locally or via CI. Use when an AI agent is asked to set up the
  Android build environment, compile/test pulse-android, generate a release
  signing keystore, enable optional Firebase FCM, build a signed release APK,
  install via ADB, or cut a new version tag.
---

# Pulse Android 一键构建与发版指南（AI Agent Skill）

本 Skill 指导 AI Agent 完成 `pulse-android` 的**环境准备、单元测试、Debug/Release 签名打包、可选 FCM 接入、ADB 安装与版本发布**。

---

## 1. 环境预检与自动安装

构建要求：**JDK 17** + **Android SDK（`compileSdk 35`、`build-tools 35.0.0`、`platform-tools`）**。

```bash
java -version   # 需要 Java 17
echo "ANDROID_HOME=${ANDROID_HOME:-<unset>}"
```

### 若本机缺少 Android SDK（自动安装）

- **macOS（Homebrew）**：
  ```bash
  brew install --cask android-commandlinetools
  SDK_ROOT="$HOME/Library/Android/sdk"
  mkdir -p "$SDK_ROOT"
  yes | sdkmanager --sdk_root="$SDK_ROOT" --licenses >/dev/null || true
  sdkmanager --sdk_root="$SDK_ROOT" "platform-tools" "platforms;android-35" "build-tools;35.0.0" "build-tools;34.0.0"
  echo "sdk.dir=$SDK_ROOT" > local.properties
  ```
- **Linux**：下载 Google `commandlinetools-linux-*_latest.zip` 解压至 `$HOME/android-sdk/cmdline-tools/latest`，再用同一条 `sdkmanager` 命令安装上述 4 个包并写入 `local.properties`。

---

## 2. 一键运行单测与构建 Debug APK（零密钥）

```bash
./gradlew --no-daemon testDebugUnitTest assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

> 若宿主机存在无效的全局 Gradle 代理配置，可附加 `-Dhttp.nonProxyHosts='*' -Dhttps.nonProxyHosts='*'` 绕过代理直连。

---

## 3. 一键构建正式签名 Release APK

`app/build.gradle.kts` 内置 `checkReleaseSigning` 强校验：**4 个签名环境变量齐全才允许打 Release 包**，绝不静默回退 Debug 签名。

### 步骤 1：若尚无签名密钥库，生成长期密钥（10,000 天）

**安全要求**：密钥库严禁提交到 Git，存放于仓库外或已 `.gitignore` 的私有路径（权限 `600`）。

```bash
KS_DIR="$HOME/.pulse-android-keystore"
mkdir -p "$KS_DIR" && chmod 700 "$KS_DIR"
KS_PATH="$KS_DIR/release.jks"
KS_PASS="$(openssl rand -hex 18)"

keytool -genkeypair \
  -storetype PKCS12 \
  -keystore "$KS_PATH" \
  -alias pulse \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass "$KS_PASS" -keypass "$KS_PASS" \
  -dname "CN=Pulse Android, OU=Mobile, O=Pulse, C=US"
chmod 600 "$KS_PATH"
```

### 步骤 2：（可选）启用 Firebase FCM

- 如需 FCM 推送：将 Firebase 控制台下载的 `google-services.json`（包名 `com.fly97.pulse.android`）复制到 `app/google-services.json`（已在 `.gitignore`）。
- 若不放该文件：Gradle 会自动跳过 `google-services` 插件，照常产出可用的 `fcm-disabled` APK（仍支持 `HYBRID` 后台长连接与 `POLL_ONLY` 定时拉取）。

### 步骤 3：构建并校验签名

```bash
ANDROID_KEYSTORE_PATH="$KS_PATH" \
ANDROID_KEYSTORE_PASSWORD="$KS_PASS" \
ANDROID_KEY_ALIAS="pulse" \
ANDROID_KEY_PASSWORD="$KS_PASS" \
./gradlew --no-daemon clean testDebugUnitTest assembleRelease

# 使用 apksigner 校验非 Debug 证书且通过 v2 签名方案
APK="app/build/outputs/apk/release/app-release.apk"
"${ANDROID_HOME}/build-tools/35.0.0/apksigner" verify -v --print-certs "$APK"
```

---

## 4. 安装到真机（ADB）

```bash
adb devices
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

## 5. 触发 CI 自动发版

CI（`.gitea/workflows/android-ci.yml`）在推送 `vX.Y.Z` 标签时自动执行单测、正式签名、签名校验并发布 Release（含 `pulse-android-vX.Y.Z.apk`、`pulse-android-vX.Y.Z-android-arm64.apk`、`.sha256`、`BUILD_INFO.txt`）。

发版前**必须同步更新** `app/build.gradle.kts` 中的版本号，否则 CI 会在 `Verify tag matches versionName` 步骤拒绝发布：
1. `versionCode` 递增（`+1`）；
2. `versionName` 改为与 tag 一致（不含前缀 `v`，如 tag `v0.3.3` 对应 `versionName = "0.3.3"`）；
3. 提交、打 tag 并推送：
   ```bash
   git add app/build.gradle.kts
   git commit -m "chore(release): bump version to v0.3.3"
   git tag -a v0.3.3 -m "Release v0.3.3"
   git push origin main && git push origin v0.3.3
   ```

---

## 6. Agent 安全红线

1. **严禁**将 `*.jks`、`*.keystore`、`app/google-services.json`、`local.properties` 或任何签名口令提交进 Git 或打印在聊天/日志中。
2. 切勿在没有用户确认的情况下覆盖已有的 Release 密钥库（更换密钥会导致已安装用户无法覆盖升级）。
