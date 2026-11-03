pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
/** Сборка с RuStore Push (`-Pnasmenu.rustorePush=true` или `NASMENU_RUSTORE_PUSH=true`), см. docs/PUSH.md. */
val rustorePush = (providers.gradleProperty("nasmenu.rustorePush").orNull ?: System.getenv("NASMENU_RUSTORE_PUSH")) == "true"

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // SDK RuStore публикуется в репозитории VK; без флага он не нужен и сборка от него не зависит.
        if (rustorePush) maven("https://artifactory-external.vkpartner.ru/artifactory/maven")
    }
}
rootProject.name = "NaSmenu"
include(":core", ":app")
