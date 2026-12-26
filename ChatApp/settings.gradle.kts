pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // مكتبة مكالمات Agora (صوت وفيديو)
        maven { url = uri("https://download.agora.io/maven/") }
        // مكتبة تشفير سيجنال (libsignal) — بتتنشر على مستودع سيجنال نفسه
        maven { url = uri("https://build-artifacts.signal.org/libraries/maven/") }
    }
}

rootProject.name = "ChatApp"
include(":app")
