import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The DSL itself: lexer, parser, highlighting, checks, outline and folding. Pure common Kotlin, no dependencies,
// so it can be used by the language server on every platform, and by anything else that wants to read the DSL.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm {
        compilerOptions.jvmTarget = JvmTarget.JVM_17
    }
    js {
        nodejs()
    }
    linuxX64()
    linuxArm64()
    macosArm64()
    mingwX64()

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// The tests read samples/example.dsl as a Kotlin constant, as common code has no files to read on every platform
val generateSample = tasks.register("generateSample") {
    val sample = rootProject.layout.projectDirectory.file("samples/example.dsl")
    val output = layout.buildDirectory.dir("generated/sample/kotlin")
    inputs.file(sample)
    outputs.dir(output)
    doLast {
        val text = sample.asFile.readText()
            .replace("$", "\${'$'}")
            .replace("\"\"\"", "\"\"\${'\"'}")
        val file = output.get().file("community/flock/dsl/language/Sample.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            "package community.flock.dsl.language\n\n" +
                "/** samples/example.dsl */\n" +
                "val sample: String = \"\"\"" + text + "\"\"\"\n",
        )
    }
}

kotlin.sourceSets.commonTest {
    kotlin.srcDir(generateSample)
}
