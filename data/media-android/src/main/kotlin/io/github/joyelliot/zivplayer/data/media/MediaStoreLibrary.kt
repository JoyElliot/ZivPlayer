// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.data.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import io.github.joyelliot.zivplayer.core.media.DurableMediaUri
import io.github.joyelliot.zivplayer.core.media.LibraryFolder
import io.github.joyelliot.zivplayer.core.media.LibraryFolderStatus
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MEDIASTORE_FOLDER_ID
import io.github.joyelliot.zivplayer.core.media.MediaStoreAccessState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.Locale

/** Automatic device media catalog backed by Android MediaStore with live ContentObserver updates. */
class MediaStoreLibrary(
    context: Context,
    private val hasAllFilesAccess: () -> Boolean = { false },
) : Closeable {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = appContext.getSharedPreferences(FLAGS_PREFS, Context.MODE_PRIVATE)
    private val flagsState = MutableStateFlow(readFlags())
    private val rawMedia = MutableStateFlow<List<LibraryMedia>>(emptyList())
    private val videoAccessState = MutableStateFlow(MediaStoreAccessState.DENIED)
    private val audioAccessState = MutableStateFlow(MediaStoreAccessState.DENIED)
    private val refreshRequests = MutableSharedFlow<Long>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refreshRequests.tryEmit(OBSERVER_DEBOUNCE_MS)
        }
    }

    val videoAccess: Flow<MediaStoreAccessState> = videoAccessState
    val audioAccess: Flow<MediaStoreAccessState> = audioAccessState

    val media: Flow<List<LibraryMedia>> = combine(rawMedia, flagsState) { items, flags ->
        items.map { item ->
            val key = item.sourceUri.value
            item.copy(favorite = key in flags.favorites, hidden = key in flags.hidden)
        }
    }

    val folders: Flow<List<LibraryFolder>> = rawMedia.map { items ->
        if (items.isEmpty()) emptyList()
        else listOf(
            LibraryFolder(
                id = MEDIASTORE_FOLDER_ID,
                sourceUri = DurableMediaUri(MediaStore.Files.getContentUri("external").toString()),
                name = appContext.getString(R.string.data_device_media),
                status = LibraryFolderStatus.READY,
                lastScanEpochMs = System.currentTimeMillis(),
                mediaCount = items.size,
            ),
        )
    }

    init {
        runCatching {
            resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
            resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        }
        scope.launch {
            refreshRequests.collectLatest { debounceMs ->
                if (debounceMs > 0L) delay(debounceMs)
                reloadNow()
            }
        }
        refresh()
    }

    fun refresh() {
        refreshRequests.tryEmit(0L)
    }

    suspend fun setFavorite(sourceUri: DurableMediaUri, favorite: Boolean) =
        setFavorites(listOf(sourceUri), favorite)

    suspend fun setFavorites(sourceUris: Collection<DurableMediaUri>, favorite: Boolean) = withContext(Dispatchers.IO) {
        if (sourceUris.isEmpty()) return@withContext
        val keys = sourceUris.mapTo(HashSet(sourceUris.size)) { it.value }
        updateFlags { current ->
            val next = if (favorite) current.favorites + keys else current.favorites - keys
            current.copy(favorites = next)
        }
    }

    suspend fun setHidden(sourceUri: DurableMediaUri, hidden: Boolean) =
        setHiddenBatch(listOf(sourceUri), hidden)

    suspend fun setHiddenBatch(sourceUris: Collection<DurableMediaUri>, hidden: Boolean) = withContext(Dispatchers.IO) {
        if (sourceUris.isEmpty()) return@withContext
        val keys = sourceUris.mapTo(HashSet(sourceUris.size)) { it.value }
        updateFlags { current ->
            val next = if (hidden) current.hidden + keys else current.hidden - keys
            current.copy(hidden = next)
        }
    }

    override fun close() {
        runCatching { resolver.unregisterContentObserver(observer) }
    }

    private fun reloadNow() {
        val videoState = resolveVideoAccess()
        val audioState = resolveAudioAccess()
        videoAccessState.value = videoState
        audioAccessState.value = audioState

        val items = ArrayList<LibraryMedia>()
        if (videoState != MediaStoreAccessState.DENIED) {
            queryCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, items)
        }
        if (audioState != MediaStoreAccessState.DENIED && items.size < MAX_MEDIA_ITEMS) {
            queryCollection(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, items)
        }
        rawMedia.value = items
    }

    private fun resolveVideoAccess(): MediaStoreAccessState {
        if (hasAllFilesAccess()) return MediaStoreAccessState.FULL
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            when {
                hasPermission(Manifest.permission.READ_MEDIA_VIDEO) -> MediaStoreAccessState.FULL
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    hasPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaStoreAccessState.PARTIAL
                else -> MediaStoreAccessState.DENIED
            }
        } else {
            if (hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE)) MediaStoreAccessState.FULL
            else MediaStoreAccessState.DENIED
        }
    }

    private fun resolveAudioAccess(): MediaStoreAccessState {
        if (hasAllFilesAccess()) return MediaStoreAccessState.FULL
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (hasPermission(Manifest.permission.READ_MEDIA_AUDIO)) MediaStoreAccessState.FULL
            else MediaStoreAccessState.DENIED
        } else {
            if (hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE)) MediaStoreAccessState.FULL
            else MediaStoreAccessState.DENIED
        }
    }

    private fun hasPermission(permission: String): Boolean =
        appContext.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun queryCollection(collectionUri: Uri, target: MutableList<LibraryMedia>) {
        val hasModernColumns = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val isVideoCollection = collectionUri == MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = if (hasModernColumns) {
            if (isVideoCollection) {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.DURATION,
                    MediaStore.MediaColumns.WIDTH,
                    MediaStore.MediaColumns.HEIGHT,
                )
            } else {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.DURATION,
                )
            }
        } else {
            @Suppress("DEPRECATION")
            if (isVideoCollection) {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.DATA,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.Video.VideoColumns.DURATION,
                    MediaStore.MediaColumns.WIDTH,
                    MediaStore.MediaColumns.HEIGHT,
                )
            } else {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.DATA,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.Audio.AudioColumns.DURATION,
                )
            }
        }
        val selection = if (hasModernColumns) {
            "${MediaStore.MediaColumns.SIZE} > 0 AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
        } else {
            "${MediaStore.MediaColumns.SIZE} > 0"
        }
        val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"

        runCatching {
            resolver.query(collectionUri, projection, selection, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val pathCol = if (hasModernColumns) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else {
                    @Suppress("DEPRECATION")
                    cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                }
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modifiedCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val durationCol = if (hasModernColumns) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
                } else {
                    cursor.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)
                }
                val widthCol = if (isVideoCollection) cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH) else -1
                val heightCol = if (isVideoCollection) cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT) else -1
                if (idCol < 0) return

                val untitled = appContext.getString(R.string.data_untitled_media)
                while (cursor.moveToNext() && target.size < MAX_MEDIA_ITEMS) {
                    val id = cursor.getLong(idCol)
                    val title = if (nameCol >= 0) {
                        cursor.getString(nameCol)?.takeIf { it.isNotBlank() }?.take(512) ?: untitled
                    } else {
                        untitled
                    }
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol)?.takeIf { it.isNotBlank() } else null
                    val rawPath = if (pathCol >= 0) cursor.getString(pathCol) else null
                    val relativePath = buildMediaStoreRelativePath(rawPath, title, isAbsoluteDataPath = !hasModernColumns)
                    val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) {
                        cursor.getLong(sizeCol).takeIf { it > 0L }
                    } else {
                        null
                    }
                    val modifiedMs = if (modifiedCol >= 0 && !cursor.isNull(modifiedCol)) {
                        cursor.getLong(modifiedCol).takeIf { it > 0L }?.let { it * 1000L }
                    } else {
                        null
                    }
                    val durationMs = if (durationCol >= 0 && !cursor.isNull(durationCol)) {
                        cursor.getLong(durationCol).takeIf { it > 0L }
                    } else {
                        null
                    }
                    val width = if (widthCol >= 0 && !cursor.isNull(widthCol)) {
                        cursor.getInt(widthCol).takeIf { it > 0 }
                    } else {
                        null
                    }
                    val height = if (heightCol >= 0 && !cursor.isNull(heightCol)) {
                        cursor.getInt(heightCol).takeIf { it > 0 }
                    } else {
                        null
                    }
                    val contentUri = ContentUris.withAppendedId(collectionUri, id).toString()
                    target += LibraryMedia(
                        folderId = MEDIASTORE_FOLDER_ID,
                        sourceUri = DurableMediaUri(contentUri),
                        title = title,
                        mimeType = mime,
                        relativePath = relativePath,
                        sizeBytes = size,
                        modifiedEpochMs = modifiedMs,
                        durationMs = durationMs,
                        videoWidth = width,
                        videoHeight = height,
                    )
                }
            }
        }
    }

    private fun readFlags(): MediaStoreFlags = MediaStoreFlags(
        favorites = prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty().toSet(),
        hidden = prefs.getStringSet(KEY_HIDDEN, emptySet()).orEmpty().toSet(),
    )

    @Synchronized
    private fun updateFlags(transform: (MediaStoreFlags) -> MediaStoreFlags) {
        val updated = transform(flagsState.value)
        flagsState.value = updated
        prefs.edit()
            .putStringSet(KEY_FAVORITES, HashSet(updated.favorites))
            .putStringSet(KEY_HIDDEN, HashSet(updated.hidden))
            .apply()
    }

    private data class MediaStoreFlags(
        val favorites: Set<String> = emptySet(),
        val hidden: Set<String> = emptySet(),
    )

    private companion object {
        const val FLAGS_PREFS = "ziv_mediastore_flags"
        const val KEY_FAVORITES = "favorite_uris"
        const val KEY_HIDDEN = "hidden_uris"
        const val MAX_MEDIA_ITEMS = 50_000
        const val OBSERVER_DEBOUNCE_MS = 400L
    }
}

