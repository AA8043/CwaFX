plugins {
    `maven-publish`
    signing
    id("org.openjfx.javafxplugin") version "0.1.0"
}

javafx {
    version = "27.0.1.1"
    modules = listOf("javafx.graphics")
    configuration = "api"
}

dependencies {
    testImplementation("org.openjfx:javafx-controls:${javafx.version}")
    testImplementation("org.openjfx:javafx-fxml:${javafx.version}")
}

publishing {
    repositories {
        mavenLocal()
    }
    publications {
        create<MavenPublication>("maven") {
            artifactId = "cwafx-kit"
            from(components["java"])

            pom {
                name.set("cwafx-kit")
                description.set("Utilities for JavaFX")
                url.set("https://github.com/AA8043/CwaFX")

                licenses {
                    license {
                        name.set("GNU General Public License v3.0")
                        url.set("https://www.gnu.org/licenses/gpl-3.0.en.html")
                    }
                }

                developers {
                    developer {
                        id.set(providers.gradleProperty("developerId"))
                        name.set(providers.gradleProperty("developerName"))
                        email.set(providers.gradleProperty("developerEmail"))
                    }
                }

                scm {
                    connection.set("scm:git:git://github.com/AA8043/CwaFX.git")
                    developerConnection.set("scm:git:ssh://git@github.com/AA8043/CwaFX.git")
                    url.set("https://github.com/AA8043/CwaFX")
                }
            }
        }
    }
}

signing {
    val signingKey = project.findProperty("signingKey") as String?
    val signingPassword = project.findProperty("signingPassword") as String?
    if (signingKey != null && signingPassword != null) {
        useInMemoryPgpKeys(signingKey, signingPassword)
    } else {
        useGpgCmd()
    }
    sign(publishing.publications["maven"])
}

tasks.test {
    useJUnitPlatform()
}
