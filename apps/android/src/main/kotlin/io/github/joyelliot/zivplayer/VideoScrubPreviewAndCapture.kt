// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object VideoFrameScreenshotExporter {
    suspend fun captureAndSave(
        context: Context,
        liveFrameCapture: (suspend () -> Bitmap?)?,
        sourceUri: String?,
        positionMs: Long,
    ): Boolean {
        val bitmap = liveFrameCapture?.invoke()
            ?: decodeFrameFallback(context, sourceUri, positionMs)
            ?: return false
        return savePngToGallery(context, bitmap)
    }

    private suspend fun decodeFrameFallback(context: Context, sourceUri: String?, positionMs: Long): Bitmap? =
        withContext(Dispatchers.IO) {
            val raw = sourceUri ?: return@withContext null
            val uri = Uri.parse(raw)
            if (uri.scheme !in setOf("content", "file", "android.resource")) return@withContext null
            runCatching {
                MediaMetadataRetriever().use { retriever ->
                    retriever.setDataSource(context.applicationContext, uri)
                    retriever.getFrameAtTime(positionMs.coerceAtLeast(0L) * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST)
                }
            }.getOrNull()
        }

    private suspend fun savePngToGallery(context: Context, bitmap: Bitmap): Boolean = withContext(Dispatchers.IO) {
        val resolver = context.applicationContext.contentResolver
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "ZivPlayer_$timestamp.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ZivPlayer")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        val saved = runCatching {
            resolver.openOutputStream(uri)?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            } ?: false
        }.getOrDefault(false)
        if (saved) {
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            runCatching { resolver.update(uri, done, null, null) }
            true
        } else {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }
}
