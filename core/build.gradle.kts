plugins {
    `maven-publish`
    signing
    id("io.freefair.lombok") version "8.6"
    id("org.openjfx.javafxplugin") version "0.1.0"
}

javafx {
    version = "27.0.1.1"
    modules = listOf("javafx.controls", "javafx.fxml")
}

lombok {
    version = "1.18.42"
}

publishing {
    repositories {
        mavenLocal()
    }

    publications {
        create<MavenPublication>("maven") {
            artifactId = "cwafx"
            from(components["java"])

            pom {
                name.set("cwafx")
                description.set("A JavaFX framework")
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

dependencies {
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("net.java.dev.jna:jna-platform:5.14.0")

    api("io.github.typhon0:AnimateFX:1.3.0")

    api("org.slf4j:slf4j-api:2.0.18")

    val log4jVersion = "2.26.1"
    runtimeOnly("org.apache.logging.log4j:log4j-core:$log4jVersion")
    runtimeOnly("org.apache.logging.log4j:log4j-slf4j2-impl:$log4jVersion")

    val hutoolVersion = "5.8.40"
    api("cn.hutool:hutool-core:$hutoolVersion")
    api("cn.hutool:hutool-json:$hutoolVersion")
    api("cn.hutool:hutool-extra:$hutoolVersion")
}

tasks.test {
    useJUnitPlatform()
    maxParallelForks = 1
    systemProperty("cwafx.test.classpath", classpath.asPath)
}
