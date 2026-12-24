# Streitpatience - AGENTS.md

> **Projekt:** Android-Kartenspiel Streitpatience (2-Spieler)
> **Ziel:** Voll funktionsfähige Android-App mit Selbst-Update, korrekter Spiel-Logik und guter UX
> **Standort:** `G:\Software Development\Streitpassions`
> **Git-Repo:** Lokales Repository mit initialem Commit

---

## 📋 Projekt-Übersicht

### 🎯 Zielgruppe & Plattform
- **Plattform:** Android
- **Ziel-SDK:** API 35 (Android 15)
- **Min-SDK:** **API 26 (Android 8.0 Oreo)** ✅
- **Sprache:** Kotlin (100%)
- **Architektur:** Single-Activity mit Custom View (kein Jetpack Compose)

### 🖼️ UI-Konvention
- **Spielbrett:** Custom View mit Canvas-Zeichnung (`GameView` und Layout-Varianten) – immer programmatisch, kein XML-Layout für das Spielfeld selbst.
- **Neben-Screens (Startmenü, Einstellungen, Splash, Dialoge):** XML-Layouts in `res/layout/` verwenden, Zugriff per `findViewById`. ViewBinding bleibt projektweit deaktiviert (`viewBinding = false`).
- **Kein Jetpack Compose.**

### 🏗️ Projektstruktur (geplant)
```
Streitpassions/
├── .git/
├── .github/
│   └── workflows/
│       └── release.yml          # CI/CD für Releases
├── app/
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/com/example/streitpatience/
│   │   │   │   ├── Game.kt             # Spiel-Logik
│   │   │   │   ├── GameView.kt         # Custom View für Darstellung
│   │   │   │   ├── MainActivity.kt     # Entry Point
│   │   │   │   ├── update/
│   │   │   │   │   ├── ReleaseInfo.kt   # Release-Metadaten
│   │   │   │   │   └── UpdateManager.kt # Selbst-Update-Logik
│   │   │   │   └── MoveHistory.kt      # (geplant) Rückgängig-Funktion
│   │   │   ├── res/
│   │   │   │   ├── layout/
│   │   │   │   │   └── activity_main.xml
│   │   │   │   ├── values/
│   │   │   │   │   ├── strings.xml      # App-Strings + Update-Strings
│   │   │   │   │   ├── colors.xml       # Farbdefinitionen
│   │   │   │   │   └── styles.xml       # Stile
│   │   │   │   ├── drawable/
│   │   │   │   │   └── (Kartengrafiken) # (geplant)
│   │   │   │   ├── xml/
│   │   │   │   │   └── file_paths.xml   # FileProvider-Konfiguration
│   │   │   │   └── raw/
│   │   │   │       └── (Sound-Dateien)  # (geplant)
│   │   │   └── AndroidManifest.xml
│   │   └── test/
│   │       └── java/com/example/streitpatience/
│   │           └── GameTest.kt          # (geplant) Unit-Tests
│   ├── build.gradle.kts                # Module Build
│   └── proguard-rules.pro
├── build.gradle.kts                    # Project Build
├── gradle.properties
├── settings.gradle.kts
├── TODO.md                              # Aufgabenliste
├── AGENTS.md                            # Diese Datei
└── README.md                            # (geplant) Projekt-Dokumentation
```

---

## 🛠️ Build-Konfiguration

### Gradle-Einstellungen

#### `settings.gradle.kts`
```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "Streitpassions"
include(":app")
```

#### `build.gradle.kts` (Project-Level)
```kotlin
plugins {
    id("com.android.application") version "8.5.0" apply false
    id("org.jetbrains.kotlin.android") version "1.9.22" apply false
}
```

#### `gradle.properties`
```properties
# Kotlin
kotlin.code.style=official
kotlin.version=1.9.22

# Android
android.useAndroidX=true

# Build
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
org.gradle.parallel=true
org.gradle.caching=true
org.gradle.daemon=true

# Version (wird per CI überschrieben)
VERSION_NAME=1.0.0
VERSION_CODE=10000
```

#### `app/build.gradle.kts`
```kotlin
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
    }

    buildFeatures {
        viewBinding = false  // Keine ViewBinding; Zugriff per findViewById (siehe UI-Konvention)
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
    
    // Coroutines (für UpdateManager)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    
    // Lifecycle (optional, für zukünftige ViewModel-Nutzung)
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    
    // Unit Tests
    testImplementation("junit:junit:4.13.2")
    // org.json: Android liefert es im Framework mit; nur für lokale Unit-Tests nötig
    testImplementation("org.json:json:20240303")
}
```

