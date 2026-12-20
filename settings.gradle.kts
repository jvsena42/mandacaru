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
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The native node library (floresta-mandacaru-ffi) is published to
        // GitHub Pages. Only that group may come from there, and nothing else
        // may serve that group. `-PflorestaFfiLocal=true` adds a library built and
        // published locally (see CONTRIBUTING.md).
        exclusiveContent {
            if (providers.gradleProperty("florestaFfiLocal").map { it.toBoolean() }.getOrElse(false)) {
                forRepositories(
                    mavenLocal(),
                    maven("https://jvsena42.github.io/floresta-mandacaru-ffi/maven/"),
                )
            } else {
                forRepository { maven("https://jvsena42.github.io/floresta-mandacaru-ffi/maven/") }
            }
            filter { includeGroup("io.github.jvsena42") }
        }
    }
}

rootProject.name = "mandacaru"
include(":app")
