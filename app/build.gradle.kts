import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystorePropertiesFile = rootProject.file("keystore.properties")

android {
    namespace = "com.example.streitpatience"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.streitpatience"
        minSdk = 26
        targetSdk = 35
        // Version wird per CI oder lokal überschrieben
        versionCode = (findProperty("VERSION_CODE") as String?)?.toIntOrNull() ?: 10000
        versionName = (findProperty("VERSION_NAME") as String?) ?: "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        viewBinding = false  // Wir verwenden keine ViewBinding (programmatische UI)
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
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

    // Self-Update: FileProvider für APK-Installation
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    // AndroidX Core
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    
    // Kotlin
    implementation("org.jetbrains.kotlin:kotlin-stdlib:1.9.22")
    
    // JSON Parsing (für version.json)
    implementation("org.json:json:20240303")
    
    // Coroutines (für UpdateManager)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    
    // Lifecycle (optional, für zukünftige ViewModel-Nutzung)
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    
    // Unit Tests
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
