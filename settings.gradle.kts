pluginManagement {
    val useAliyunMirror = providers.gradleProperty("nullcost.useAliyunMirror")
        .map { it.equals("true", ignoreCase = true) }
        .getOrElse(false)

    repositories {
        if (useAliyunMirror) {
            maven("https://maven.aliyun.com/repository/gradle-plugin")
            maven("https://maven.aliyun.com/repository/google")
            maven("https://maven.aliyun.com/repository/central")
        }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    val useAliyunMirror = providers.gradleProperty("nullcost.useAliyunMirror")
        .map { it.equals("true", ignoreCase = true) }
        .getOrElse(false)

    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (useAliyunMirror) {
            maven("https://maven.aliyun.com/repository/google")
            maven("https://maven.aliyun.com/repository/central")
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "nullCost"

include(":app")
include(":core:model")
include(":core:parser")
include(":core:database")
include(":core:storage")
include(":core:ui")
include(":feature:ledger")
include(":feature:stats")
include(":feature:assets")
include(":feature:settings")
