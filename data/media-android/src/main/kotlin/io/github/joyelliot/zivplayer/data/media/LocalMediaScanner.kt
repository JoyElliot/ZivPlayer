// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.data.media

import android.media.MediaMetadataRetriever
import android.net.Uri
import android.webkit.MimeTypeMap
import io.github.joyelliot.zivplayer.core.media.DurableMediaUri
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MEDIASTORE_FOLDER_ID
import io.github.joyelliot.zivplayer.core.media.MediaFileClassifier
import java.io.File
import java.util.Locale

private const val CACHE_HEADER = "ZIV_LOCAL_MEDIA_CACHE_V1"
private const val MAX_SCAN_DEPTH = 16
private const val MAX_SCAN_DIRECTORIES = 4096

internal data class LocalMediaMetadata(
    val durationMs: Long?,
    val videoWidth: Int?,
    val videoHeight: Int?,
)

/** Returns true if any segment of a slash-separated relative path starts with '.'. */
internal fun hasHiddenPathSegment(relativePath: String): Boolean {
    if (relativePath.isEmpty()) return false
    var start = 0
    val len = relativePath.length
    while (start < len) {
        var end = start
        while (end < len && relativePath[end] != '/' && relativePath[end] != '\\') {
            end++
        }
        if (end > start && relativePath[start] == '.') {
            return true
        }
        start = end + 1
    }
    return false
}

internal fun normalizedMediaPathKey(relativePath: String): String =
    relativePath.replace('\\', '/').trim('/').lowercase(Locale.ROOT)

internal fun shouldSkipStorageDirectory(
    dirName: String,
    depth: Int,
    parentIsAndroid: Boolean,
    skipHiddenFiles: Boolean,
): Boolean {
    if (skipHiddenFiles && dirName.startsWith('.')) return true
    if (depth == 0 && dirName.equals("LOST.DIR", ignoreCase = true)) return true
    if (parentIsAndroid && (dirName.equals("data", ignoreCase = true) || dirName.equals("obb", ignoreCase = true))) {
        return true
    }
    return false
}

internal fun guessMediaMimeType(
    fileName: String,
    platformLookup: (String) -> String? = { ext ->
        runCatching { MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) }.getOrNull()
    },
): String? {
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    if (ext.isEmpty()) return null
    val fallback = when (ext) {
        "mkv" -> "video/x-matroska"
        "ts", "mts", "m2ts" -> "video/mp2t"
        "flv" -> "video/x-flv"
        "rm", "rmvb" -> "video/vnd.rn-realvideo"
        "vob" -> "video/mpeg"
        "mka" -> "audio/x-matroska"
        "opus" -> "audio/opus"
        "flac" -> "audio/flac"
        "ape" -> "audio/x-ape"
        "alac" -> "audio/alac"
        "dts" -> "audio/vnd.dts"
        "ac3" -> "audio/ac3"
        "eac3" -> "audio/eac3"
        else -> null
    }
    return platformLookup(ext)?.takeIf { it.isNotBlank() } ?: fallback
}

/**
 * Walks primary external storage to discover media files missed by Android MediaStore
 * (such as folders containing .nomedia, unindexed containers, or freshly downloaded files).
 */
