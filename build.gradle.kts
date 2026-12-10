plugins {
    kotlin("jvm") version "2.3.10"
    kotlin("plugin.serialization") version "2.3.10"
    id("org.jetbrains.dokka") version "1.9.10"
    id("io.github.gradle-nexus.publish-plugin") version "2.0.0"
    `maven-publish`
    signing
}

group = "ai.tuteliq"
version = "3.0.0"

repositories {
    mavenCentral()
}

private val ktorVersion = "3.4.0" // consider using version catalogues in future to declare dependencies

dependencies {
    // Ktor client
    implementation("io.ktor:ktor-client-core:$ktorVersion")
    implementation("io.ktor:ktor-client-cio:$ktorVersion")
    implementation("io.ktor:ktor-client-content-negotiation:$ktorVersion")
    implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")
    implementation("io.ktor:ktor-client-websockets:$ktorVersion")

    // Kotlinx serialization
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.2")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")

    // Testing
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    testImplementation("io.ktor:ktor-client-mock:$ktorVersion")
}

kotlin {
    jvmToolchain(17)
}

// Consumer R8 rules: META-INF/proguard for every R8 version, META-INF/com.android.tools/r8 for those that prefer it.
tasks.processResources {
    from("src/main/r8") { into("META-INF/proguard") }
    from("src/main/r8") { into("META-INF/com.android.tools/r8") }
}

tasks.test {
    useJUnitPlatform()
    // ConsumerRulesTest reads the built jar.
    val jar = tasks.jar.flatMap { it.archiveFile }
    inputs.file(jar)
    jvmArgumentProviders += CommandLineArgumentProvider { listOf("-Dtuteliq.jar=${jar.get().asFile.absolutePath}") }
}

java {
    withJavadocJar()
    withSourcesJar()
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])

            pom {
                name.set("Tuteliq SDK")
                description.set("Official Kotlin SDK for Tuteliq - AI-powered child safety API")
                url.set("https://github.com/TuteliqSDK/kotlin")

                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/licenses/MIT")
                    }
                }

                developers {
                    developer {
                        id.set("tuteliq")
                        name.set("Tuteliq")
                        email.set("sales@tuteliq.ai")
                    }
                }

                scm {
                    connection.set("scm:git:git://github.com/TuteliqSDK/kotlin.git")
                    developerConnection.set("scm:git:ssh://github.com/TuteliqSDK/kotlin.git")
                    url.set("https://github.com/TuteliqSDK/kotlin")
                }
            }
        }
    }

}

nexusPublishing {
    repositories {
        sonatype {
            nexusUrl.set(uri("https://ossrh-staging-api.central.sonatype.com/service/local/"))
            snapshotRepositoryUrl.set(uri("https://central.sonatype.com/repository/maven-snapshots/"))
            username.set(System.getenv("OSSRH_USERNAME"))
            password.set(System.getenv("OSSRH_PASSWORD"))
        }
    }
}

signing {
    val signingKey: String? by project
    val signingPassword: String? by project
    if (signingKey != null) {
        useInMemoryPgpKeys(signingKey, signingPassword)
    } else {
        useGpgCmd()
    }
    sign(publishing.publications["mavenJava"])
}

tasks.withType<Sign> {
    onlyIf {
        project.hasProperty("signingKey") || project.hasProperty("signing.gnupg.keyName")
    }
}
