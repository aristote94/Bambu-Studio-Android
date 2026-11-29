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
        versionCode = 6
        versionName = "0.5.1-alpha"
        // PRoot et Ubuntu ne sont fournis que pour ARM64.
        ndk { abiFilters += "arm64-v8a" }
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
