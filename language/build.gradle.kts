import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The byterails language itself: lexer, parser, highlighting and checks. Pure common Kotlin, no dependencies,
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

// The tests read samples/byterails.kts as a Kotlin constant, as common code has no files to read on every platform
val generateSample = tasks.register("generateSample") {
    val sample = rootProject.layout.projectDirectory.file("samples/byterails.kts")
    val output = layout.buildDirectory.dir("generated/sample/kotlin")
    inputs.file(sample)
    outputs.dir(output)
    doLast {
        val text = sample.asFile.readText()
            .replace("$", "\${'$'}")
            .replace("\"\"\"", "\"\"\${'\"'}")
        val file = output.get().file("community/flock/byterails/language/Sample.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            "package community.flock.byterails.language\n\n" +
                "/** samples/byterails.kts */\n" +
                "val sample: String = \"\"\"" + text + "\"\"\"\n",
        )
    }
}

kotlin.sourceSets.commonTest {
    kotlin.srcDir(generateSample)
}
