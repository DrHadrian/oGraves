plugins {
    id("java-library")
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")
    // MySQL/MariaDB connection pool. Not shaded: Paper downloads it from plugin.yml "libraries".
    compileOnly("com.zaxxer:HikariCP:7.0.2")

    // Tests: JUnit 5 + MockBukkit (a simulated Paper 26.3 server).
    testImplementation("io.papermc.paper:paper-api:26.3.build.+")
    testImplementation("org.mockbukkit.mockbukkit:mockbukkit-v26.3:4.118.0")
    testImplementation(platform("org.junit:junit-bom:6.1.3")) // same JUnit as MockBukkit
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // Paper ships the SQLite driver at runtime; tests need it explicitly.
    testRuntimeOnly("org.xerial:sqlite-jdbc:3.49.1.0")
    // Same MySQL driver version Paper ships; used against MariaDB and MySQL in CI.
    testRuntimeOnly("com.mysql:mysql-connector-j:9.2.0")
    testImplementation("com.zaxxer:HikariCP:7.0.2")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-processing", "-Xlint:-serial"))
    }

    compileTestJava {
        options.encoding = "UTF-8"
    }

    runServer {
        // Starts a local Paper test server with the plugin: ./gradlew runServer
        minecraftVersion("26.3")
        jvmArgs("-Xms2G", "-Xmx2G")
    }

    test {
        useJUnitPlatform()
        jvmArgs("--enable-native-access=ALL-UNNAMED") // sqlite-jdbc loads a native library
        testLogging {
            events("passed", "skipped", "failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            showStandardStreams = false
        }
    }

    processResources {
        val props = mapOf("version" to version)
        inputs.properties(props)
        filesMatching("plugin.yml") {
            expand(props)
        }
    }
}
