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
        // Maven Central mirrors reduce transient 429 rate-limit failures in CI.
        maven(url = "https://maven-central-eu.storage-download.googleapis.com/maven2/")
        maven(url = "https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        maven(url = "https://jitpack.io")
    }
}
rootProject.name = "NOVA-ONE"
include(":app")
