package com.monitool.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Background pictures: downloads images from the PC agent (GET /img/{id}, Bearer token),
 * keeps them on disk (ids are content hashes, so they never go stale) and in a small memory cache.
 */
class ImageRepo(private val context: Context) {
    private val http = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private val dir = File(context.cacheDir, "img").apply { mkdirs() }
    private val mem = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    val customFile get() = File(context.filesDir, "custom_bg.jpg")

    suspend fun get(pc: SavedPc, id: String): Bitmap? = withContext(Dispatchers.IO) {
        mem.get(id)?.let { return@withContext it }
        val f = File(dir, id.filter { it.isLetterOrDigit() || it == '-' })
        if (!f.exists()) {
            runCatching {
                http.newCall(
                    Request.Builder().url("http://${pc.host}:${pc.port}/img/$id")
                        .header("Authorization", "Bearer ${pc.token}").build(),
                ).execute().use { r ->
                    if (!r.isSuccessful) return@withContext null
                    val tmp = File(f.path + ".tmp")
                    tmp.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
                    tmp.renameTo(f)
                }
            }.onFailure { return@withContext null }
            trimDisk()
        }
        decode(f)?.also { mem.put(id, it) }
    }

    suspend fun custom(version: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "custom-$version"
        mem.get(key) ?: customFile.takeIf { it.exists() }?.let { decode(it) }?.also { mem.put(key, it) }
    }

    /** Copies a picked photo into app storage, scaled down to at most 2400 px. */
    suspend fun saveCustom(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample(bounds.outWidth, bounds.outHeight, 2400) }
            val bmp = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, opts) }!!
            customFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            true
        }.getOrDefault(false)
    }

    private fun decode(f: File): Bitmap? = runCatching {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, b)
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample(b.outWidth, b.outHeight, 2000) })
    }.getOrNull()

    private fun sample(w: Int, h: Int, max: Int): Int {
        var s = 1
        while (maxOf(w, h) / (s * 2) >= max) s *= 2
        return s
    }

    private fun trimDisk() {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        files.forEach { total += it.length(); if (total > 60L * 1024 * 1024) it.delete() }
    }
}
