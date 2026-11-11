// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class MediaPreviewRequest(
    val sourceUri: String,
    val audio: Boolean,
    val modifiedEpochMs: Long? = null,
    val sizeBytes: Long? = null,
)

/** Visible rows share a bounded decoder and caches; opening playback never waits for artwork. */
object MediaPreviewLoader {
    private const val EDGE = 512
    private const val DISK_BYTES = 48L * 1024 * 1024
    private const val UNVERSIONED_CACHE_MS = 10 * 60 * 1000L
    private val decoder = Semaphore(1)
    private val memory = object : LruCache<MediaPreviewRequest, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: MediaPreviewRequest, value: Bitmap) = value.allocationByteCount
    }
    private val failures = LruCache<MediaPreviewRequest, Long>(128)
    private val cachedAt = LruCache<MediaPreviewRequest, Long>(256)

    fun peek(request: MediaPreviewRequest): Bitmap? {
        if ((request.modifiedEpochMs ?: 0L) <= 0L &&
            System.currentTimeMillis() - (cachedAt.get(request) ?: 0L) >= UNVERSIONED_CACHE_MS) {
            memory.remove(request)
        }
        return memory.get(request)
    }

    suspend fun load(context: Context, request: MediaPreviewRequest): Bitmap? = withContext(Dispatchers.IO) {
        peek(request)?.let { return@withContext it }
        val uri = Uri.parse(request.sourceUri)
        if (uri.scheme !in setOf("content", "file", "android.resource")) return@withContext null
        decoder.withPermit {
            currentCoroutineContext().ensureActive()
            peek(request)?.let { return@withPermit it }
            val now = android.os.SystemClock.elapsedRealtime()
            if (failures.get(request)?.let { now - it < 60_000 } == true) return@withPermit null
            val directory = File(context.cacheDir, "media-previews-v1")
            val key = MessageDigest.getInstance("SHA-256").digest(request.toString().toByteArray())
                .joinToString("") { "%02x".format(it) }
            val cached = File(directory, "$key.jpg")
            val bitmap = try {
                readCache(cached, request) ?: extract(context.applicationContext, uri, request.audio)?.also {
                    cachedAt.put(request, System.currentTimeMillis())
                    memory.put(request, it)
                    // Native extraction cannot be interrupted, but cancelled rows must release the
                    // decoder before JPEG compression and disk maintenance delay the next request.
                    currentCoroutineContext().ensureActive()
                    // Disk cache failures must not discard an already decoded preview.
                    runCatching {
                        directory.mkdirs()
                        val temporary = File(directory, "$key.tmp")
                        try {
                            temporary.outputStream().use { output -> it.compress(Bitmap.CompressFormat.JPEG, 85, output) }
                            temporary.renameTo(cached)
                            trim(directory)
                        } finally {
                            temporary.delete()
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
            // A completed native decode is still reusable if its row scrolled out of view.
            if (bitmap != null) {
                cachedAt.put(request, if ((request.modifiedEpochMs ?: 0L) <= 0L && cached.isFile) cached.lastModified() else System.currentTimeMillis())
                memory.put(request, bitmap)
            } else failures.put(request, now)
            currentCoroutineContext().ensureActive()
            bitmap
        }
    }

    private fun readCache(file: File, request: MediaPreviewRequest): Bitmap? {
        if (!file.isFile) return null
        val versioned = (request.modifiedEpochMs ?: 0L) > 0L
        if (!versioned && System.currentTimeMillis() - file.lastModified() >= UNVERSIONED_CACHE_MS) return null
        return BitmapFactory.decodeFile(file.path)?.also { if (versioned) file.setLastModified(System.currentTimeMillis()) }
    }

    private fun extract(context: Context, uri: Uri, audio: Boolean): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            if (audio) retriever.embeddedPicture?.let(::decodeCover)
            else retriever.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, EDGE, EDGE)
        } finally {
            retriever.release()
        }
    }

    private fun decodeCover(bytes: ByteArray): Bitmap? {
        if (bytes.size > 16 * 1024 * 1024) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > EDGE * 2) {
            options.inSampleSize *= 2
        }
        options.inJustDecodeBounds = false
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val scale = EDGE.toFloat() / maxOf(decoded.width, decoded.height)
        if (scale >= 1f) return decoded
        return Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1), true).also { if (it !== decoded) decoded.recycle() }
    }

    private fun trim(directory: File) {
        val files = directory.listFiles { file -> file.extension == "jpg" } ?: return
        var bytes = files.sumOf(File::length)
        for (file in files.sortedBy(File::lastModified)) {
            if (bytes <= DISK_BYTES) break
            val size = file.length()
            if (file.delete()) bytes -= size
        }
    }
}
