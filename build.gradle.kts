buildscript {
    dependencies {
        // Kotlin más nuevo que el que trae AGP 9.2 (2.2): LiteRT-LM está compilado con Kotlin 2.4.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

plugins {
    id("com.android.application") version "9.2.0" apply false
}
