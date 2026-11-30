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
    }
}

rootProject.name = "ChatApp"
include(":app")
