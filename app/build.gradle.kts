import java.util.Properties

// keys live in local.properties (gitignored)
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

// Release signing: CI passes SIGNING_* env vars; locally keystore/signing.properties
// (gitignored: storeFile relative to it, storePassword, keyAlias, keyPassword).
val signingFile = rootProject.file("keystore/signing.properties")
val signingProps = Properties().apply {
    signingFile.takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signingValue(env: String, key: String): String? = System.getenv(env) ?: signingProps.getProperty(key)

plugins {
    alias(libs.plugins.compose)
    alias(libs.plugins.android.application)
    alias(libs.plugins.google.services)
}

android {
    namespace = "ds.meterscanner"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // ML branch: separate package so it installs next to the Anyline build from master
        applicationId = "ds.meterscanner.ml"
        minSdk = 26
        targetSdk = 36
        // CI derives these from the git tag (v2.1.0 -> code 20100, name 2.1.0)
        versionCode = (findProperty("appVersionCode") as String?)?.toInt() ?: 3
        versionName = (findProperty("appVersionName") as String?) ?: "2.0-ml"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // without the key weather requests fail and the last known temperature is used
        val weatherAppId = System.getenv("WEATHER_APPID") ?: localProps.getProperty("weather.appid", "")
        buildConfigField("String", "WEATHER_APPID", "\"$weatherAppId\"")
    }

    val releaseStore = signingValue("SIGNING_STORE_FILE", "storeFile")
    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = signingFile.parentFile.resolve(releaseStore)
            storePassword = signingValue("SIGNING_STORE_PASSWORD", "storePassword")
            keyAlias = signingValue("SIGNING_KEY_ALIAS", "keyAlias")
            keyPassword = signingValue("SIGNING_KEY_PASSWORD", "keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        viewBinding = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    androidResources {
        noCompress += "tflite"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.02.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.activity:activity-compose:${libs.versions.activity.get()}")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:${libs.versions.lifecycle.get()}")
    implementation("io.coil-kt.coil3:coil-compose:${libs.versions.coil.get()}")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.material)

    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.litert)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.database)
    implementation(libs.firebase.storage)

    implementation(libs.koin.android)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play.services)
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    implementation(libs.timber)

    debugImplementation(libs.leakcanary)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.coroutines.test)
}
