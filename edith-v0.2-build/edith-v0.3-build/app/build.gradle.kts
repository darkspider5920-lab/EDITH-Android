plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.edith.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.edith.assistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.github.csukuangfj.piper-phonemize:piper-phonemize:v1.6.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.github.k2-fsa:sherpa-onnx:v2.0.1") {
        exclude(
            group = "com.github.k2-fsa.sherpa-onnx",
            module = "sherpa-onnx-jvm"
        )
    }
}
