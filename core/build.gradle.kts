// :core — pure Kotlin/JVM. No Android dependency, on purpose.
// Everything that decides *behaviour* lives here so it can be unit-tested in
// milliseconds and reused later by a desktop/iOS client without a rewrite.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Target JVM 17 bytecode (matches the :app module) but do NOT pin a toolchain
// JDK 17: compiling with any installed JDK >= 17 works, including Android
// Studio's bundled JBR 21. Pinning jvmToolchain(17) makes Gradle fail on
// machines without a standalone JDK 17.
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api(libs.adhan)              // prayer time astronomy (Meeus algorithms, no network)
    testImplementation(libs.junit.jupiter)
}

tasks.test {
    useJUnitPlatform()
}
