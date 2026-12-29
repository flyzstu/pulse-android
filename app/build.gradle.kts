plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

// 可选 Firebase：只有存在 google-services.json 才启用插件，缺失时工程照常构建。
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

// ---------------------------------------------------------------------------
// 发布签名（仅 release）。四个环境变量必须齐全才允许 release 打包；
// 缺失时 checkReleaseSigning 显式失败——绝不回退 debug 签名、绝不输出
// 未签名 release（禁止 debug 冒充 release）。debug 构建不读取这些变量。
// ---------------------------------------------------------------------------
fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

val releaseKeystorePath = env("ANDROID_KEYSTORE_PATH")
val releaseKeystorePassword = env("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyAlias = env("ANDROID_KEY_ALIAS")
val releaseKeyPassword = env("ANDROID_KEY_PASSWORD")
val releaseSigningReady = listOf(
    releaseKeystorePath, releaseKeystorePassword, releaseKeyAlias, releaseKeyPassword,
).all { it != null }

android {
    namespace = "com.fly97.pulse.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fly97.pulse.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "0.5.0"
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = rootProject.file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 只挂正式签名；配置缺失时由 checkReleaseSigning 显式失败，
            // 不提供 debug 回退、不输出未签名 release。
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.4")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // 本机短信转发本地数据库（Room + KSP）
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // 可选 Shizuku 增强：未安装或未启动时运行时静默降级
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // Firebase 为可选能力：依赖始终参与编译，运行期无 google-services.json 时静默降级。
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

// 发布签名缺失/不完整时，任何 release 打包任务显式失败（明确报出缺哪些
// 变量），而不是静默产出未签名 APK 或回退 debug 签名。
val checkReleaseSigning = tasks.register("checkReleaseSigning") {
    group = "verification"
    description = "校验发布签名环境变量齐全且签名库存在"
    doFirst {
        if (!releaseSigningReady) {
            val missing = buildList {
                if (releaseKeystorePath == null) add("ANDROID_KEYSTORE_PATH")
                if (releaseKeystorePassword == null) add("ANDROID_KEYSTORE_PASSWORD")
                if (releaseKeyAlias == null) add("ANDROID_KEY_ALIAS")
                if (releaseKeyPassword == null) add("ANDROID_KEY_PASSWORD")
            }
            throw GradleException(
                "发布签名配置缺失：$missing。release 必须使用正式签名，" +
                    "禁止以 debug 签名冒充或输出未签名 APK；debug 构建无需这些变量。"
            )
        }
        val keystore = rootProject.file(releaseKeystorePath!!)
        if (!keystore.isFile) {
            throw GradleException("签名库文件不存在：ANDROID_KEYSTORE_PATH=$keystore")
        }
    }
}

tasks.configureEach {
    if (name == "assembleRelease" || name == "bundleRelease" || name == "packageRelease") {
        dependsOn(checkReleaseSigning)
    }
}
