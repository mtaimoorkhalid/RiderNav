import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The Mapbox token lives in local.properties (not committed) or the MAPBOX_ACCESS_TOKEN
// environment variable, and is injected as the mapbox_access_token string resource.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val mapboxAccessToken: String = localProperties.getProperty("MAPBOX_ACCESS_TOKEN")
    ?: providers.environmentVariable("MAPBOX_ACCESS_TOKEN").orNull
    ?: ""
if (mapboxAccessToken.isBlank()) {
    logger.warn("MAPBOX_ACCESS_TOKEN is missing. Add it to local.properties.")
}

android {
    namespace = "com.example.ridernav"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.ridernav"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        resValue("string", "mapbox_access_token", mapboxAccessToken)
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    // Two apps from one codebase: Lab is the rider's own (ride recording and
    // experiments, keeps the original app id and its data); stable is for others, without them.
    flavorDimensions += "edition"
    productFlavors {
        create("lab") {
            dimension = "edition"
            buildConfigField("boolean", "RECORD_RIDES", "true")
        }
        create("stable") {
            dimension = "edition"
            applicationIdSuffix = ".stable"
            buildConfigField("boolean", "RECORD_RIDES", "false")
        }
    }

    buildFeatures {
        compose = true
        resValues = true
        buildConfig = true
    }
}

dependencies {
    // Mapbox navigation, map controls, instructions, and voice
    implementation("com.mapbox.navigationcore:android-ndk27:3.32.1")
    implementation("com.mapbox.navigationcore:ui-maps-ndk27:3.32.1")
    implementation("com.mapbox.navigationcore:tripdata-ndk27:3.32.1")
    implementation("com.mapbox.navigationcore:voice-ndk27:3.32.1")

    // Android and Compose
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    // Tests and previews
    testImplementation(libs.junit)
    // Real org.json for unit tests (Android's copy is a stub off-device)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}