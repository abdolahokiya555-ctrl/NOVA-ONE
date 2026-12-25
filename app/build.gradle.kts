plugins {
    id("com.android.application")
}

android {
    namespace = "com.novaone.agent"
    compileSdk = 35

    defaultConfig {
        // Unique application ID: installs as a separate app instead of updating/conflicting with older NOVA builds.
        applicationId = "com.novaone.agent.nova"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.4.0-local"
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

    // Official Google AI Edge on-device language-model runtime.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")

    // Local keyword spotting. Microphone audio is processed on-device.
    implementation("com.github.k2-fsa:sherpa-onnx:v2.0.4")
    implementation("org.apache.commons:commons-compress:1.27.1")

    testImplementation("junit:junit:4.13.2")
}
