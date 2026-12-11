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
        const val REPO = "YOUR_GITHUB_USERNAME/Streitpassions"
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
