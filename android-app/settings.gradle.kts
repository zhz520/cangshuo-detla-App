pluginManagement {
    repositories {
        mavenCentral()
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        maven { url = uri("https://mirrors.cloud.tencent.com/nexus/repository/maven-public/") }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (providers.gradleProperty("JPUSH_RELEASE").orNull == "true") {
            exclusiveContent {
                forRepository { maven { url = uri("https://developer.huawei.com/repo/") } }
                filter { includeGroupByRegex("com\\.huawei(\\..*)?") }
            }
            exclusiveContent {
                forRepository { maven { url = uri("https://developer.honor.com/repo/") } }
                filter { includeGroupByRegex("com\\.hihonor(\\..*)?") }
            }
            exclusiveContent {
                forRepository { maven { url = uri("https://repo.maven.apache.org/maven2/") } }
                filter { includeGroupByRegex("cn\\.jiguang\\.sdk(\\..*)?") }
            }
        }
        mavenCentral()
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        maven { url = uri("https://mirrors.cloud.tencent.com/nexus/repository/maven-public/") }
        google()
    }
}

rootProject.name = "XingGeEsports"

include(":app")
include(":core:model")
include(":core:network")
include(":core:designsystem")
include(":feature:invite-gate")
include(":feature:player-store")
include(":feature:push-settings")
include(":feature:booster-workbench")
include(":feature:merchant-workbench")
