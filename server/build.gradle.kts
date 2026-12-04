import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The language server: the LSP protocol over stdio in common Kotlin, and a small entry point per platform.
// It is built as a JVM jar, a Node.js script (used by the VS Code extension) and native executables.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvm {
        compilerOptions.jvmTarget = JvmTarget.JVM_17
    }
    js {
        outputModuleName = "byterails-lsp"
        nodejs()
        binaries.executable()
    }
    listOf(linuxX64(), linuxArm64(), macosArm64(), mingwX64()).forEach { target ->
        target.binaries.executable {
            baseName = "byterails-lsp"
            entryPoint = "community.flock.byterails.lsp.main"
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":language"))
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// build/libs/byterails-lsp.jar: the server with all it needs, to run with java -jar
val jvmFatJar = tasks.register<Jar>("jvmFatJar") {
    group = "build"
    description = "Builds the language server as one runnable jar."
    archiveFileName = "byterails-lsp.jar"
    manifest.attributes("Main-Class" to "community.flock.byterails.lsp.MainKt")
    from(kotlin.jvm().compilations["main"].output.allOutputs)
    from(configurations.named("jvmRuntimeClasspath").map { classpath -> classpath.map { zipTree(it) } })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/versions/*/module-info.class", "module-info.class")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

// editors/vscode/server/byterails-lsp.js: the Node.js build of the server, which the VS Code extension runs
val vscodeServer = tasks.register<Sync>("vscodeServer") {
    group = "build"
    description = "Copies the Node.js build of the language server into the VS Code extension."
    from(tasks.named("jsProductionExecutableCompileSync")) {
        include("byterails-lsp.js", "byterails-lsp.js.map")
    }
    into(rootProject.layout.projectDirectory.dir("editors/vscode/server"))
}

tasks.named("assemble") {
    dependsOn(jvmFatJar, vscodeServer)
}
