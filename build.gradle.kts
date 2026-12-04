plugins {
    java
    id("com.gradleup.shadow") version "9.2.2"
}

group = "dev.macronis"
version = "0.1.0"
description = "The Festival of Radahn - a 20 player last-one-standing tournament for Folia"

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("dev.folia:folia-api:26.1.2.build.8-stable")
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        options.release = 25
    }

    processResources {
        val props = mapOf("version" to project.version, "description" to project.description)
        inputs.properties(props)
        filesMatching("paper-plugin.yml") { expand(props) }
    }

    shadowJar {
        archiveClassifier = ""
        archiveFileName = "RadahnFestival-${project.version}.jar"
    }

    build { dependsOn(shadowJar) }
}