### `proguard-rules.pro` (Standard)
```pro
# AndroidX
-dontwarn androidx.**
-keep class androidx.** { *; }

# Kotlin
-keep class kotlin.Metadata { *; }
-keep class kotlin.** { *; }
-keep interface kotlin.** { *; }

# R-Klassen
-keep class **.R$* { *; }

# View-Klassen (für GameView)
-keep class com.example.streitpatience.** { *; }
```

---

## 🔧 AndroidManifest.xml

**Wichtig:** Alle Berechtigungen und Konfigurationen für Self-Update und Hochformat.

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">

    <!-- App-Name -->
    <application
        android:allowBackup="true"
        android:dataExtractionRules="@xml/data_extraction_rules"
        android:fullBackupContent="@xml/backup_rules"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:supportsRtl="true"
        android:theme="@style/Theme.Streitpassions"
        tools:targetApi="31">

        <!-- Main Activity - HOCHFORMAT ✅ -->
        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:screenOrientation="portrait"
            android:configChanges="orientation|screenSize|keyboardHidden">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <!-- FileProvider für Self-Update -->
        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.fileprovider"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/file_paths" />
        </provider>

    </application>

    <!-- ========== BERECHTIGUNGEN ========== -->
    
    <!-- Self-Update: Internet & Netzwerk -->
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    
    <!-- Self-Update: APK-Installation -->
    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />

    <!-- ========== KONFIGURATION ========== -->
    <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35" />

</manifest>
```

---

## 📁 Ressourcen-Dateien

### `res/values/strings.xml`
```xml
<resources>
    <!-- App -->
    <string name="app_name">Streitpatience</string>
    
    <!-- Game -->
    <string name="game_rot_turn">Rot ist am Zug</string>
    <string name="game_schwarz_turn">Schwarz ist am Zug</string>
    <string name="game_rot_wins">Rot gewinnt! Tippen für neues Spiel</string>
    <string name="game_schwarz_wins">Schwarz gewinnt! Tippen für neues Spiel</string>
    <string name="game_draw">Unentschieden! Tippen für neues Spiel</string>
    
    <!-- Update -->
    <string name="update_checking">Prüfe auf Updates...</string>
    <string name="update_available">Update verfügbar: %s</string>
    <string name="update_download">Lade Update herunter: %d%%</string>
    <string name="update_ready">Update bereit zur Installation</string>
    <string name="update_install">Installieren</string>
    <string name="update_later">Später</string>
    <string name="update_close">Schließen</string>
    
    <!-- Errors -->
    <string name="update_error_offline">Keine Internetverbindung</string>
    <string name="update_error_host">Server nicht erreichbar</string>
    <string name="update_error_timeout">Zeitüberschreitung beim Laden</string>
    <string name="update_error_generic">Update-Prüfung fehlgeschlagen</string>
    <string name="update_error_sha256">Integritätsprüfung fehlgeschlagen (SHA256 stimmt nicht)</string>
    <string name="update_error_download">Download fehlgeschlagen</string>
</resources>
```

### `res/values/colors.xml`
```xml
<resources>
    <!-- Spiel-Farben -->
    <color name="table_color">#185C3C</color>  <!-- Dunkles Grün -->
    <color name="card_background_red">#A52028</color>    <!-- Rot (für Spieler 0) -->
    <color name="card_background_black">#1C1C22</color>  <!-- Schwarz (für Spieler 1) -->
    <color name="card_face_up">#FFFFFF</color>  <!-- Weiß (für aufgedeckte Karten) -->
    <color name="card_text_red">#C8141E</color>   <!-- Herz/Karo -->
    <color name="card_text_black">#000000</color> <!-- Kreuz/Pik -->
    
    <!-- UI -->
    <color name="slot_border">#FFFFFF99</color>  <!-- Slot-Umrandung -->
    <color name="highlight_valid">#00FF0080</color>  <!-- Gültiges Ziel -->
    <color name="text_white">#FFFFFF</color>
    <color name="text_gray">#808080</color>
</resources>
```

### `res/xml/file_paths.xml` (für FileProvider)
```xml
<?xml version="1.0" encoding="utf-8"?>
<paths>
    <!-- Download-Ordner für APKs -->
    <external-files-path name="downloads" path="Download/" />
