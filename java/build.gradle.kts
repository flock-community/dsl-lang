import com.vanniktech.maven.publish.JavaLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar

// The Java library: community.flock.dsl:dsl-lang on Maven Central. It is the JVM build of :language under that name,
// so that it needs nothing but the Kotlin standard library. The tests are in Java, and use that jar.
plugins {
    `java-library`
    alias(libs.plugins.maven.publish)
}

group = "community.flock.dsl"

// The JVM jar of :language, which becomes the jar of the library
val bundled = configurations.create("bundled") {
    isCanBeConsumed = false
    isTransitive = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }
}

dependencies {
    bundled(project(":language"))
    api(libs.kotlin.stdlib)

    testImplementation(files(tasks.jar.flatMap { it.archiveFile }))
    testImplementation(platform(libs.junit.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

interface Archives {
    @get:Inject
    val operations: ArchiveOperations
}

tasks.jar {
    archiveBaseName = "dsl-lang"
    val archives = objects.newInstance<Archives>().operations
    from(bundled.elements.map { jars -> jars.map { archives.zipTree(it) } }) {
        exclude("META-INF/MANIFEST.MF")
    }
    manifest.attributes("Automatic-Module-Name" to "community.flock.dsl.language")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
}

tasks.test {
    useJUnitPlatform()
    // The test parses the sample of the repository as a file
    val sample = rootProject.layout.projectDirectory.file("samples/example.dsl")
    inputs.file(sample)
    systemProperty("dsl.sample", sample.asFile.path)
}

mavenPublishing {
    configure(JavaLibrary(javadocJar = JavadocJar.Empty(), sourcesJar = SourcesJar.Sources()))
    coordinates(artifactId = "dsl-lang")
    publishToMavenCentral(automaticRelease = true)
    // Maven Central takes signed files only; without a key, as on a laptop, publishToMavenLocal still works
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()

    pom {
        name = "dsl-lang"
        description = "Parse a .dsl file, a domain-specific language in the syntax of Kotlin, and read its calls, arguments and blocks."
        url = "https://github.com/flock-community/dsl-lang"
        licenses {
            license {
                name = "The Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
            }
        }
        developers {
            developer {
                id = "flock-community"
                name = "Flock. community"
                url = "https://flock.community"
            }
        }
        scm {
            url = "https://github.com/flock-community/dsl-lang"
            connection = "scm:git:https://github.com/flock-community/dsl-lang.git"
            developerConnection = "scm:git:ssh://git@github.com/flock-community/dsl-lang.git"
        }
    }
}

// The sources of :language, for the sources jar that Maven Central asks for and an IDE shows
afterEvaluate {
    tasks.named<Jar>("sourcesJar") {
        from(rootProject.layout.projectDirectory.dir("language/src/commonMain/kotlin"))
        from(rootProject.layout.projectDirectory.dir("language/src/jvmMain/kotlin"))
    }
}
