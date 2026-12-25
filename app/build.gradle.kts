plugins {
    id("com.android.application")
}

android {
    namespace = "com.novaone.agent"
    compileSdk = 35

    defaultConfig {
        // Dedicated package ID so this standalone build installs alongside every previous NOVA app.
        applicationId = "com.novaone.standalone"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.4.5-standalone"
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
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
    implementation("com.github.k2-fsa:sherpa-onnx:v2.0.4")
    implementation("org.apache.commons:commons-compress:1.27.1")

    testImplementation("junit:junit:4.13.2")
}
