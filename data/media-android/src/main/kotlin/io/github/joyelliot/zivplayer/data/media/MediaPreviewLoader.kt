// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
    private const val EXTRACT_TIMEOUT_MS = 8_000L
    private const val CACHE_DIR_NAME = "media-previews-v1"

    private data class CachedBitmap(val bitmap: Bitmap, val cachedAtMs: Long)

    private val decoder = Semaphore(2)
    private val diskReader = Semaphore(2)
    private val extractorIo = BoundedBlockingIo("ZivPreviewExtractor")
    private val memory = object : LruCache<MediaPreviewRequest, CachedBitmap>(28 * 1024 * 1024) {
        override fun sizeOf(key: MediaPreviewRequest, value: CachedBitmap) = value.bitmap.allocationByteCount
    }
    private val failures = LruCache<MediaPreviewRequest, Long>(128)

    fun peek(request: MediaPreviewRequest): Bitmap? {
        val entry = memory.get(request) ?: return null
        if ((request.modifiedEpochMs ?: 0L) <= 0L &&
            System.currentTimeMillis() - entry.cachedAtMs >= UNVERSIONED_CACHE_MS) {
            memory.remove(request)
            return null
        }
        return entry.bitmap
    }

    suspend fun clearCache(context: Context) = withContext(Dispatchers.IO) {
        memory.evictAll()
        failures.evictAll()
        File(context.cacheDir, CACHE_DIR_NAME).deleteRecursively()
    }

    suspend fun load(context: Context, request: MediaPreviewRequest): Bitmap? = withContext(Dispatchers.IO) {
        peek(request)?.let { return@withContext it }
        val uri = Uri.parse(request.sourceUri)
        if (uri.scheme !in setOf("content", "file", "android.resource")) return@withContext null
        val directory = File(context.cacheDir, CACHE_DIR_NAME)
        val key = MessageDigest.getInstance("SHA-256").digest(request.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        val cached = File(directory, "$key.jpg")

        // Fast local disk cache lookup does not contend with slow SAF MediaMetadataRetriever decoding,
        // while bounding concurrent JPEG decodes so opening a folder never saturates UI/RenderThread.
        val diskHit = diskReader.withPermit {
            currentCoroutineContext().ensureActive()
            peek(request) ?: readCache(cached, request)?.also { it.prepareToDraw() }
        }
        if (diskHit != null) {
            val timestamp = if ((request.modifiedEpochMs ?: 0L) <= 0L && cached.isFile) cached.lastModified() else System.currentTimeMillis()
            memory.put(request, CachedBitmap(diskHit, timestamp))
            return@withContext diskHit
        }

        decoder.withPermit {
            currentCoroutineContext().ensureActive()
            peek(request)?.let { return@withPermit it }
            val now = android.os.SystemClock.elapsedRealtime()
            if (failures.get(request)?.let { now - it < 60_000 } == true) return@withPermit null
            val bitmap = try {
                readCache(cached, request) ?: extractBounded(context.applicationContext, uri, request.audio)?.also {
                    memory.put(request, CachedBitmap(it, System.currentTimeMillis()))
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
                bitmap.prepareToDraw()
                val timestamp = if ((request.modifiedEpochMs ?: 0L) <= 0L && cached.isFile) cached.lastModified() else System.currentTimeMillis()
                memory.put(request, CachedBitmap(bitmap, timestamp))
            } else {
                failures.put(request, now)
            }
            currentCoroutineContext().ensureActive()
            bitmap
        }
    }

    private suspend fun extractBounded(context: Context, uri: Uri, audio: Boolean): Bitmap? =
        withTimeoutOrNull(EXTRACT_TIMEOUT_MS) {
            val activeRetriever = AtomicReference<MediaMetadataRetriever?>()
            extractorIo.run(onCancel = { runCatching { activeRetriever.getAndSet(null)?.release() } }) { isActive ->
                if (!isActive()) return@run null
                val retriever = MediaMetadataRetriever()
                activeRetriever.set(retriever)
                try {
                    retriever.setDataSource(context, uri)
                    if (!isActive()) return@run null
                    if (audio) retriever.embeddedPicture?.let(::decodeCover)
                    else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, EDGE, EDGE)
                    } else {
                        retriever.getFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let(::scaleDown)
                    }
                } finally {
                    activeRetriever.getAndSet(null)?.let { runCatching { it.release() } }
                }
            }
        }

    private fun readCache(file: File, request: MediaPreviewRequest): Bitmap? {
        if (!file.isFile) return null
        val versioned = (request.modifiedEpochMs ?: 0L) > 0L
        if (!versioned && System.currentTimeMillis() - file.lastModified() >= UNVERSIONED_CACHE_MS) return null
        val options = BitmapFactory.Options().apply {
            // Opaque JPEG previews have no alpha channel; RGB_565 halves RAM and GPU texture upload bandwidth.
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeFile(file.path, options)?.also { if (versioned) file.setLastModified(System.currentTimeMillis()) }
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
        options.inPreferredConfig = Bitmap.Config.RGB_565
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        return scaleDown(decoded)
    }

    private fun scaleDown(bitmap: Bitmap): Bitmap {
        val scale = EDGE.toFloat() / maxOf(bitmap.width, bitmap.height)
        if (scale >= 1f) return bitmap
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        ).also { if (it !== bitmap) bitmap.recycle() }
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