internal fun scanLocalStorageMedia(
    root: File,
    skipHiddenFiles: Boolean,
    existingMediaStorePaths: Set<String>,
    cachedByUri: Map<String, LibraryMedia>,
    maxItems: Int = 50_000,
    isCancelled: () -> Boolean = { false },
    uriBuilder: (File) -> String = { Uri.fromFile(it).toString() },
    mimeResolver: (String) -> String? = ::guessMediaMimeType,
): List<LibraryMedia> {
    if (!root.isDirectory || !root.canRead()) return emptyList()

    val rootCanonical = runCatching { root.canonicalPath }.getOrElse { root.absolutePath }
    val visitedDirs = HashSet<String>(256).apply { add(rootCanonical) }
    val queue = ArrayDeque<ScanDir>()
    queue.addLast(ScanDir(root, "", depth = 0, isAndroidRoot = false))

    val discovered = ArrayList<LibraryMedia>()
    var directoriesVisited = 0

    while (queue.isNotEmpty() && directoriesVisited < MAX_SCAN_DIRECTORIES && discovered.size < maxItems) {
        if (isCancelled()) return discovered
        val current = queue.removeFirst()
        directoriesVisited++

        val children = runCatching { current.dir.listFiles() }.getOrNull() ?: continue
        for (child in children) {
            if (isCancelled()) return discovered
            val name = child.name
            if (name.isEmpty()) continue

            if (child.isDirectory) {
                if (current.depth >= MAX_SCAN_DEPTH) continue
                if (shouldSkipStorageDirectory(name, current.depth, current.isAndroidRoot, skipHiddenFiles)) {
                    continue
                }
                val canonical = runCatching { child.canonicalPath }.getOrNull() ?: continue
                if (!visitedDirs.add(canonical)) continue
                val childRel = if (current.relativeDir.isEmpty()) name else "${current.relativeDir}/$name"
                val isAndroid = current.depth == 0 && name.equals("Android", ignoreCase = true)
                queue.addLast(ScanDir(child, childRel, current.depth + 1, isAndroid))
            } else if (child.isFile) {
                if (skipHiddenFiles && name.startsWith('.')) continue
                val mime = mimeResolver(name)
                if (!MediaFileClassifier.isMedia(name, mime)) continue
                val size = child.length()
                if (size <= 0L) continue
                val relativePath = if (current.relativeDir.isEmpty()) name else "${current.relativeDir}/$name"
                if (normalizedMediaPathKey(relativePath) in existingMediaStorePaths) continue

                val uri = uriBuilder(child)
                val modified = child.lastModified().takeIf { it > 0L }
                val cached = cachedByUri[uri]?.takeIf {
                    it.sizeBytes == size && it.modifiedEpochMs == modified
                }
                discovered += LibraryMedia(
                    folderId = MEDIASTORE_FOLDER_ID,
                    sourceUri = DurableMediaUri(uri),
                    title = name.take(512),
                    mimeType = mime,
                    relativePath = relativePath,
                    sizeBytes = size,
                    modifiedEpochMs = modified,
                    durationMs = cached?.durationMs,
                    videoWidth = cached?.videoWidth,
                    videoHeight = cached?.videoHeight,
                )
                if (discovered.size >= maxItems) break
            }
        }
    }

    return discovered
}

private data class ScanDir(
    val dir: File,
    val relativeDir: String,
    val depth: Int,
    val isAndroidRoot: Boolean,
)

/**
 * Merges MediaStore entries with filesystem-scanned entries, filtering dot-prefixed hidden paths
 * when [skipHiddenFiles] is true and preferring MediaStore rows whenever both represent the same file.
 */
internal fun mergeMediaStoreAndFilesystem(
    mediaStore: List<LibraryMedia>,
    filesystem: List<LibraryMedia>,
    skipHiddenFiles: Boolean,
): List<LibraryMedia> {
    val visibleStore = if (skipHiddenFiles) {
        mediaStore.filterNot { hasHiddenPathSegment(it.relativePath) }
    } else {
        mediaStore
    }
    if (filesystem.isEmpty()) return visibleStore

    val storePaths = visibleStore.mapTo(HashSet(visibleStore.size)) { normalizedMediaPathKey(it.relativePath) }
    val storeUris = visibleStore.mapTo(HashSet(visibleStore.size)) { it.sourceUri.value }
    val extra = filesystem.filter { item ->
        (!skipHiddenFiles || !hasHiddenPathSegment(item.relativePath)) &&
            item.sourceUri.value !in storeUris &&
            normalizedMediaPathKey(item.relativePath) !in storePaths
    }
    if (extra.isEmpty()) return visibleStore

    return (visibleStore + extra).sortedWith(
        compareByDescending<LibraryMedia> { it.modifiedEpochMs ?: Long.MIN_VALUE }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            .thenBy { it.sourceUri.value },
    )
}

