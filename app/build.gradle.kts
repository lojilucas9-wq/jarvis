plugins {
    id("com.android.application")
}

android {
    namespace = "com.jarvis.pruebas"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.jarvis.pruebas"
        minSdk = 33
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // "basica": sin permisos sensibles (se instala aunque Play Protect bloquee apps con SMS o acceso a notificaciones).
    // "completa": añade el permiso de SMS y el acceso a notificaciones de las pruebas 8 y 7.
    buildFeatures { buildConfig = true }

    flavorDimensions += "permisos"
    productFlavors {
        create("basica") { dimension = "permisos" }
        create("completa") { dimension = "permisos" }
    }

    signingConfigs {
        create("pruebas") {
            val ks = System.getenv("JARVIS_KEYSTORE_PATH")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("JARVIS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("JARVIS_KEY_ALIAS")
                keyPassword = System.getenv("JARVIS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val ks = System.getenv("JARVIS_KEYSTORE_PATH")
            signingConfig = if (ks != null && file(ks).exists())
                signingConfigs.getByName("pruebas") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            // sherpa-onnx trae su propio ONNX Runtime (1.28.x); ambos son compatibles, se queda uno.
            pickFirsts += "**/libonnxruntime.so"
        }
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // Palabra clave (openWakeWord con ONNX Runtime)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
    // Voces locales (Kokoro y Piper) con sherpa-onnx; el AAR lo descarga la compilación en CI.
    implementation(files("libs/sherpa-onnx.aar"))
    implementation("org.apache.commons:commons-compress:1.28.0")
    // Reconocimiento de voz offline (Vosk)
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    // IA en el dispositivo
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1")
    implementation("com.google.mlkit:genai-prompt:1.0.0")
}