internal fun buildMediaStoreRelativePath(
    rawDirectoryOrFilePath: String?,
    displayName: String,
    isAbsoluteDataPath: Boolean = false,
): String {
    val dir = rawDirectoryOrFilePath?.let { raw ->
        if (isAbsoluteDataPath) {
            raw.substringBeforeLast('/', "").substringAfter("/storage/emulated/0/", "")
        } else {
            raw
        }
    }?.trim('/')?.takeIf { it.isNotBlank() }
    return if (dir != null) "$dir/$displayName" else displayName
}

/** Merges SAF-indexed items with system MediaStore items, preferring SAF entries when both reference the same file. */
fun mergeLibraryMedia(
    safMedia: List<LibraryMedia>,
    systemMedia: List<LibraryMedia>,
): List<LibraryMedia> {
    if (safMedia.isEmpty()) return systemMedia
    if (systemMedia.isEmpty()) return safMedia
    val safFingerprints = safMedia.mapTo(HashSet(safMedia.size)) { item ->
        item.title.lowercase(Locale.ROOT) to item.sizeBytes
    }
    val safUris = safMedia.mapTo(HashSet(safMedia.size)) { it.sourceUri.value }
    val filteredSystem = systemMedia.filter { item ->
        item.sourceUri.value !in safUris &&
            (item.sizeBytes == null || (item.title.lowercase(Locale.ROOT) to item.sizeBytes) !in safFingerprints)
    }
    return safMedia + filteredSystem
}
