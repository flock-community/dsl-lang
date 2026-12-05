// What the playground of the site runs in the browser: the checks, the colors and the completion of :language, and
// the reading of a schema of :server, compiled to site/src/playground/dist/dsl-playground.js.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    js {
        outputModuleName = "dsl-playground"
        nodejs()
        useCommonJs()
        binaries.executable()
    }

    sourceSets {
        jsMain.dependencies {
            implementation(project(":language"))
            implementation(project(":server"))
        }
        jsTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// site/src/playground/dist/dsl-playground.js: what the page of the playground imports
val sitePlayground = tasks.register<Sync>("sitePlayground") {
    group = "build"
    description = "Copies the compiled playground into the site."
    from(tasks.named("jsProductionExecutableCompileSync")) {
        include("dsl-playground.js")
    }
    into(rootProject.layout.projectDirectory.dir("site/src/playground/dist"))
}

tasks.named("assemble") {
    dependsOn(sitePlayground)
}
