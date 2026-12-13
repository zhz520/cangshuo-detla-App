plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val endpoint = "https://club.idcgov.cn/"
val localDebug = providers.gradleProperty("LOCAL_DEBUG").orNull == "true"

// 仅显式的渠道构建才解析 SDK 与客户端标识；常规 Release / Debug 和离线测试均不带 SDK。
val pushLive = providers.gradleProperty("JPUSH_RELEASE").orNull == "true"
require(!pushLive || !localDebug) { "Local packages cannot include vendor SDKs" }
// 发布安全闸：静态 AAR 检查不能证明完整合并清单与冷启动零采集。
// 必须先在独立受控的渠道审计环境完成清单、拒绝授权和撤销验收，代码审查后方可解除。
check(!pushLive) { "Vendor SDK release blocked pending merged-manifest and privacy verification" }
fun clientIdentifier(name: String): String {
    val value = providers.environmentVariable(name).orNull.orEmpty()
    require(value.matches(Regex("[A-Za-z0-9_.-]{4,128}"))) { "Missing or invalid client identifier: $name" }
    return value
}

android {
    sourceSets {
        getByName("debug").kotlin.srcDir("src/pushOff/kotlin")
        getByName("release") {
            kotlin.srcDir(if (pushLive) "src/pushLive/kotlin" else "src/pushOff/kotlin")
            if (pushLive) {
                manifest.srcFile("src/pushLive/AndroidManifest.xml")
                res.srcDir("src/pushLive/res")
            }
        }
    }
    namespace = "cn.zhanxingge.club"
    compileSdk = 36

    defaultConfig {
        applicationId = "cn.zhanxingge.club"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "2.0.4"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            if (pushLive) {
                val key = clientIdentifier("JPUSH_APPKEY")
                require(key.matches(Regex("[0-9a-fA-F]{24}"))) { "Invalid mobile app key" }
                manifestPlaceholders.putAll(mapOf(
                    "JPUSH_APPKEY" to key, "JPUSH_CHANNEL" to "android",
                    "HUAWEI_APPID" to clientIdentifier("HUAWEI_APPID"),
                    "HONOR_APPID" to clientIdentifier("HONOR_APPID"),
                    "VIVO_APPID" to clientIdentifier("VIVO_APPID"),
                    "VIVO_APPKEY" to clientIdentifier("VIVO_APPKEY"),
                    "XIAOMI_APPID" to "MI-" + clientIdentifier("XIAOMI_APPID"),
                    "XIAOMI_APPKEY" to "MI-" + clientIdentifier("XIAOMI_APPKEY"),
                    "OPPO_APPID" to "OP-" + clientIdentifier("OPPO_APPID"),
                    "OPPO_APPKEY" to "OP-" + clientIdentifier("OPPO_APPKEY"),
                    "OPPO_APPSECRET" to "OP-" + clientIdentifier("OPPO_CLIENT_IDENTITY")
                ))
                proguardFiles("src/pushLive/push-rules.pro")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "API_BASE_URL", "\"$endpoint\"")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            val debugEndpoint = if (localDebug) "http://127.0.0.1:31867/" else endpoint
            buildConfigField("String", "API_BASE_URL", "\"$debugEndpoint\"")
            applicationIdSuffix = if (localDebug) ".local" else ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

if (pushLive) {
    configurations.configureEach {
        resolutionStrategy.force("cn.jiguang.sdk:jcore:5.6.0")
    }
}

dependencies {
    if (pushLive) {
        add("releaseImplementation", "cn.jiguang.sdk:jpush:6.3.0")
        add("releaseImplementation", "cn.jiguang.sdk:jcore:5.6.0")
        listOf("huawei", "xiaomi", "oppo", "vivo", "honor").forEach { vendor ->
            add("releaseImplementation", "cn.jiguang.sdk.plugin:$vendor:6.3.0")
        }
        add("releaseImplementation", "com.huawei.hms:push:6.13.0.301")
        add("releaseImplementation", "com.hihonor.mcs:push:10.0.31.302")
        add("releaseImplementation", "com.google.code.gson:gson:2.11.0")
        add("releaseImplementation", "commons-codec:commons-codec:1.17.1")
    }
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:invite-gate"))
    implementation(project(":feature:player-store"))
    implementation(project(":feature:push-settings"))
    implementation(project(":feature:booster-workbench"))
    implementation(project(":feature:merchant-workbench"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
}
