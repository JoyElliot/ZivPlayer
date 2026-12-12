// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
internal object VideoScrubPreviewCache {
    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val cache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    internal fun quantizeBucketMs(positionMs: Long): Long = (positionMs.coerceAtLeast(0L) / 1_000L) * 1_000L

    fun peek(sourceUri: String, positionMs: Long): Bitmap? =
        cache.get("$sourceUri#${quantizeBucketMs(positionMs)}")

    suspend fun load(context: Context, sourceUri: String, positionMs: Long): Bitmap? {
        val bucketMs = quantizeBucketMs(positionMs)
        val key = "$sourceUri#$bucketMs"
        cache.get(key)?.let { return it }
        return withContext(decodeDispatcher) {
            cache.get(key)?.let { return@withContext it }
            val uri = Uri.parse(sourceUri)
            if (uri.scheme !in setOf("content", "file", "android.resource")) return@withContext null
            val bitmap = runCatching {
                MediaMetadataRetriever().use { retriever ->
                    retriever.setDataSource(context.applicationContext, uri)
                    retriever.getScaledFrameAtTime(
                        bucketMs * 1_000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        320,
                        180,
                    )
                }
            }.getOrNull()
            bitmap?.also { cache.put(key, it) }
        }
    }
}

@Composable
internal fun VideoScrubPreviewFrame(
    sourceUri: String?,
    positionMs: Long,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current.applicationContext
    val bucketMs = VideoScrubPreviewCache.quantizeBucketMs(positionMs)
    var displayed by remember(sourceUri) { mutableStateOf(sourceUri?.let { VideoScrubPreviewCache.peek(it, bucketMs) }) }
    LaunchedEffect(sourceUri, bucketMs) {
        if (sourceUri == null) return@LaunchedEffect
        val loaded = VideoScrubPreviewCache.load(context, sourceUri, bucketMs)
        if (loaded != null) displayed = loaded
    }
    Box(modifier.fillMaxSize().background(Color(0xFF0E131D))) {
        displayed?.let { frame ->
            Image(
                bitmap = frame.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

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
