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
import androidx.annotation.VisibleForTesting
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
import com.example.streitpatience.BuildConfig
import com.example.streitpatience.R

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

    /** Startet die Update-Prüfung (manuell oder beim App-Start).
     * In Debug-Builds wird die Prüfung übersprungen.
     */
    fun checkForUpdate() {
        // In Debug-Builds immer deaktiviert
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "Update-Check deaktiviert in Debug-Build")
            return
        }
        
        when (_state.value) {
            is UiState.Checking, is UiState.Downloading -> return
            else -> {}
        }
        scope.launch {
            _state.value = UiState.Checking
            try {
                if (!isOnline()) {
                    // Offline ist beim App-Start kein Fehler: still loggen und ohne
                    // zwingenden Fehlerdialog zum Idle-Zustand zurückkehren (Issue #15)
                    Log.i(TAG, "Keine Internetverbindung - Update-Prüfung übersprungen")
                    _state.value = UiState.Idle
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

    /** Lädt die APK des übergebenen Releases.
     * In Debug-Builds wird der Download übersprungen.
     */
    fun startDownload(info: ReleaseInfo) {
        // In Debug-Builds immer deaktiviert
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "Download deaktiviert in Debug-Build")
            return
        }
        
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

    /** Startet die Installation.
     * In Debug-Builds wird die Installation übersprungen.
     */
    fun install(file: File) {
        // In Debug-Builds immer deaktiviert
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "Installation deaktiviert in Debug-Build")
            return
        }
        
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

    /** Wird aus Activity.onResume gerufen.
     * In Debug-Builds wird die Installation übersprungen.
     */
    fun tryInstallPending() {
        // In Debug-Builds immer deaktiviert
        if (BuildConfig.DEBUG) {
            pendingInstall = null
            Log.d(TAG, "Pending-Installation deaktiviert in Debug-Build")
            return
        }
        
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

    /** Räumt Receiver und Fortschritts-Polling ab; aus Activity.onDestroy aufrufen. */
    fun destroy() {
        progressJob?.cancel()
        progressJob = null
        unregisterReceiver()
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
                // ContentResolver-Query gehört nicht auf den Main-Thread (Issue #15)
                val progress = withContext(Dispatchers.IO) {
                    dm.query(query).use { cursor ->
                        var result: Int? = null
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
                                result = if (total > 0) {
                                    (done * 100 / total).toInt().coerceIn(0, 100)
                                } else 0
                            }
                        }
                        result
                    }
                }
                progress?.let { _state.value = UiState.Downloading(current.info, it) }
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
            _state.value = UiState.Error(context.getString(R.string.update_error_sha256))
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
