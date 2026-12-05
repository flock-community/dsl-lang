pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "dsl-lsp"

include(":language", ":server", ":intellij", ":java", ":npm")
project(":intellij").projectDir = file("editors/intellij")
