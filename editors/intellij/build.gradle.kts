import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.tasks.PrepareSandboxTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

// The IntelliJ plugin. It has no knowledge of the DSL of its own: it starts the JVM build of the language server,
// which comes with the plugin, on the Java runtime of the IDE, and the LSP client of the IDE shows what it answers.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.intellij.platform)
}

// A release sets the version of its tag, the same way as for the VS Code extension
version = providers.environmentVariable("VERSION").orElse("0.0.0").get()

repositories {
    intellijPlatform {
        defaultRepositories()
    }
    mavenCentral()
}

// The server as one jar, from :server:jvmFatJar. It runs as a process of its own, so it is not on the classpath.
val server = configurations.create("server") {
    isCanBeConsumed = false
}

dependencies {
    server(project(mapOf("path" to ":server", "configuration" to "fatJar")))

    intellijPlatform {
        // The oldest IDE the plugin runs in: the first with the LSP client API under its current names
        intellijIdea(libs.versions.intellij.idea)
        bundledPlugin("org.jetbrains.plugins.textmate")
        testFramework(TestFrameworkType.Platform)
        zipSigner(libs.versions.marketplace.zip.signer)
    }
    testImplementation(libs.junit4)
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
        // The plugin runs on the Kotlin library of the IDE, which is older than the compiler of this build
        apiVersion = KotlinVersion.KOTLIN_2_3
        languageVersion = KotlinVersion.KOTLIN_2_3
    }
}

intellijPlatform {
    // The name of the folder of the plugin in the IDE, and in dsl-intellij.zip
    projectName = "dsl-lang"

    pluginConfiguration {
        ideaVersion {
            sinceBuild = "261.26222"
            untilBuild = provider { null }
        }
    }
    // ./gradlew :intellij:signPlugin, which the release runs: the certificate chain and the private key in PEM, as
    // they are in the files, line breaks included. An IDE then knows that an update is from the same author.
    signing {
        certificateChain = providers.environmentVariable("JETBRAINS_CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("JETBRAINS_PRIVATE_KEY")
        password = providers.environmentVariable("JETBRAINS_PRIVATE_KEY_PASSWORD")
    }
    // ./gradlew :intellij:publishPlugin, which the release runs: a token of the vendor on the JetBrains Marketplace
    publishing {
        token = providers.environmentVariable("JETBRAINS_TOKEN")
    }
    pluginVerification {
        ides {
            create("IU", libs.versions.intellij.idea.get())
            create("IU", "2026.3.1")
        }
    }
}

// The TextMate bundle is the one of the VS Code extension: the same grammar and language configuration, with a
// package.json that has only what a bundle needs.
val textMateBundle = tasks.register<Sync>("textMateBundle") {
    val vscode = rootProject.layout.projectDirectory.dir("editors/vscode")
    from(layout.projectDirectory.dir("textmate"))
    from(vscode) {
        include("language-configuration.json", "syntaxes/dsl.tmLanguage.json")
    }
    into(layout.buildDirectory.dir("textmate/dsl"))
}

// Next to lib/ in the plugin: server/dsl-lsp.jar and textmate/dsl/. The IDE loads the jars in lib/ only.
tasks.withType<PrepareSandboxTask>().configureEach {
    from(server) {
        into(pluginName.map { "$it/server" })
    }
    from(textMateBundle) {
        into(pluginName.map { "$it/textmate/dsl" })
    }
}

tasks.buildPlugin {
    archiveFileName = "dsl-intellij.zip"
}

tasks.signPlugin {
    signedArchiveFile = layout.buildDirectory.file("distributions/signed/dsl-intellij.zip")
}
