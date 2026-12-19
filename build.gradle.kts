buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        // AGP 9.5 has built-in Kotlin with KGP 2.2.10 by default; pin a newer one
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.get()}")
    }
}

plugins {
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.google.services) apply false
}