</paths>
```

---

## 🔄 Self-Update-System (inspiriert von jin-gonzu/Sodoku-App)

### Versionierungsschema
- **Tag-Format:** `v<Major>.<Minor>.<Patch>` oder `v<Major>.<Minor>` (z. B. `v1.0.0`, `v0.1`); Suffix erlaubt (`v0.1-rc1`). Fehlt der Patch, zählt er als 0.
- **Version-Code:** `Major * 10000 + Minor * 100 + Patch` (z. B. `v1.2.3` → `10203`, `v0.1` → `100`); nur für Minor < 100 und Patch < 100 eindeutig – die CI weist solche Tags ab (Issue #27)
- **Version-Name:** `Major.Minor[.Patch]` (z. B. `1.0.0`, `0.1`)

### GitHub Actions Workflow (`.github/workflows/release.yml`)
```yaml
name: Release APK

on:
  push:
    tags: ['v*']
  workflow_dispatch:
    inputs:
      tag:
        description: 'Tag/Ref des Releases (z. B. v1.0.0 oder v0.1)'
        required: false
        type: string
        default: ''

jobs:
  build:
    runs-on: ubuntu-latest
    permissions:
      contents: write
    steps:
      - name: Release-Tag bestimmen
        id: tag
        env:
          INPUT_TAG: ${{ github.event.inputs.tag }}
        run: |
          if [ -n "$INPUT_TAG" ]; then
            echo "name=$INPUT_TAG" >> "$GITHUB_OUTPUT"
          else
            echo "name=${GITHUB_REF#refs/tags/}" >> "$GITHUB_OUTPUT"
          fi

      - name: Code auschecken
        uses: actions/checkout@v5
        with:
          ref: ${{ steps.tag.outputs.name }}

      - name: Java installieren
        uses: actions/setup-java@v5
        with:
          distribution: temurin
          java-version: '17'

      - name: Gradlew ausführbar machen
        run: chmod +x gradlew

      - name: Signierung vorbereiten
        run: |
          echo "${{ secrets.KEYSTORE_BASE64 }}" | base64 -d > boulder-release.keystore
          cat > keystore.properties <<EOF
          storeFile=boulder-release.keystore
          storePassword=${{ secrets.KEYSTORE_PASSWORD }}
          keyAlias=${{ secrets.KEY_ALIAS }}
          keyPassword=${{ secrets.KEY_PASSWORD }}
          EOF

      - name: Version aus Tag parsen
        id: version
        env:
          TAG: ${{ steps.tag.outputs.name }}
        run: |
          VERSION=$(echo "$TAG" | sed 's/^v//; s/-.*//')
          VERSION_CODE=$(echo "$VERSION" | awk -F. '{ printf "%d%02d%02d", $1, $2, ($3 == "" ? 0 : $3) }')
          VERSION_CODE=$((10#$VERSION_CODE))
          echo "tag=$TAG" >> "$GITHUB_OUTPUT"
          echo "version=$VERSION" >> "$GITHUB_OUTPUT"
          echo "version_code=$VERSION_CODE" >> "$GITHUB_OUTPUT"

      - name: Release-APK bauen
        run: ./gradlew assembleRelease -PversionCode=${{ steps.version.outputs.version_code }} -PversionName=${{ steps.version.outputs.version }}

      - name: version.json erzeugen
        env:
          TAG_NAME: ${{ steps.version.outputs.tag }}
          VERSION_NAME: ${{ steps.version.outputs.version }}
          VERSION_CODE: ${{ steps.version.outputs.version_code }}
        run: |
          APK=$(ls app/build/outputs/apk/release/*.apk)
          SHA=$(sha256sum "$APK" | cut -d' ' -f1)
          APK_NAME=$(basename "$APK")
          printf '{"tag":"%s","versionName":"%s","versionCode":%d,"sha256":"%s","apk":"%s"}\n' \
            "$TAG_NAME" "$VERSION_NAME" "$VERSION_CODE" "$SHA" "$APK_NAME" > version.json

      - name: Release erstellen
        uses: softprops/action-gh-release@v2
        with:
          tag_name: ${{ steps.version.outputs.tag }}
          name: ${{ steps.version.outputs.tag }}
          body: |
            **Streitpatience ${{ steps.version.outputs.version }}**
            
            - Release Datum: $(date +%Y-%m-%d)
            - APK: [Download](${{ steps.version.outputs.tag }}/$APK_NAME)
            - SHA256: $SHA
          files: |
            app/build/outputs/apk/release/*.apk
            version.json
```

### ReleaseInfo.kt
```kotlin
package com.example.streitpatience.update

import org.json.JSONObject
import java.security.MessageDigest

/**
 * Metadaten eines GitHub-Releases, wie sie die CI in `version.json` ablegt.
 * Reine Datenklasse – ohne Android-Abhängigkeiten, damit sie in Unit-Tests läuft.
 */
data class ReleaseInfo(
    val tag: String,
    val versionName: String,
    val versionCode: Long,
    val sha256: String,
    val apkName: String
) {
    companion object {
        const val REPO = "[DEIN_GITHUB_USERNAME]/Streitpassions"
        const val VERSION_JSON_URL = "https://github.com/$REPO/releases/latest/download/version.json"

        fun apkUrl(apkName: String) = "https://github.com/$REPO/releases/latest/download/$apkName"

        /** Parst den Inhalt von `version.json` (org.json). */
        fun parse(json: String): ReleaseInfo {
            val o = JSONObject(json)
            return ReleaseInfo(
                tag = o.getString("tag"),
                versionName = o.getString("versionName"),
                versionCode = o.getLong("versionCode"),
                sha256 = o.getString("sha256").lowercase(),
                apkName = o.getString("apk")
            )
        }

        /** true, wenn das Remote-Release einen höheren versionCode hat. */
        fun isNewer(remoteVersionCode: Long, currentVersionCode: Long): Boolean =
            remoteVersionCode > currentVersionCode

        /** SHA256 als lowercase-Hex. */
        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
```

### UpdateManager.kt
```kotlin
package com.example.streitpatience.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/**
 * Self-Update gegen GitHub Releases:
 * - Prüft beim Start, ob ein neuerer Release existiert
 * - Lädt die APK per DownloadManager
 * - Verifiziert SHA256 gegen version.json
 * - Installiert über FileProvider (REQUEST_INSTALL_PACKAGES vorausgesetzt)
 */
class UpdateManager(
    private val context: Context,
    private val scope: CoroutineScope
) {
    sealed interface UiState {
        data object Idle : UiState
        data object Checking : UiState
        data class Available(val info: ReleaseInfo) : UiState
        data class Downloading(val info: ReleaseInfo, val progress: Int) : UiState
        data class ReadyToInstall(val info: ReleaseInfo, val file: File) : UiState
        data class Error(val message: String) : UiState
    }

    private val _state = kotlinx.coroutines.flow.MutableStateFlow<UiState>(UiState.Idle)
    val state: kotlinx.coroutines.flow.StateFlow<UiState> = _state

    private var downloadId: Long = -1L
    private var downloadFile: File? = null
    private var downloadInfo: ReleaseInfo? = null
    private var progressJob: Job? = null
    private var receiver: BroadcastReceiver? = null
    private var pendingInstall: File? = null

    companion object {
        private const val TAG = "UpdateManager"
        private const val APK_FILE_NAME = "update.apk"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }

    /** Startet die Update-Prüfung (manuell oder beim App-Start). */
    fun checkForUpdate() {
        when (_state.value) {
            is UiState.Checking, is UiState.Downloading -> return
            else -> {}
        }
        scope.launch {
            _state.value = UiState.Checking
            try {
                if (!isOnline()) {
                    _state.value = UiState.Error(context.getString(R.string.update_error_offline))
                    return@launch
                }
                val json = fetchVersionJson()
                val info = ReleaseInfo.parse(json)
                _state.value = if (ReleaseInfo.isNewer(info.versionCode, currentVersionCode())) {
                    UiState.Available(info)
                } else {
                    UiState.Idle
                }
            } catch (e: Exception) {
                Log.e(TAG, "Update-Prüfung fehlgeschlagen", e)
                _state.value = UiState.Error(userMessage(e))
            }
        }
    }

    /** Lädt die APK des übergebenen Releases. */
    fun startDownload(info: ReleaseInfo) {
        // Guard gegen Doppel-Download (Fix für Issue #39 der Sodoku-App)
        when (_state.value) {
            is UiState.Checking, is UiState.Downloading -> return
            else -> {}
        }
        scope.launch {
            try {
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                val file = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                    APK_FILE_NAME
                )
                if (file.exists()) file.delete()

                val request = DownloadManager.Request(Uri.parse(ReleaseInfo.apkUrl(info.apkName)))
                    .setMimeType(APK_MIME_TYPE)
                    .setTitle("Streitpatience-Update ${info.versionName}")
                    .setDescription("Version ${info.versionName} (${info.tag})")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalFilesDir(
                        context, Environment.DIRECTORY_DOWNLOADS, APK_FILE_NAME
                    )
                downloadId = dm.enqueue(request)
                downloadFile = file
                downloadInfo = info
                registerCompletionReceiver()
                _state.value = UiState.Downloading(info, 0)
                startProgressPolling(dm)
            } catch (e: Exception) {
                Log.e(TAG, "Download konnte nicht gestartet werden", e)
                _state.value = UiState.Error(userMessage(e))
            }
        }
    }

    /** Startet die Installation. */
    fun install(file: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            pendingInstall = file
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        }
        launchInstallIntent(file)
    }

    /** Wird aus Activity.onResume gerufen. */
    fun tryInstallPending() {
        val file = pendingInstall ?: return
        if (context.packageManager.canRequestPackageInstalls()) {
            pendingInstall = null
            launchInstallIntent(file)
        }
    }

    /** Schließt Dialog. */
    fun dismiss() {
        when (_state.value) {
            is UiState.Checking, is UiState.Downloading -> {}
            else -> _state.value = UiState.Idle
        }
    }

    private fun launchInstallIntent(file: File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun downloadManager(): DownloadManager =
        context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun userMessage(e: Throwable): String = when (e) {
        is UnknownHostException -> context.getString(R.string.update_error_host)
        is SocketTimeoutException -> context.getString(R.string.update_error_timeout)
        else -> e.message ?: context.getString(R.string.update_error_generic)
    }

    private suspend fun fetchVersionJson(): String = withContext(Dispatchers.IO) {
        val conn = URL(ReleaseInfo.VERSION_JSON_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        conn.instanceFollowRedirects = true
        conn.requestMethod = "GET"
        conn.setRequestProperty("Accept", "application/json")
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code für ${ReleaseInfo.VERSION_JSON_URL}")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun registerCompletionReceiver() {
        unregisterReceiver()
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id == downloadId) scope.launch { handleDownloadFinished() }
            }
        }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(r, filter)
        }
        receiver = r
    }

    private fun unregisterReceiver() {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
    }

    private fun startProgressPolling(dm: DownloadManager) {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val current = _state.value
                if (current !is UiState.Downloading) break
                val query = DownloadManager.Query().setFilterById(downloadId)
                dm.query(query).use { cursor ->
                    if (cursor.moveToFirst()) {
                        val status = cursor.getInt(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                        )
                        if (status == DownloadManager.STATUS_PENDING ||
                            status == DownloadManager.STATUS_RUNNING ||
                            status == DownloadManager.STATUS_PAUSED
                        ) {
                            val total = cursor.getLong(
                                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                            )
                            val done = cursor.getLong(
                                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                            )
                            val progress = if (total > 0) {
                                (done * 100 / total).toInt().coerceIn(0, 100)
                            } else 0
                            _state.value = UiState.Downloading(current.info, progress)
                        }
                    }
                }
                delay(500)
            }
        }
    }

    private suspend fun handleDownloadFinished() {
        if (_state.value !is UiState.Downloading) return
        progressJob?.cancel()
        val info = downloadInfo ?: return
        try {
            val dm = downloadManager()
            val query = DownloadManager.Query().setFilterById(downloadId)
            dm.query(query).use { cursor ->
                if (!cursor.moveToFirst()) throw IOException("Download $downloadId nicht gefunden")
                val status = cursor.getInt(
                    cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                )
                if (status != DownloadManager.STATUS_SUCCESSFUL) {
                    throw IOException("Download fehlgeschlagen (Status $status)")
                }
            }
            val file = downloadFile ?: throw IOException("Zieldatei unbekannt")
            if (!file.exists()) throw IOException("APK-Datei fehlt nach dem Download")
            verifySha256(info, file)
        } catch (e: Exception) {
            Log.e(TAG, "Download/Verifikation fehlgeschlagen", e)
            downloadFile?.delete()
            _state.value = UiState.Error(userMessage(e))
        } finally {
            unregisterReceiver()
        }
    }

    private suspend fun verifySha256(info: ReleaseInfo, file: File) {
        val actual = withContext(Dispatchers.IO) {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
        if (actual.equals(info.sha256, ignoreCase = true)) {
            _state.value = UiState.ReadyToInstall(info, file)
        } else {
            Log.e(TAG, "SHA256 stimmt nicht: erwartet ${info.sha256}, erhalten $actual")
            file.delete()
            _state.value = UiState.Error("Integritätsprüfung fehlgeschlagen (SHA256 stimmt nicht)")
        }
    }

    @Suppress("DEPRECATION")
    private fun currentVersionCode(): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
    }
}
```

---

## 📋 Checks für Worker

| Art der Änderung | Befehl |
|------------------|--------|
| Kotlin-Logik | `./gradlew compileDebugKotlin` |
| UI | `./gradlew compileDebugKotlin` |
| Änderung mit Test | `./gradlew testDebugUnitTest --tests "<Klasse>"` |
| große Umbauten | `./gradlew assembleDebug` |

> **Regel:** kleinster Check, der die Änderung abdeckt, nie blind der Vollbuild für eine Zeilenänderung.

---

## 🔨 Nützliche Befehle & Workflows

### Gradle-Befehle
```bash
# Projekt synchronisieren
./gradlew --refresh-dependencies

