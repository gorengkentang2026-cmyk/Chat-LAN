package com.lanchat.app.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

object ImageUploader {
    private val memoryCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun uploadImageUri(
        context: Context,
        serverBaseUrl: String,
        uri: Uri,
        maxDimension: Int = 1080
    ): String? = withContext(Dispatchers.IO) {
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext null
            val original = BitmapFactory.decodeStream(input)
            input.close()
            if (original == null) return@withContext null

            val scaled = scaleBitmap(original, maxDimension)
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            val base64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

            val payload = JSONObject().apply {
                put("filename", "android_${System.currentTimeMillis()}.jpg")
                put("data", base64)
            }.toString()

            val url = URL("$serverBaseUrl/api/upload")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 10000
                setRequestProperty("Content-Type", "application/json")
            }

            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(body)
                return@withContext json.optString("url", null)
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun uploadVideoUri(
        context: Context,
        serverBaseUrl: String,
        uri: Uri
    ): String? = withContext(Dispatchers.IO) {
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext null
            val bytes = input.use { it.readBytes() }
            val url = URL("$serverBaseUrl/api/upload-raw?ext=mp4")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10000
                readTimeout = 30000
                setFixedLengthStreamingMode(bytes.size)
                setRequestProperty("Content-Type", "video/mp4")
            }
            conn.outputStream.use { it.write(bytes) }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().readText()
                return@withContext JSONObject(body).optString("url", null)
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun loadInto(
        scope: CoroutineScope,
        serverBaseUrl: String,
        relativeOrFullUrl: String,
        imageView: ImageView,
        placeholderRes: Int? = null
    ) {
        if (relativeOrFullUrl.isBlank()) {
            if (placeholderRes != null) imageView.setImageResource(placeholderRes)
            return
        }
        val fullUrl = if (relativeOrFullUrl.startsWith("http")) {
            relativeOrFullUrl
        } else {
            "$serverBaseUrl$relativeOrFullUrl"
        }

        imageView.tag = fullUrl
        val cached = memoryCache.get(fullUrl)
        if (cached != null) {
            imageView.setImageBitmap(cached)
            return
        }

        if (placeholderRes != null) imageView.setImageResource(placeholderRes)

        scope.launch(Dispatchers.IO) {
            try {
                val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 8000
                }
                val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) {
                    memoryCache.put(fullUrl, bmp)
                    withContext(Dispatchers.Main) {
                        if (imageView.tag == fullUrl) {
                            imageView.setImageBitmap(bmp)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun scaleBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, newW, newH, true)
    }
}
