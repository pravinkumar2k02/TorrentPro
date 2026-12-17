import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.torrentpro.app"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.torrentpro.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "2.2.0"

        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64"))
        }
    }

    signingConfigs {
        // Updates only install over an existing copy when signed with the same key, so release
        // builds need signing.* in local.properties pointing at that key.
        localProperties.getProperty("signing.store")?.let { store ->
            create("release") {
                storeFile = file(store)
                storePassword = localProperties.getProperty("signing.storePassword")
                keyAlias = localProperties.getProperty("signing.keyAlias")
                keyPassword = localProperties.getProperty("signing.keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
        }
    }

    // Lets the stream server run in tests on the computer, where android.util.Log does nothing
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

// Never fall back to the computer's debug key: it differs between computers, and a release signed
// with a different key fails on phones with "App not installed".
tasks.matching { it.name == "packageRelease" }.configureEach {
    val hasKey = localProperties.getProperty("signing.store") != null
    doFirst {
        check(hasKey) {
            "No release signing key. Set signing.store, signing.storePassword, signing.keyAlias " +
                "and signing.keyPassword in local.properties."
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi"
        )
    }
}

dependencies {
    implementation(libs.coroutines.android)
    implementation(libs.core.ktx)

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    debugImplementation(libs.compose.ui.tooling)

    // Torrent engine, with native code for every processor type
    implementation(libs.libtorrent4j)
    implementation(libs.libtorrent4j.arm)
    implementation(libs.libtorrent4j.arm64)
    implementation(libs.libtorrent4j.intel32)
    implementation(libs.libtorrent4j.intel64)

    // Video playback
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.common)

    testImplementation(libs.junit)
}
