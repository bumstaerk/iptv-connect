plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.iptvconnect.tv"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.iptvconnect.tv"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "0.5.1"
    }

    // The published builds are signed with one key, given as Gradle properties: the release
    // workflow passes them, and its owner has them in ~/.gradle/gradle.properties. Without
    // them, a build gets this computer's debug key.
    val signingKeystore = providers.gradleProperty("iptvConnectKeystore").orNull
    if (signingKeystore != null) {
        signingConfigs.create("release") {
            storeFile = file(signingKeystore)
            storePassword = providers.gradleProperty("iptvConnectStorePassword").get()
            keyAlias = providers.gradleProperty("iptvConnectKeyAlias").get()
            keyPassword = providers.gradleProperty("iptvConnectKeyPassword").get()
        }
    }

    buildTypes {
        release {
            signingConfig =
                signingConfigs.getByName(if (signingKeystore != null) "release" else "debug")
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxParallelForks = 4 }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.tv.material)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.mockwebserver)
}