# Debug-APK bauen
./gradlew assembleDebug

# Release-APK bauen (ohne Signierung)
./gradlew assembleRelease

# Release-APK mit Signierung bauen
./gradlew assembleRelease -PversionCode=10000 -PversionName=1.0.0

# Tests ausführen
./gradlew testDebugUnitTest

# Lint-Checks ausführen
./gradlew lintDebug

# APK installieren (ADB)
adb install app/build/outputs/apk/debug/app-debug.apk

# Geräteliste anzeigen
adb devices

# Logcat anzeigen
adb logcat | grep -i "Streitpatience\|UpdateManager"
```

### Git-Befehle
```bash
# Neuer Branch erstellen
git checkout -b feature/update-manager

# Änderungen committen
git add .
git commit -m "Feat: UpdateManager implementiert"

# Branch pushen
git push origin feature/update-manager

# Pull Request erstellen (nach push)
# -> Auf GitHub: PR von feature/update-manager nach main

# Release-Tag erstellen
git tag -a v1.0.0 -m "Release 1.0.0"
git push origin v1.0.0

# Version anpassen (manuell)
./gradlew assembleRelease -PversionCode=10001 -PversionName=1.0.1
```

### Keystore erstellen (für Release-Signierung)
```bash
# Keystore generieren (1x pro Projekt)
keytool -genkeypair -v -keystore boulder-release.keystore \
    -alias Streitpassions \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -storepass [PASSWORD] \
    -keypass [PASSWORD] \
    -dname "CN=Max Do, OU=Streitpassions, O=Example, L=Berlin, ST=Berlin, C=DE"

