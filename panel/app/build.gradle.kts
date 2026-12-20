plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.sdm.panel"
    compileSdk = 34

    defaultConfig {
        applicationId = "org.sdm.panel"
        minSdk = 26
        targetSdk = 34
        // En GitHub cada compilación sube el número de versión; así SDM Hub sabe si hay una nueva.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()?.plus(100) ?: 2
        versionName = "0.8.0"
    }

    // Clave de depuración fija (pública a propósito) para que cada APK nuevo
    // se pueda instalar encima del anterior sin desinstalar ni perder la configuración.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("debug") }
    }

    // El editor y el script del teclado USB se comparten con SDM Hub (carpeta shared/ del repositorio).
    sourceSets["main"].assets.srcDirs("src/main/assets", "../../shared")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
// Sin dependencias: solo el SDK de Android. APK pequeño y arranque rápido.
