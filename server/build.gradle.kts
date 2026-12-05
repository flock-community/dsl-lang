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
        outputModuleName = "dsl-lsp"
        nodejs()
        binaries.executable()
    }
    listOf(linuxX64(), linuxArm64(), macosArm64(), mingwX64()).forEach { target ->
        target.binaries.executable {
            baseName = "dsl-lsp"
            entryPoint = "community.flock.dsl.lsp.main"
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

// build/libs/dsl-lsp.jar: the server with all it needs, to run with java -jar
val jvmFatJar = tasks.register<Jar>("jvmFatJar") {
    group = "build"
    description = "Builds the language server as one runnable jar."
    archiveFileName = "dsl-lsp.jar"
    manifest.attributes("Main-Class" to "community.flock.dsl.lsp.MainKt")
    from(kotlin.jvm().compilations["main"].output.allOutputs)
    from(configurations.named("jvmRuntimeClasspath").map { classpath -> classpath.map { zipTree(it) } })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/versions/*/module-info.class", "module-info.class")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

// The jar for the IntelliJ plugin, which runs it on the Java runtime of the IDE
configurations.consumable("fatJar") {
    outgoing.artifact(jvmFatJar)
}

// editors/vscode/server/dsl-lsp.js: the Node.js build of the server, which the VS Code extension runs
val vscodeServer = tasks.register<Sync>("vscodeServer") {
    group = "build"
    description = "Copies the Node.js build of the language server into the VS Code extension."
    from(tasks.named("jsProductionExecutableCompileSync")) {
        include("dsl-lsp.js", "dsl-lsp.js.map")
    }
    into(rootProject.layout.projectDirectory.dir("editors/vscode/server"))
}

tasks.named("assemble") {
    dependsOn(jvmFatJar, vscodeServer)
}

// The tests read the samples and their schemas as Kotlin constants, as the tests have no files on every platform
val generateSample = tasks.register("generateSample") {
    val samples = rootProject.layout.projectDirectory.dir("samples")
    val files = mapOf(
        "sample" to "example.dsl",
        "sampleSchema" to ".dsl/example.json",
        "wirespecSample" to "wirespec.dsl",
        "wirespecSchema" to ".dsl/wirespec.json",
    )
    val output = layout.buildDirectory.dir("generated/sample/kotlin")
    inputs.files(files.values.map { samples.file(it) })
    outputs.dir(output)
    doLast {
        val constants = files.map { (name, path) ->
            val text = samples.file(path).asFile.readText()
                .replace("$", "\${'$'}")
                .replace("\"\"\"", "\"\"\${'\"'}")
            "/** samples/$path */\nval $name: String = \"\"\"" + text + "\"\"\"\n"
        }
        val file = output.get().file("community/flock/dsl/lsp/Sample.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package community.flock.dsl.lsp\n\n" + constants.joinToString("\n"))
    }
}

// The version the server reports to an editor is the one of the build, which the pipeline sets
val generateVersion = tasks.register("generateVersion") {
    val version = project.version.toString()
    val output = layout.buildDirectory.dir("generated/version/kotlin")
    inputs.property("version", version)
    outputs.dir(output)
    doLast {
        val file = output.get().file("community/flock/dsl/lsp/Version.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package community.flock.dsl.lsp\n\n/** The version of this build */\nconst val VERSION: String = \"$version\"\n")
    }
}

kotlin.sourceSets.commonMain {
    kotlin.srcDir(generateVersion)
}

kotlin.sourceSets.commonTest {
    kotlin.srcDir(generateSample)
}