# In GitHub Secrets speichern:
# KEYSTORE_BASE64: base64 boulder-release.keystore
# KEYSTORE_PASSWORD: [PASSWORD]
# KEY_ALIAS: Streitpassions
# KEY_PASSWORD: [PASSWORD]
```

---

## 🎯 Build-Hinweise

### 1. **Self-Update funktionsfähig machen**
- ✅ `INTERNET` und `ACCESS_NETWORK_STATE` Berechtigungen in Manifest
- ✅ `REQUEST_INSTALL_PACKAGES` Berechtigung in Manifest
- ✅ FileProvider in Manifest und `file_paths.xml` konfigurieren
- ✅ GitHub Secrets für Keystore hinterlegen
- ✅ GitHub Actions Workflow anpassen (REPO-Name ändern)

### 2. **Hochformat erzwingen**
- ✅ `android:screenOrientation="portrait"` in `MainActivity`
- ✅ `configChanges` für rotation in Manifest

### 3. **Versionierung**
- Version-Code: `Major * 10000 + Minor * 100 + Patch` (fehlender Patch zählt als 0); Minor und Patch müssen < 100 sein – die CI weist Tags mit Minor/Patch >= 100 ab, da die Codes sonst kollidieren würden (Issue #27)
- Beispiele: `v1.2.3` → `10203`, `v0.1` → `100`
- Git-Tags: `v0.1`, `v1.0.0`, `v1.0.1`, etc. (Format `vX.Y` oder `vX.Y.Z`)

### 4. **Proguard/R8**
- Für Release-Builds aktiviert
- Standard-Regeln für AndroidX und Kotlin
- Eigene Regeln bewusst minimal (Issue #27): keine blanket-keeps mehr – die Standard-Regeln decken Manifest-Komponenten, Parcelable-CREATOR und Enums ab; die App nutzt keine Reflection (vgl. `app/proguard-rules.pro`)

### 5. **Abhängigkeiten**
- **Kotlin:** 1.9.22
- **AndroidX:** Aktuelle stabile Versionen
- **Coroutines:** Für asynchrone Update-Prüfung
- **JSON:** org.json für version.json Parsing

---

## 📚 Referenzen & Links

### Inspiration
- **Sodoku-App:** [jin-gonzu/Sodoku-App](https://github.com/jin-gonzu/Sodoku-App)
  - Selbst-Update-Mechanismus
  - GitHub Actions für Releases
  - SHA256-Verifizierung

### Android-Dokumentation
- [DownloadManager](https://developer.android.com/reference/android/app/DownloadManager)
- [FileProvider](https://developer.android.com/reference/androidx/core/content/FileProvider)
- [Request Install Packages](https://developer.android.com/reference/android/Manifest.permission#REQUEST_INSTALL_PACKAGES)
- [Versionierung](https://developer.android.com/studio/publish/versioning)
- [Signieren von Apps](https://developer.android.com/studio/publish/app-signing)

### GitHub Actions
- [Softprops Action GH-Release](https://github.com/softprops/action-gh-release)
- [Setup Java](https://github.com/actions/setup-java)

---

## 🔄 Aktualisierungen

| Datum | Änderung | Verantwortlich |
|-------|----------|----------------|
| [Datum] | AGENTS.md erstellt | Mistral Vibe |
| [Datum] | Self-Update-System integriert | Mistral Vibe |
| [Datum] | Hochformat festlegen | Mistral Vibe |
| [Datum] | minSdk = 26 festlegen | Mistral Vibe |
| 2026-12-12 | Tag-Formate `vX.Y` und `vX.Y.Z` erlaubt (release.yml + Doku); Patch fehlt ⇒ 0 | Mistral Vibe |
| 2026-12-13 | UI-Konvention präzisiert: Spielbrett = Custom View/Canvas (programmatisch), Neben-Screens (Startmenü, Settings, Splash, Dialoge) = XML-Layouts mit `findViewById`; ViewBinding bleibt deaktiviert | Mistral Vibe |
| 2026-12-23 | Online-Multiplayer: neues JVM-Modul `server/` (TCP-Relay mit Räumen, `server/README.md` für Pi-3-Deployment + TLS/Internet-Phase); App-seitig `GameConnection`-Interface + `TcpGameConnection`, Lobby-Typen in `MultiplayerProtocol`, `connectOnline()` im `MultiplayerManager`, Online-Dialog im Startmenü, `network_security_config.xml` (Cleartext nur LAN-Phase) | Mistral Vibe |
| 2026-12-24 | Remis- und KI-Simulations-Erkenntnisse als Projekt-Notiz dokumentiert | Mistral Vibe |
| 2026-12-24 | EASY-Feinschliff-Messkampagne: Fortschrittsdiagnose (ProgressClassifier, onActionChosen-Hook, AiDiagnosisRecorder) gebaut; Hebel (Streit, Slot-Filter, 6 AiConfig-Varianten, Klassenpool) gemessen und dokumentiert; Policy unverändert (byte-identisch mit 8f809ca) | Mistral Vibe |
| 2026-12-24 | Bluetooth-Multiplayer vollständig entfernt (Transport nur noch TCP/Online); master (KI-Refactoring, EXPERTE, Remis bei Dreifachwiederholung) in `feature/online-multiplayer` gemergt | Mistral Vibe |

---

## 📝 Notizen

- **Regeln:** Werden später konkretisiert (Hausregeln des Nutzers)
- **Querformat:** Erstmal nur Hochformat, später optional
- **Self-Update:** ✅ Soll implementiert werden
- **minSdk:** ✅ API 26 (Android 8.0)

### Remis- und KI-Simulations-Erkenntnisse (2026-12-24)

- **Remis-Regel nicht zur Ergebnis-Kosmetik abschalten:** Die dritte vollständige Stellung öffnet bei Menschen einen Dialog; Ablehnen setzt den Wiederholungszähler auf 0, KI-vs-KI nimmt automatisch an. Echte Sackgassen und vermeidbare KI-Schleifen können gemischt vorkommen.
- **Simulationsfenster:** Standard bleibt 150 Aktionen, `easy-long.sh` derzeit 300. Bei 1000 Aktionen und 100 Seeds ergab EASY/EASY 42 Siege, 51 `REMIS`, 7 `LIMIT`. HARD/EASY in beiden Seitenversionen (200 Partien) ergab 169 HARD-Siege, 9 EASY-Siege, 20 `REMIS`, 2 `LIMIT`, 0 Fehler.
- **Ein-Karten-Analyse:** In den zehn untersuchten Remis-Endständen von EASY (p0) gegen HARD (p1) zählt `rest` Hand + Waste + Reserve zusammen. Nur fünf HARD-Seiten hatten insgesamt eine Karte; vier lagen auf dem Waste, eine lag verdeckt auf der Hand. Bei allen fünf hatte die letzte eigene Karte auch nach dem Aufdecken kein Fortschrittsziel, nur die eigene Ablage als Parkaktion.
- **Grenzen der Suche:** Eine begrenzte kooperative Suche bei deaktivierter Remis-Unterbrechung fand für HARD bei Seeds 12/57/60 eigene Fortschritte nach 5/7/20 Aktionen (Seed 60 sogar einen Siegpfad), bei Seeds 59/88 keinen bis Tiefe 20. Das beweist nicht, dass die aktuelle KI diese Pfade findet. Für eine belastbare Klassifikation legale Fortschrittsalternativen direkt vor `recordPositionRepetition()` protokollieren, nicht nur den Endzustand auswerten.

### EASY-Feinschliff-Messkampagne (2026-12-24, Branch vibe/arbeite-den-besta-tigten-easy, Commits 9dd930e–5482e60)

- **Diagnose-Infrastruktur (behalten):** `ProgressClassifier` (`ai/core/ProgressClassification.kt`) mit Klassen FOUNDATION / REST_REDUCTION / REVEAL / FOLLOW_UP / NONE; Hook `AiPlayer.onActionChosen` (nach der Wahl, vor der Ausführung, Default null); `AiDiagnosisRecorder` im Test mit spielergetrennten Zählern F/V/VF/S (Fortschritt / vermeidbar / vermeidbarFriedlich / Sackgasse). `AiVsAiSimulationTest` protokolliert vor jeder Aktion Wahl + legale Alternativen + Fortschrittsalternativen; Berichte enthalten `diagnose=p0[..] p1[..] gesamt[..]` und „letzte Diagnosen", results.txt `diag0/diag1`, summary.txt DIAGNOSE-Aggregate. 25 neue Unit-Tests; Suite 589 grün; compileDebug/ReleaseKotlin grün.
- **Nebenwirkungsfreiheit nachgewiesen:** Final-Läufe mit aktivierter Diagnose reproduzieren die Baseline bit-identisch (EASY/EASY 18/24 Siege, 51 REMIS, 7 LIMIT, SCHRITTE=46860; HARD/EASY 84/5/10/1, SCHRITTE=34575; EASY/HARD 4/85/10/1, SCHRITTE=33858; je 0 Fehler; identische Diagnose-Zähler).
- **Befund 1 – 1-Ply-Metrik täuscht:** EASYs „vermeidbar"-Fälle (EASY/EASY ≈ 2000/100 Partien) sind zu ≈ 98 % Situationen mit NUR Streit-Alternative (VF ≈ 47). Streit-Quellen in den Endspiel-Berichten: ≈ 55 % Hand, ≈ 27 % Waste/Reserve, ≈ 31 % Tableau (Tableau-Streit von EASY bewusst verboten).
- **Befund 2 – Streit-Hebel gemessen und verworfen (Commit fd60c47, Revert 0f3314a):** Streit-Abbau vor dem Fallback senkt VERMEIDBAR um 83 % (1997→346), kippt aber 55/100 Seeds (überwiegend SIEG→REMIS): EASY/EASY REMIS 51→66, Siege 42→30; gegen HARD REMIS 20→50, HARD-Siege 169→139. Ursache: Streit transferiert Restkarten in die Stapel des Gegners, die dort zu dessen Rest zählen und dessen Siegbedingung verzögern; in EASY/EASY blockieren sich beide Seiten gegenseitig.
- **Befund 3 – Kalibrierung im Rauschbereich (EASY/EASY, 100 Seeds, 1000 Aktionen):** Referenz (Policy-Original) REMIS 51; prob085 REMIS 61; prob045 REMIS 55; rand1 REMIS 63; rand5 REMIS 58; shuf2 REMIS 66; shuf6 REMIS 51 (Siege 43, V 1905). Mehr Determinismus erhöht REMIS deutlich; kein Parameter erreicht die angepeilten ≥ 50 % weniger vermeidbare Schleifen.
- **Befund 4 – REMIS-Endspiele sind regelgeforcede Sackgassen:** In den Berichts-Endstücken haben die letzten Park-/Wenden-Aktionen `legale=1, fortschrittAlts=0` (Restkarten nirgends spielbar, auch nicht als Streit). Die Schleife läuft über den regelkonformen Fallback (Aufdecken/Parken/Wenden/PASS), den keine Policy erreichen kann; die Dreifachwiederholung beendet sie regelkorrekt.
- **Variante G verworfen:** Klassenbeschränkter Zufallspool verletzt die getestete Invariante `zeroProbabilityUsesSeededRandomAndAllowsSuboptimalMoves` (EASY-Zufälligkeit muss suboptimale Züge erlauben).
- **Konsequenz:** `EasyPolicy.kt`/`EasyPolicyTest.kt` byte-identisch mit 8f809ca (Commit 5482e60). Der Nutzer hat Dead-End-Remis als regelkorrekt akzeptiert; die Policy bleibt unverändert. Die manuelle Checkliste (noch nicht menschlich validiert) steht in TODO.md unter „Offen".

---

*Erstellt von: Mistral Vibe*
*Letzte Aktualisierung: 2026-12-24*
