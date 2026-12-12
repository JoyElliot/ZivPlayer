// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.data.media

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import io.github.joyelliot.zivplayer.core.model.TrackLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

data class SiblingFontCandidate(
    val uri: String,
    val fileName: String,
    val sizeBytes: Long? = null,
)

internal fun isSupportedFontFileName(name: String): Boolean {
    val ext = name.substringAfterLast('.', "").lowercase()
    return ext in setOf("ttf", "otf", "ttc", "woff", "woff2")
}

internal fun isFontsDirectoryName(name: String): Boolean =
    name.trim().lowercase() in setOf("fonts", "font")

/**
 * Discovers matching sibling subtitle files for a playing media item:
 * - SAF tree URIs: scans the parent folder inside the granted SAF tree (works in both full & store builds).
 * - MediaStore URIs: scans filesystem parent when optional all-files access is granted (full build),
 *   or falls back to any persisted SAF tree covering the same storage directory (both builds).
 * - file:// URIs: scans the local parent directory directly.
 */
class SidecarSubtitleResolver(
    context: Context,
    private val hasAllFilesAccess: () -> Boolean = { false },
) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val providerQueries = BoundedBlockingIo("ZivSubtitleDiscovery")

    suspend fun discover(
        mediaUri: Uri,
        mediaTitle: String?,
        preferredLanguage: TrackLanguage = TrackLanguage.MEDIA_DEFAULT,
    ): List<SidecarSubtitleCandidate> = withContext(Dispatchers.IO) {
        withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
            try {
                when (mediaUri.scheme) {
                    ContentResolver.SCHEME_FILE -> discoverFromFile(mediaUri, mediaTitle, preferredLanguage)
                    ContentResolver.SCHEME_CONTENT -> when {
                        mediaUri.authority == MediaStore.AUTHORITY ->
                            discoverFromMediaStore(mediaUri, mediaTitle, preferredLanguage)
                        DocumentsContract.isTreeUri(mediaUri) ->
                            discoverFromSafTree(mediaUri, mediaTitle, preferredLanguage)
                        else -> emptyList()
                    }
                    else -> emptyList()
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                emptyList()
            }
        }.orEmpty()
    }

    suspend fun discoverSiblingFonts(mediaUri: Uri): List<SiblingFontCandidate> = withContext(Dispatchers.IO) {
        withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
            try {
                when (mediaUri.scheme) {
                    ContentResolver.SCHEME_FILE -> {
                        val parent = mediaUri.path?.let(::File)?.parentFile
                        scanLocalFonts(parent)
                    }
                    ContentResolver.SCHEME_CONTENT -> when {
                        mediaUri.authority == MediaStore.AUTHORITY -> discoverFontsFromMediaStore(mediaUri)
                        DocumentsContract.isTreeUri(mediaUri) -> discoverFontsFromSafTree(mediaUri)
                        else -> emptyList()
                    }
                    else -> emptyList()
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                emptyList()
            }
        }.orEmpty()
    }

    private suspend fun discoverFontsFromMediaStore(mediaUri: Uri): List<SiblingFontCandidate> {
        val info = queryMediaStoreLocation(mediaUri) ?: return emptyList()
        if (hasAllFilesAccess() && !info.absolutePath.isNullOrBlank()) {
            val local = scanLocalFonts(File(info.absolutePath).parentFile)
            if (local.isNotEmpty()) return local
        }
        val relativeDir = info.relativeDirectory?.trim('/') ?: return emptyList()
        val matchingTree = findCoveringPrimarySafTree(relativeDir) ?: return emptyList()
        val targetDocId = if (relativeDir.isEmpty()) "primary:" else "primary:$relativeDir"
        return querySafFonts(matchingTree, targetDocId)
    }

    private suspend fun discoverFontsFromSafTree(mediaUri: Uri): List<SiblingFontCandidate> {
        val authority = mediaUri.authority ?: return emptyList()
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(mediaUri) }.getOrNull() ?: return emptyList()
        val docId = runCatching { DocumentsContract.getDocumentId(mediaUri) }.getOrNull() ?: return emptyList()
        val parentDocId = deriveSafParentDocumentId(treeDocId, docId) ?: return emptyList()
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, treeDocId)
        return querySafFonts(treeUri, parentDocId)
    }

    private fun scanLocalFonts(parentDir: File?): List<SiblingFontCandidate> {
        if (parentDir == null || !parentDir.isDirectory || !parentDir.canRead()) return emptyList()
        val children = parentDir.listFiles() ?: return emptyList()
        val collected = ArrayList<SiblingFontCandidate>()
        fun addFrom(files: Array<File>) {
            for (file in files) {
                if (collected.size >= MAX_SIBLING_FONTS) break
                if (file.isFile && isSupportedFontFileName(file.name) && file.length() in 1..MAX_SIBLING_FONT_BYTES) {
                    collected += SiblingFontCandidate(Uri.fromFile(file).toString(), file.name, file.length())
                }
            }
        }
        children.filter { it.isDirectory && isFontsDirectoryName(it.name) && it.canRead() }.forEach { dir ->
            dir.listFiles()?.let(::addFrom)
        }
        addFrom(children)
        return collected.distinctBy { it.fileName.lowercase() }.sortedBy { it.fileName.lowercase() }
    }

    private suspend fun querySafFonts(treeUri: Uri, parentDocId: String): List<SiblingFontCandidate> {
        val cancellation = CancellationSignal()
        return providerQueries.run(onCancel = { cancellation.cancel() }) { isActive ->
            val collected = ArrayList<SiblingFontCandidate>()
            val fontDirs = ArrayList<String>()
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            fun scanDir(docId: String, collectSubdirs: Boolean) {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                resolver.query(childrenUri, projection, null, null, null, cancellation)?.use { cursor ->
                    var scanned = 0
                    while (cursor.moveToNext() && scanned < MAX_SAF_CHILDREN && collected.size < MAX_SIBLING_FONTS) {
                        if (!isActive()) throw CancellationException("Font discovery cancelled")
                        scanned++
                        val childId = cursor.getString(0) ?: continue
                        val name = cursor.getString(1) ?: continue
                        val mime = cursor.getString(2)
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (collectSubdirs && isFontsDirectoryName(name)) fontDirs += childId
                            continue
                        }
                        if (!isSupportedFontFileName(name)) continue
                        val size = if (cursor.isNull(3)) null else cursor.getLong(3)
                        if (size != null && (size <= 0L || size > MAX_SIBLING_FONT_BYTES)) continue
                        collected += SiblingFontCandidate(
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId).toString(),
                            fileName = name,
                            sizeBytes = size,
                        )
                    }
                }
            }
            scanDir(parentDocId, collectSubdirs = true)
            for (fontDirId in fontDirs) {
                if (collected.size >= MAX_SIBLING_FONTS) break
                scanDir(fontDirId, collectSubdirs = false)
            }
            collected.distinctBy { it.fileName.lowercase() }.sortedBy { it.fileName.lowercase() }
        }
    }

    private fun discoverFromFile(
        mediaUri: Uri,
        mediaTitle: String?,
        preferredLanguage: TrackLanguage,
    ): List<SidecarSubtitleCandidate> {
        val file = mediaUri.path?.let(::File) ?: return emptyList()
        val videoName = resolveDisplayName(mediaTitle, file.name) ?: return emptyList()
        return scanLocalDirectory(file.parentFile, videoName, preferredLanguage)
    }

    private suspend fun discoverFromMediaStore(
        mediaUri: Uri,
        mediaTitle: String?,
        preferredLanguage: TrackLanguage,
    ): List<SidecarSubtitleCandidate> {
        val info = queryMediaStoreLocation(mediaUri)
        val videoName = resolveDisplayName(mediaTitle, info?.displayName) ?: return emptyList()

        // Full build with user-granted all-files access: scan the sibling filesystem directory directly.
        if (hasAllFilesAccess() && !info?.absolutePath.isNullOrBlank()) {
            val parent = File(info!!.absolutePath!!).parentFile
            val localMatches = scanLocalDirectory(parent, videoName, preferredLanguage)
            if (localMatches.isNotEmpty()) return localMatches
        }

        // Store & full fallback: if the user granted a SAF tree covering this relative directory, scan via SAF.
        val relativeDir = info?.relativeDirectory?.trim('/') ?: return emptyList()
        val matchingTree = findCoveringPrimarySafTree(relativeDir) ?: return emptyList()
        val targetDocId = if (relativeDir.isEmpty()) "primary:" else "primary:$relativeDir"
        return querySafDirectory(matchingTree, targetDocId, videoName, preferredLanguage)
    }

    private suspend fun discoverFromSafTree(
        mediaUri: Uri,
        mediaTitle: String?,
        preferredLanguage: TrackLanguage,
    ): List<SidecarSubtitleCandidate> {
        val authority = mediaUri.authority ?: return emptyList()
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(mediaUri) }.getOrNull() ?: return emptyList()
        val docId = runCatching { DocumentsContract.getDocumentId(mediaUri) }.getOrNull() ?: return emptyList()
        val videoName = resolveDisplayName(mediaTitle, queryDisplayName(mediaUri) ?: docId.substringAfterLast('/'))
            ?: return emptyList()
        val parentDocId = deriveSafParentDocumentId(treeDocId, docId) ?: return emptyList()
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, treeDocId)
        return querySafDirectory(treeUri, parentDocId, videoName, preferredLanguage)
    }

    private fun scanLocalDirectory(
        directory: File?,
        videoDisplayName: String,
        preferredLanguage: TrackLanguage,
    ): List<SidecarSubtitleCandidate> {
        if (directory == null || !directory.isDirectory || !directory.canRead()) return emptyList()
        val files = directory.listFiles() ?: return emptyList()
        val candidates = files.asSequence()
            .filter { it.isFile && SidecarSubtitleMatcher.isSubtitleFileName(it.name) }
            .take(MAX_DIR_SCAN_CANDIDATES)
            .map { file ->
                SidecarSubtitleCandidate(
                    uri = Uri.fromFile(file).toString(),
                    displayName = file.name,
                    sizeBytes = file.length(),
                )
            }
            .toList()
        return SidecarSubtitleMatcher.match(videoDisplayName, candidates, preferredLanguage)
    }

    private suspend fun querySafDirectory(
        treeUri: Uri,
        parentDocId: String,
        videoDisplayName: String,
        preferredLanguage: TrackLanguage,
    ): List<SidecarSubtitleCandidate> {
        val cancellation = CancellationSignal()
        val candidates = providerQueries.run(onCancel = { cancellation.cancel() }) { isActive ->
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            resolver.query(childrenUri, projection, null, null, null, cancellation)?.use { cursor ->
                val result = ArrayList<SidecarSubtitleCandidate>()
                var scanned = 0
                while (cursor.moveToNext() && scanned < MAX_SAF_CHILDREN) {
                    if (!isActive()) throw CancellationException("Subtitle discovery cancelled")
                    scanned++
                    val childId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    if (!SidecarSubtitleMatcher.isSubtitleFileName(name)) continue
                    val size = if (cursor.isNull(3)) null else cursor.getLong(3)
                    result += SidecarSubtitleCandidate(
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId).toString(),
                        displayName = name,
                        sizeBytes = size,
                    )
                }
                result
            }.orEmpty()
        }
        return SidecarSubtitleMatcher.match(videoDisplayName, candidates, preferredLanguage)
    }

    private fun queryMediaStoreLocation(uri: Uri): MediaStoreLocation? {
        val hasRelativePath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        @Suppress("DEPRECATION")
        val projection = if (hasRelativePath) {
            arrayOf(
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.RELATIVE_PATH,
            )
        } else {
            arrayOf(
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
            )
        }
        return runCatching {
            resolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                val relCol = if (hasRelativePath) cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
                val displayName = if (nameCol >= 0) cursor.getString(nameCol) else null
                val dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                val relativeDir = if (relCol >= 0) {
                    cursor.getString(relCol)?.trim('/')
                } else {
                    dataPath?.substringBeforeLast('/', "")?.substringAfter("/storage/emulated/0/", "")?.trim('/')
                }
                MediaStoreLocation(displayName, dataPath, relativeDir)
            }
        }.getOrNull()
    }

    private fun findCoveringPrimarySafTree(relativeDir: String): Uri? {
        val targetDocId = if (relativeDir.isEmpty()) "primary:" else "primary:$relativeDir"
        return resolver.persistedUriPermissions.asSequence()
            .filter { it.isReadPermission && it.uri.authority == EXTERNAL_STORAGE_AUTHORITY && DocumentsContract.isTreeUri(it.uri) }
            .map { it.uri }
            .firstOrNull { treeUri ->
                val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return@firstOrNull false
                primaryTreeCoversDocument(treeDocId, targetDocId)
            }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull()

    private fun resolveDisplayName(primary: String?, fallback: String?): String? {
        val first = primary?.trim()?.takeIf { it.contains('.') }
        if (first != null) return first
        return fallback?.trim()?.takeIf { it.contains('.') }
    }

    private data class MediaStoreLocation(
        val displayName: String?,
        val absolutePath: String?,
        val relativeDirectory: String?,
    )

    private companion object {
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
        const val TOTAL_TIMEOUT_MS = 1_500L
        const val MAX_DIR_SCAN_CANDIDATES = 256
        const val MAX_SAF_CHILDREN = 2_000
        const val MAX_SIBLING_FONTS = 64
        const val MAX_SIBLING_FONT_BYTES = 20L * 1024 * 1024
    }
}

internal fun deriveSafParentDocumentId(treeDocId: String, docId: String): String? {
    if (docId == treeDocId) return null
    val slash = docId.lastIndexOf('/')
    val candidate = when {
        slash > 0 -> docId.substring(0, slash)
        docId.contains(':') -> docId.substringBefore(':') + ":"
        else -> return null
    }
    return when {
        candidate == treeDocId -> candidate
        treeDocId.endsWith(":") && candidate.startsWith(treeDocId) -> candidate
        candidate.startsWith("$treeDocId/") -> candidate
        else -> null
    }
}

internal fun primaryTreeCoversDocument(treeDocId: String, targetDocId: String): Boolean {
    if (!treeDocId.startsWith("primary:") || !targetDocId.startsWith("primary:")) return false
    if (treeDocId == targetDocId) return true
    if (treeDocId == "primary:") return true
    return targetDocId.startsWith("$treeDocId/")
}
