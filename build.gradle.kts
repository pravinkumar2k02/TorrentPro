buildscript {
    // The Android Gradle plugin compiles Kotlin itself; this picks the Kotlin version it uses
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Optional: set build.root in local.properties to keep build output out of synced folders
val localBuildRoot: String? = rootProject.file("local.properties")
    .takeIf { it.exists() }
    ?.let { file -> java.util.Properties().apply { file.inputStream().use { load(it) } }.getProperty("build.root") }

if (localBuildRoot != null) {
    allprojects {
        layout.buildDirectory.set(file("$localBuildRoot/${project.name}"))
    }
}
