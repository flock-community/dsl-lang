// The npm package: @flock/dsl-lang. A script as :language reads it, as plain JavaScript objects, compiled to dist/dsl-lang.js.
// index.js, index.mjs and index.d.ts, written by hand, are what the package gives; package.json tells what is in it.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    js {
        outputModuleName = "dsl-lang"
        nodejs()
        useCommonJs()
        binaries.executable()
    }

    sourceSets {
        jsMain.dependencies {
            implementation(project(":language"))
        }
    }
}

// dist/dsl-lang.js: the compiled parser, next to the files of the package
val npmPackage = tasks.register<Sync>("npmPackage") {
    group = "build"
    description = "Copies the compiled parser into the npm package."
    from(tasks.named("jsProductionExecutableCompileSync")) {
        include("dsl-lang.js")
    }
    into(layout.projectDirectory.dir("dist"))
}

tasks.named("assemble") {
    dependsOn(npmPackage)
}
