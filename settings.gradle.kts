pluginManagement {
    repositories {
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
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        // ⛔ spike/ar-pose-engine 分支专用：华为 AR Engine SDK 只发布在华为仓。
        // 位置在 google/mavenCentral 之后——华为仓同时镜像了大量公共库，
        // 放前面会把所有依赖的解析都引到它上面，构建变慢且多一层外部依赖。
        maven { url = uri("https://developer.huawei.com/repo/") }
    }
}

rootProject.name = "JonyMap"
include(":app")
