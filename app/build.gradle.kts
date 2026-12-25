import java.util.Properties

plugins {
    id("com.android.application")
}

val keystorePropertiesFile = rootProject.file("keystore.properties")

// Domain für die Join-Links (App Links, Feature „Partie teilen“).
// TODO Vor produktiver Nutzung ersetzen: Die Domain muss HTTPS ausliefern
// und unter /.well-known/assetlinks.json die Verknüpfung zu dieser App
// deklarieren (Vorlage und Anleitung: docs/join-link/README.md).
// Derselbe Wert speist den Manifest-Placeholder und BuildConfig.JOIN_LINK_HOST.
val joinLinkHost = "join.streitpatience.example.org"

android {
    namespace = "com.example.streitpatience"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.streitpatience"
        minSdk = 26
        targetSdk = 35
        // Version wird per CI oder lokal überschrieben
        versionCode = (findProperty("VERSION_CODE") as String?)?.toIntOrNull() ?: 10000
        versionName = (findProperty("VERSION_NAME") as String?) ?: "1.0.0"
        manifestPlaceholders["joinLinkHost"] = joinLinkHost
        buildConfigField("String", "JOIN_LINK_HOST", "\"$joinLinkHost\"")
    }

    buildFeatures {
        viewBinding = false  // Wir verwenden keine ViewBinding (programmatische UI)
        // Self-Update: FileProvider für APK-Installation
        buildConfig = true
    }

    testOptions {
        // android.util.Log ist in Unit-Tests nicht gemockt – default-Werte
        // zurückgeben statt RuntimeException (Game.kt loggt per Log.d)
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                val props = Properties().apply { load(keystorePropertiesFile.inputStream()) }
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}

dependencies {
    // AndroidX Core
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.appcompat:appcompat:1.8.0")

    // Coroutines (für UpdateManager)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // Lifecycle (optional, für zukünftige ViewModel-Nutzung)
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")

    // Unit Tests
    testImplementation("junit:junit:4.13.2")
    // org.json: Android liefert es im Framework mit; für lokale Unit-Tests
    // (JVM) muss es explizit auf dem Test-Classpath liegen.
    testImplementation("org.json:json:20261213")
}
