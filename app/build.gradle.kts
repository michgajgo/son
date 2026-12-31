plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.sisland.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.sisland.app"
        minSdk = 30
        targetSdk = 36
        versionCode = providers.environmentVariable("ISLAND_VERSION_CODE").orNull?.toInt() ?: 1000
        versionName = "1.0.0"
    }
    val keyPath = providers.environmentVariable("ISLAND_KEYSTORE").orNull
    val releaseKey = if (keyPath != null) signingConfigs.create("island") {
        storeFile = file(keyPath)
        storePassword = providers.environmentVariable("ISLAND_STORE_PASSWORD").get()
        keyAlias = providers.environmentVariable("ISLAND_KEY_ALIAS").get()
        keyPassword = providers.environmentVariable("ISLAND_KEY_PASSWORD").get()
    } else null
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (releaseKey != null) signingConfig = releaseKey
            else if (providers.environmentVariable("ISLAND_TEST_RELEASE").orNull == "true") {
                applicationIdSuffix = ".testrelease"
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.animation:animation-core")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.savedstate:savedstate-ktx:1.3.0")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250107")
    testImplementation("org.robolectric:robolectric:4.16.1")
}
