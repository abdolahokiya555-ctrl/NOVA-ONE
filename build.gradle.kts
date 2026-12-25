buildscript {
    dependencies {
        // Match the Kotlin 2.4 metadata published by LiteRT-LM.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.0")
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
}
