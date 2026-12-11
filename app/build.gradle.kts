plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Número de construcción: lo pone GitHub Actions solo (1, 2, 3...)
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.luisell.bestkeyboard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.luisell.bestkeyboard"
        minSdk = 26
        targetSdk = 34
        versionCode = buildNumber
        versionName = "15.18.3 (build $buildNumber)"
        // Solo los procesadores de teléfonos reales: la app pesa menos
        ndk { abiFilters += listOf("arm64-v8a") } // solo teléfonos de 64 bits (todos los nuevos): la app pesa unos 30 MB menos
    }

    // Firma fija: así cada APK nuevo se instala ENCIMA del anterior sin borrar nada
    signingConfigs {
        create("fija") {
            storeFile = rootProject.file("app-keystore.jks")
            storePassword = "bestkeyboard"
            keyAlias = "bestkeyboard"
            keyPassword = "bestkeyboard"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("fija")
        }
        debug {
            signingConfig = signingConfigs.getByName("fija")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint { abortOnError = false; checkReleaseBuilds = true; textReport = true; textOutput = file("build/reports/lint-results-release.txt") }
    kotlinOptions {
        jvmTarget = "17"
        // La librería de la IA (ML Kit GenAI) se hizo con un Kotlin más nuevo
        freeCompilerArgs += listOf("-Xskip-metadata-version-check")
    }
}

dependencies {
    // Traducción dentro del teléfono (Google ML Kit, gratis)
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
    // Reescribir formal con la IA de Google dentro del teléfono (Gemini Nano, sin internet)
    implementation("com.google.mlkit:genai-rewriting:1.0.0-beta1")
    implementation("com.google.guava:listenablefuture:1.0")
    // Leer texto de fotos dentro del teléfono (Google ML Kit, gratis, sin internet)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // 🇨🇳 Leer chino en las capturas y escribir chino a mano
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mlkit:digital-ink-recognition:18.1.0")
    // Leer códigos de barras y QR (números de serie, MAC) sin internet
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    // Cámara dentro del teclado (CameraX de Google)
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    implementation("androidx.lifecycle:lifecycle-runtime:2.6.2")
    // Llegada y salida automáticas: geocercas de Google (gastan muy poca batería)
    implementation("com.google.android.gms:play-services-location:21.3.0")
    // 🎬 Video de fondo: comprimirlo para que vaya ligero en el teclado
    implementation("androidx.media3:media3-transformer:1.4.1")
    implementation("androidx.media3:media3-effect:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013") // las pruebas usan JSON de verdad (fuera del teléfono)
}
