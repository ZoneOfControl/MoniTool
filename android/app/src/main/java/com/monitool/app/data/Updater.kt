package com.monitool.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import com.monitool.app.i18n.S

/** A published version on GitHub Releases that has a phone APK attached. */
data class Release(
    val version: String,
    val notes: String,
    val url: String,
    val size: Long,
    /** hex SHA-256 that GitHub computed for the asset, when it gives one */
    val sha256: String?,
)

/**
 * Self-update for the GitHub build: asks GitHub Releases for the newest version, downloads its
 * MoniTool.apk and hands it to Android's installer. Android itself refuses an APK signed with a
 * different key, so only builds from the same author can replace the app.
 */
object Updater {
    const val REPO = "ZoneOfControl/MoniTool"
    private const val ASSET = "MoniTool.apk"

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    /** Newest release, or null when GitHub can't be reached or the release has no APK. */
    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("https://api.github.com/repos/$REPO/releases/latest")
                .header("Accept", "application/vnd.github+json").header("User-Agent", "MoniTool-Android").build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@runCatching null
                val o = JSONObject(r.body!!.string())
                val assets = o.getJSONArray("assets")
                val a = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name") == ASSET }
                    ?: return@runCatching null
                Release(
                    version = o.getString("tag_name").removePrefix("v"),
                    notes = o.optString("body").trim(),
                    url = a.getString("browser_download_url"),
                    size = a.optLong("size"),
                    sha256 = a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
                )
            }
        }.getOrNull()
    }

    /** "1.10.0" > "1.9.2"; anything after a "-" (like "-beta") is ignored. */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate); val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Downloads the APK into the app cache (reusing a finished earlier download) and checks its hash. */
    suspend fun download(context: Context, r: Release, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "update").apply { mkdirs() }
        val f = File(dir, "MoniTool-${r.version}.apk")
        if (f.exists() && f.length() == r.size && (r.sha256 == null || sha256(f) == r.sha256)) return@withContext f
        dir.listFiles()?.forEach { it.delete() } // older downloads
        val part = File(dir, f.name + ".part")
        http.newCall(Request.Builder().url(r.url).header("User-Agent", "MoniTool-Android").build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body!!
            val total = body.contentLength().takeIf { it > 0 } ?: r.size
            var done = 0L
            part.outputStream().use { out ->
                body.byteStream().use { inp ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        if (total > 0) progress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        if (r.sha256 != null && sha256(part) != r.sha256) { part.delete(); error(S.fileCorrupted) }
        part.renameTo(f)
        f
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val buf = ByteArray(64 * 1024); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    /** Android's "Install unknown apps" switch for MoniTool. */
    fun askInstallPermission(context: Context) = context.startActivity(
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Deletes the downloaded APK once the new version is running. */
    fun cleanup(context: Context) { File(context.cacheDir, "update").deleteRecursively() }
}