internal fun probeLocalMediaMetadata(file: File): LocalMediaMetadata? {
    if (!file.isFile || !file.canRead()) return null
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.absolutePath)
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull()?.takeIf { it > 0L }
        val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            ?.toIntOrNull()?.takeIf { it > 0 }
        val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            ?.toIntOrNull()?.takeIf { it > 0 }
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            ?.toIntOrNull() ?: 0
        val swapped = rotation == 90 || rotation == 270
        val width = if (swapped) rawH else rawW
        val height = if (swapped) rawW else rawH
        if (duration == null && width == null && height == null) null
        else LocalMediaMetadata(duration, width, height)
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/** Lightweight atomic disk cache for filesystem-supplemented device media entries. */
internal class LocalMediaScanCache(private val cacheFile: File) {
    fun read(): List<LibraryMedia> {
        if (!cacheFile.isFile) return emptyList()
        return runCatching {
            val lines = cacheFile.readLines(Charsets.UTF_8)
            if (lines.firstOrNull() != CACHE_HEADER) return emptyList()
            val items = ArrayList<LibraryMedia>((lines.size - 1).coerceAtLeast(0))
            for (index in 1 until lines.size) {
                val parts = lines[index].split('\t')
                if (parts.size < 9) continue
                val uri = unescapeField(parts[0])
                val title = unescapeField(parts[1])
                val mime = parts[2].takeIf { it.isNotEmpty() }?.let(::unescapeField)
                val relPath = unescapeField(parts[3])
                val size = parts[4].toLongOrNull()
                val modified = parts[5].toLongOrNull()
                val duration = parts[6].toLongOrNull()
                val width = parts[7].toIntOrNull()
                val height = parts[8].toIntOrNull()
                if (uri.isEmpty() || title.isEmpty()) continue
                items += LibraryMedia(
                    folderId = MEDIASTORE_FOLDER_ID,
                    sourceUri = DurableMediaUri(uri),
                    title = title,
                    mimeType = mime,
                    relativePath = relPath,
                    sizeBytes = size,
                    modifiedEpochMs = modified,
                    durationMs = duration,
                    videoWidth = width,
                    videoHeight = height,
                )
            }
            items
        }.getOrDefault(emptyList())
    }

    fun write(items: List<LibraryMedia>) {
        runCatching {
            cacheFile.parentFile?.mkdirs()
            val temp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            temp.bufferedWriter(Charsets.UTF_8).use { out ->
                out.write(CACHE_HEADER)
                out.newLine()
                for (item in items) {
                    out.write(escapeField(item.sourceUri.value))
                    out.write('\t'.code)
                    out.write(escapeField(item.title))
                    out.write('\t'.code)
                    out.write(item.mimeType?.let(::escapeField).orEmpty())
                    out.write('\t'.code)
                    out.write(escapeField(item.relativePath))
                    out.write('\t'.code)
                    out.write(item.sizeBytes?.toString().orEmpty())
                    out.write('\t'.code)
                    out.write(item.modifiedEpochMs?.toString().orEmpty())
                    out.write('\t'.code)
                    out.write(item.durationMs?.toString().orEmpty())
                    out.write('\t'.code)
                    out.write(item.videoWidth?.toString().orEmpty())
                    out.write('\t'.code)
                    out.write(item.videoHeight?.toString().orEmpty())
                    out.newLine()
                }
            }
            if (!temp.renameTo(cacheFile)) {
                temp.copyTo(cacheFile, overwrite = true)
                temp.delete()
            }
        }
    }

    private fun escapeField(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '\t' -> sb.append("\\t")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun unescapeField(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    '\\' -> sb.append('\\')
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    else -> {
                        sb.append('\\')
                        sb.append(value[i + 1])
                    }
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
