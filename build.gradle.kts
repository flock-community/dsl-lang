import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.intellij.platform) apply false
    alias(libs.plugins.maven.publish) apply false
}

// The tests on Node.js run in mocha, which the Kotlin plugin installs with yarn (kotlin-js-store/yarn.lock). The
// versions mocha asks for of these packages have security advisories; it works with the patched ones. After a change
// here, run ./gradlew kotlinUpgradeYarnLock --rerun-tasks (the plugin does not see a change of the resolutions alone).
plugins.withType<YarnPlugin> {
    the<YarnRootExtension>().apply {
        resolution("diff", "^9.0.0")
        resolution("glob", "^15.0.0")
        resolution("minimatch", "^11.0.10")
        resolution("serialize-javascript", "^7.1.5")
    }
}
