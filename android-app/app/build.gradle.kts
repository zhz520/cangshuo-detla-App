plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val endpoint = providers.gradleProperty("API_BASE_URL").orElse(providers.environmentVariable("API_BASE_URL")).orElse("").get()
if (endpoint.isNotEmpty()) {
    require(endpoint.matches(Regex("https://[A-Za-z0-9.-]+(:[0-9]{1,5})?/"))) {
        "API_BASE_URL must be an HTTPS origin ending with /"
    }
}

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
            buildConfigField("String", "API_BASE_URL", "\"$endpoint\"")
            if (endpoint.isEmpty()) logger.warn("No HTTPS API_BASE_URL: Release is build verification only.")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            val debugEndpoint = endpoint.ifEmpty { "http://127.0.0.1:31867/" }
            buildConfigField("String", "API_BASE_URL", "\"$debugEndpoint\"")
            applicationIdSuffix = ".debug"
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
