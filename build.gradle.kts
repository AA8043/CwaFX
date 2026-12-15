import io.github.gradlenexus.publishplugin.AbstractNexusStagingRepositoryTask

plugins {
    id("io.github.gradle-nexus.publish-plugin") version "2.0.0"
}

group = "io.github.aa8043"
version = "1.9.0"

val developerProperties = listOf("developerId", "developerName", "developerEmail")
val centralProperties = listOf("centralUsername", "centralPassword")

fun registerPublicationValidation(name: String, properties: List<String>) = tasks.register(name) {
    val values = properties.associateWith { providers.gradleProperty(it) }
    doLast {
        val missing = values.filterValues { it.orNull.isNullOrBlank() }.keys
        if (missing.isNotEmpty()) {
            throw GradleException("Missing publication properties: ${missing.joinToString()}")
        }
    }
}

val validateMavenPublication = registerPublicationValidation("validateMavenPublication", developerProperties)
val validateSonatypePublication = registerPublicationValidation("validateSonatypePublication", centralProperties)
validateSonatypePublication.configure {
    dependsOn(validateMavenPublication)
}

nexusPublishing {
    repositories {
        sonatype {
            nexusUrl.set(uri("https://ossrh-staging-api.central.sonatype.com/service/local/"))
            snapshotRepositoryUrl.set(uri("https://central.sonatype.com/repository/maven-snapshots/"))
            username.set(providers.gradleProperty("centralUsername"))
            password.set(providers.gradleProperty("centralPassword"))
        }
    }
}

tasks.withType<AbstractNexusStagingRepositoryTask>().configureEach {
    dependsOn(validateSonatypePublication)
}

subprojects {
    apply(plugin = "java-library")

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(25))
        }

        withSourcesJar()
        withJavadocJar()
    }

    group = rootProject.group
    version = rootProject.version

    repositories {
        mavenCentral()
    }

    dependencies {
        add("testImplementation", platform("org.junit:junit-bom:6.0.0"))
        add("testImplementation", "org.junit.jupiter:junit-jupiter")
        add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")

        add("compileOnly", "com.google.auto.service:auto-service-annotations:1.1.1")
        add("annotationProcessor", "com.google.auto.service:auto-service:1.1.1")
        constraints {
            add("annotationProcessor", "com.google.guava:guava:33.7.2-jre") {
                because("GHSA-xxph-c9ww-hj94 affects the version transitively used by AutoService")
            }
        }
    }

    tasks.withType<Test>().configureEach {
        maxParallelForks = 2
    }

    tasks.withType<AbstractPublishToMaven>().configureEach {
        dependsOn(validateMavenPublication)
    }
    tasks.withType<PublishToMavenRepository>().matching { it.name.endsWith("ToSonatypeRepository") }.configureEach {
        dependsOn(validateSonatypePublication)
    }
    tasks.withType<Sign>().configureEach {
        dependsOn(validateMavenPublication)
    }
}
