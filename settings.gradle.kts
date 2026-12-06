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

include(":language", ":server", ":intellij", ":java", ":npm", ":playground")
project(":intellij").projectDir = file("editors/intellij")
