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
    }
}

rootProject.name = "LUZLINIS-TV"
include(":app")
include(":inicio") // el ayudante «Mantener inicio»: una app diminuta aparte que LUZLINIS lleva dentro (ver inicio/build.gradle.kts)
