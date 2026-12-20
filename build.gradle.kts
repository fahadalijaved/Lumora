buildscript {
    // AGP 9 brings Kotlin 2.2.10; Compose (M3 Expressive) wants a newer one.
    dependencies { classpath(libs.kotlin.gradle.plugin) }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
