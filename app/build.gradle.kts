plugins {
    id("com.android.application")
}

android {
    namespace = "com.novaone.agent"
    compileSdk = 35

    defaultConfig {
        // Separate package identity so this build installs alongside older NOVA-ONE versions.
        applicationId = "com.novaone.agent.standalone"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.3.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    // OkHttp is used for OpenSky-compatible realtime WebSocket transports.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Offline on-device OCR for screen understanding (bundled Latin recognizer).
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // Official Google AI Edge on-device language-model runtime.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")

    testImplementation("junit:junit:4.13.2")
    // Android stubs throw "not mocked" for org.json in local JVM unit tests.
    testImplementation("org.json:json:20240303")
}
