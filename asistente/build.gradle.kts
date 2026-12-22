plugins {
    id("com.android.application")
}

// Firma estable: la clave vive cifrada en firma/jarvis.p12.enc y la descifra el flujo de GitHub
// con el secreto JARVIS_FIRMA_CLAVE. Sin ella se compila con la clave de depuración (no se publica).
val rutaFirma: String? = System.getenv("JARVIS_FIRMA_P12")
val claveFirma: String? = System.getenv("JARVIS_FIRMA_CLAVE")
val hayFirma = rutaFirma != null && claveFirma != null && file(rutaFirma).exists()

android {
    namespace = "com.jarvis.asistente"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.jarvis.asistente"
        minSdk = 33
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        ndk { abiFilters += listOf("arm64-v8a") }
        buildConfigField("boolean", "FIRMA_ESTABLE", hayFirma.toString())
    }

    buildFeatures { buildConfig = true }

    signingConfigs {
        create("estable") {
            if (hayFirma) {
                storeFile = file(rutaFirma!!)
                storeType = "PKCS12"
                storePassword = claveFirma
                keyAlias = "jarvis"
                keyPassword = claveFirma
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hayFirma) signingConfigs.getByName("estable") else signingConfigs.getByName("debug")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            // sherpa-onnx trae su propio ONNX Runtime (1.28.x); ambos son compatibles, se queda uno.
            pickFirsts += "**/libonnxruntime.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Para descomprimir la voz local (tar.bz2).
    implementation("org.apache.commons:commons-compress:1.28.0")
    // Detector «Jarvis» (openWakeWord con ONNX Runtime 1.28.0). sherpa-onnx trae otro ONNX Runtime
    // (1.28.2) con el mismo nombre de archivo y símbolos de otra versión, que la parte Java de 1.28.0
    // no puede usar. Por eso la compilación en CI renombra la copia del detector a libortoww.so
    // (ver compilar-jarvis.yml) y cada uno usa la suya.
    implementation(files("libs/onnxruntime-oww.aar"))
    // Voz local Piper «Dave» con sherpa-onnx; el AAR lo descarga la compilación en CI.
    implementation(files("libs/sherpa-onnx.aar"))
    // Cerebro local: Gemma 4 E2B con LiteRT-LM (etapa 4)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1")
    // Gestos con la mano (versión 2): detector de manos de MediaPipe; el modelo lo baja la compilación en CI.
    implementation("com.google.mediapipe:tasks-vision:latest.release")
}
