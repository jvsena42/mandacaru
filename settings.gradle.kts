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
        // GitHub Pages. Only that module may come from there, and nothing else
        // may serve it. `-PflorestaFfiLocal=true` adds a library built and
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
            filter { includeModule("io.github.jvsena42", "floresta-mandacaru-ffi") }
        }
        // The Pubky library (pubky-core-ffi-fork), under the same rule.
        exclusiveContent {
            forRepository { maven("https://jvsena42.github.io/pubky-core-ffi-fork/maven/") }
            filter {
                includeModule("io.github.jvsena42", "pubky-core-ffi-android")
                includeModule("io.github.jvsena42", "pubky-core-ffi-kotlin")
            }
        }
        // The Java half of the Pubky library's TLS verifier. It is published only inside
        // the rustls-platform-verifier-android crate on crates.io, so a copy lives here.
        exclusiveContent {
            forRepository { maven(uri("$rootDir/gradle/maven")) }
            filter { includeGroup("rustls") }
        }
    }
}

rootProject.name = "mandacaru"
include(":app")
