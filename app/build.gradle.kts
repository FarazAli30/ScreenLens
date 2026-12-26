import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}

val wheel = file("libs/liteparse-2.23.3-3-py3-none-any.whl")

android {
    namespace = "app.screenlens"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.screenlens"
        minSdk = 30
        targetSdk = 36
        versionCode = 2
        versionName = "0.2-phase2"
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        create("release") {
            storeFile = file("release.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }
    buildTypes { release { signingConfig = signingConfigs.getByName("release") } }
    packaging { jniLibs { useLegacyPackaging = true } }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }

chaquopy {
    defaultConfig {
        version = "3.13"
        pip { install(wheel.absolutePath) }
        extractPackages("liteparse")
    }
}

val checkWheel = tasks.register("checkWheel") {
    doLast {
        check(wheel.exists()) { "Put the full LiteParse wheel at $wheel" }
        ZipFile(wheel).use { z ->
            listOf("det.onnx", "rec_latin.onnx", "runtime/libonnxruntime.so").forEach {
                check(z.getEntry("liteparse/models/ocria-nano/$it") != null) { "Wheel is missing $it" }
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(checkWheel) }

dependencies {
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.core:core:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime:2.8.7")
    implementation("androidx.savedstate:savedstate:1.2.1")
    implementation(platform("androidx.compose:compose-bom:2025.06.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
}
