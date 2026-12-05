plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.voleystream.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.voleystream.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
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
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    // Cámara + Transmisión RTMP + Overlay del marcador sobre video
    implementation("com.github.pedroSG94.RootEncoder:library:2.4.7")

    // Mini servidor web local para el control remoto desde el 2do teléfono
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    // Generador de código QR en pantalla
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
}
