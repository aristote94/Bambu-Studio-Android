plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.aristote94.bambumobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.aristote94.bambumobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.5.2-alpha"
        // PRoot et Ubuntu ne sont fournis que pour ARM64.
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        // Clé de débogage FIXE versionnée (mot de passe public « android »). Sans elle, chaque build
        // GitHub Actions signe avec une clé aléatoire et Android refuse la mise à jour par-dessus
        // l'installation existante. À ne jamais utiliser pour une version publiée.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        jniLibs {
            // Les binaires PRoot doivent être extraits dans nativeLibraryDir :
            // c'est le seul emplacement où Android (targetSdk >= 29) autorise exec().
            useLegacyPackaging = true
            keepDebugSymbols += "**/*.so"
        }
    }

    lint {
        // Le rapport reste disponible en artefact CI ; un avertissement ne bloque pas le build.
        abortOnError = false
        checkReleaseBuilds = false
    }
}

// Aucune dépendance externe : framework Android + bibliothèque standard Kotlin uniquement.
dependencies {
}
