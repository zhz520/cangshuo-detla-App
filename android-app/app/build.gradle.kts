plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val endpoint = "https://club.idcgov.cn/"
val localDebug = providers.gradleProperty("LOCAL_DEBUG").orNull == "true"

android {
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

dependencies {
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
