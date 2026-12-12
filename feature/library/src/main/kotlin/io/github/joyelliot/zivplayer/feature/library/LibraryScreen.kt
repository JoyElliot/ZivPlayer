// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.core.media.LibraryFolder
import io.github.joyelliot.zivplayer.core.media.LibraryFolderStatus
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MEDIASTORE_FOLDER_ID
import io.github.joyelliot.zivplayer.core.media.MediaFileClassifier
import io.github.joyelliot.zivplayer.core.media.MediaStoreAccessState
import io.github.joyelliot.zivplayer.designsystem.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private enum class Filter { FOLDERS, ALL, VIDEO, AUDIO, FAVORITES, HIDDEN }
enum class LibraryMediaKind { VIDEO, AUDIO }
private enum class Sort { NAME, MODIFIED, SIZE }
private enum class Menu { HOME, SORT, MANAGE, MEDIA, MEDIA_INFO, FOLDER }
private const val MAX_LIBRARY_QUEUE_ITEMS = 500
private data class LibrarySnapshot(val request: Any, val media: List<LibraryMedia>, val directories: List<LibraryDirectory>)
private data class LibraryNavTarget(val browseMedia: Boolean, val folderId: String?, val path: String)

@Composable
fun LibraryScreen(
    folders: List<LibraryFolder>, media: List<LibraryMedia>,
    scanningFolderId: String?, scannedCount: Int, message: String?,
    onAddFolder: () -> Unit, onScan: (String) -> Unit, onCancelScan: () -> Unit,
    onRemoveFolder: (String) -> Unit, onOpen: (LibraryMedia) -> Unit,
    onFavorite: (LibraryMedia) -> Unit, onHidden: (LibraryMedia) -> Unit,
    onOpenQueue: (List<LibraryMedia>, Int) -> Unit = { items, index -> onOpen(items[index]) },
    onOpenFile: () -> Unit = {},
    onSettings: () -> Unit = {},
    onHistory: () -> Unit = {},
    onBrowseBackChanged: ((() -> Unit)?) -> Unit = {},
    foldersLoaded: Boolean = true,
    nowPlaying: @Composable () -> Unit = {},
    bottomPadding: Dp = 0.dp,
    mediaKind: LibraryMediaKind? = null,
    active: Boolean = true,
    mediaPreview: (@Composable (LibraryMedia) -> Unit)? = null,
    mediaAccess: MediaStoreAccessState = MediaStoreAccessState.FULL,
    onRequestMediaAccess: (() -> Unit)? = null,
    onRefreshSystemLibrary: (() -> Unit)? = null,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(Filter.FOLDERS) }
    var sort by rememberSaveable { mutableStateOf(Sort.NAME) }
    var sortDescending by rememberSaveable { mutableStateOf(false) }
    var selectedFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedPath by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf<Menu?>(null) }
    var actionFolder by remember { mutableStateOf<LibraryFolder?>(null) }
    var actionMedia by remember { mutableStateOf<LibraryMedia?>(null) }
    LaunchedEffect(active) { if (!active) { menu = null; actionFolder = null; actionMedia = null } }
    val selectedFolder = folders.firstOrNull { it.id == selectedFolderId }
    val browseMedia = selectedFolderId != null || filter != Filter.FOLDERS || search.isNotBlank()
    fun backToFolders() { selectedFolderId = null; selectedPath = ""; search = ""; searching = false; filter = Filter.FOLDERS }
    fun browseBack() {
        if (searching) { search = ""; searching = false } else backToFolders()
    }
    DisposableEffect(selectedFolderId, filter, searching) {
        onBrowseBackChanged(if (selectedFolderId != null || filter != Filter.FOLDERS || searching) ({ browseBack() }) else null)
        onDispose { onBrowseBackChanged(null) }
    }
    LaunchedEffect(foldersLoaded, folders, selectedFolderId) {
        if (foldersLoaded && selectedFolderId != null && selectedFolder == null) backToFolders()
    }
    val request = remember(media, folders, search, filter, sort, sortDescending, selectedFolderId, selectedPath, mediaKind) { Any() }
    val projection by produceState<LibrarySnapshot?>(null, request) {
        value = withContext(Dispatchers.Default) {
            val query = search.trim()
            val rootNames = folders.associate { it.id to it.name }
            val selected = media.filter { item ->
                (mediaKind == null || MediaFileClassifier.isAudio(item.title, item.mimeType) == (mediaKind == LibraryMediaKind.AUDIO)) &&
                    (selectedFolderId == null || (item.folderId == selectedFolderId && item.directoryPath() == selectedPath)) &&
                    (if (filter == Filter.HIDDEN) item.hidden else !item.hidden) &&
                    (query.isBlank() || item.title.contains(query, true) || item.relativePath.contains(query, true) || rootNames[item.folderId]?.contains(query, true) == true) &&
                    when (filter) {
                        Filter.VIDEO -> !MediaFileClassifier.isAudio(item.title, item.mimeType)
                        Filter.AUDIO -> MediaFileClassifier.isAudio(item.title, item.mimeType)
                        Filter.FAVORITES -> item.favorite
                        else -> true
                    }
            }
            val shown = when (sort) {
                Sort.NAME -> selected.sortedWith(
                    if (sortDescending) compareByDescending<LibraryMedia, String>(String.CASE_INSENSITIVE_ORDER) { it.title }.thenByDescending { it.relativePath }.thenBy { it.sourceUri.value }
                    else compareBy<LibraryMedia, String>(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.relativePath }.thenBy { it.sourceUri.value },
                )
                Sort.MODIFIED -> selected.sortedWith(
                    if (sortDescending) compareBy<LibraryMedia> { it.modifiedEpochMs ?: 0L }.thenBy { it.sourceUri.value }
                    else compareByDescending<LibraryMedia> { it.modifiedEpochMs ?: 0L }.thenBy { it.sourceUri.value },
                )
                Sort.SIZE -> selected.sortedWith(
                    if (sortDescending) compareBy<LibraryMedia> { it.sizeBytes ?: 0L }.thenBy { it.sourceUri.value }
                    else compareByDescending<LibraryMedia> { it.sizeBytes ?: 0L }.thenBy { it.sourceUri.value },
                )
            }
            val grouped = libraryDirectories(folders, shown)
            // Empty SAF grants remain reachable, so failed or unscanned folders can be repaired.
            val indexedRoots = shown.mapTo(hashSetOf()) { it.folderId }
            val empty = folders.filter {
                it.id != MEDIASTORE_FOLDER_ID && it.id !in indexedRoots &&
                    (search.isBlank() || it.name.contains(search.trim(), true))
            }.map { LibraryDirectory(it, "", emptyList()) }
            val all = grouped + empty
            val directories = when (sort) {
                Sort.NAME -> all.sortedWith(
                    if (sortDescending) compareByDescending<LibraryDirectory, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.key }
                    else compareBy<LibraryDirectory, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.key },
                )
                Sort.MODIFIED -> all.sortedWith(
                    if (sortDescending) compareBy<LibraryDirectory> { it.media.maxOfOrNull { file -> file.modifiedEpochMs ?: 0L } ?: 0L }.thenBy { it.key }
                    else compareByDescending<LibraryDirectory> { it.media.maxOfOrNull { file -> file.modifiedEpochMs ?: 0L } ?: 0L }.thenBy { it.key },
                )
                Sort.SIZE -> all.sortedWith(
                    if (sortDescending) compareBy<LibraryDirectory> { it.media.sumOf { file -> file.sizeBytes ?: 0L } }.thenBy { it.key }
                    else compareByDescending<LibraryDirectory> { it.media.sumOf { file -> file.sizeBytes ?: 0L } }.thenBy { it.key },
                )
            }
            LibrarySnapshot(request, shown, directories)
        }
    }
    // A result belongs to exactly one filter/index snapshot. Old rows cannot be played
    // during background recomputation after a query, hidden flag or directory changes.
    val currentProjection = projection?.takeIf { it.request === request }
    val shown = currentProjection?.media.orEmpty()
    val directories = currentProjection?.directories.orEmpty()
    val loading = !foldersLoaded || currentProjection == null
    val listState = rememberLazyListState()
    val scrollKey = listOf(selectedFolderId.orEmpty(), selectedPath, filter.name, search, sort.name, sortDescending.toString())
    var previousScrollKey by rememberSaveable { mutableStateOf(scrollKey) }
    LaunchedEffect(scrollKey) {
        if (previousScrollKey != scrollKey) { listState.scrollToItem(0); previousScrollKey = scrollKey }
    }
    val pageTitle = selectedFolder?.let { selectedPath.substringAfterLast('/').ifBlank { it.name } }
        ?: stringResource(when {
            filter == Filter.HIDDEN -> R.string.library_hidden
            filter == Filter.FAVORITES -> R.string.library_favorites
            mediaKind == LibraryMediaKind.VIDEO -> R.string.library_video
            mediaKind == LibraryMediaKind.AUDIO -> R.string.library_audio
            filter == Filter.FOLDERS -> R.string.library_title
            else -> filter.label()
        })
    ZivLibrarySurface(Modifier.fillMaxSize().windowInsetsPadding(ZivInsets.safeDrawing)) {
        ZivPageHeader(pageTitle, leading = if (selectedFolderId != null) ({
            ZivLibraryIconButton(ZivPlaybackIcon.BACK, stringResource(R.string.library_back_folders), ::browseBack)
        }) else null) {
            ZivLibraryIconButton(ZivPlaybackIcon.ADD, stringResource(R.string.library_add_folder), onAddFolder)
            ZivLibraryIconButton(ZivPlaybackIcon.SORT, stringResource(R.string.library_sort), { menu = Menu.SORT })
            ZivLibraryIconButton(ZivPlaybackIcon.MORE, stringResource(R.string.library_item_actions), { menu = Menu.HOME })
        }
        AnimatedContent(
            targetState = searching,
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(ZivMotion.QuickSpring, initialScale = 0.98f) togetherWith fadeOut(tween(120)))
                    .using(SizeTransform(clip = false))
            },
            label = "library_search_bar",
        ) { isSearching ->
            if (isSearching) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ZivTextField(search, { search = it.take(200) }, stringResource(R.string.library_search), Modifier.weight(1f))
                    ZivLibraryIconButton(ZivPlaybackIcon.CLOSE, stringResource(R.string.library_close_search), { searching = false; search = "" })
                }
            } else {
                ZivSearchEntry(stringResource(R.string.library_search), { searching = true }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val availableFilters = Filter.entries.filter {
                (mediaKind == null || it !in listOf(Filter.VIDEO, Filter.AUDIO)) &&
                    (selectedFolderId == null || it != Filter.FOLDERS)
            }
            availableFilters.forEach { item ->
                val chipSelected = if (selectedFolderId != null && filter == Filter.FOLDERS) item == Filter.ALL else filter == item
                ZivLibraryChip(stringResource(item.label()), chipSelected) { filter = item }
            }
        }
        AnimatedVisibility(
            visible = scanningFolderId != null,
            enter = fadeIn(tween(180)) + expandVertically(spring(dampingRatio = 0.90f, stiffness = 460f)),
            exit = fadeOut(tween(130)) + shrinkVertically(tween(140)),
        ) {
            ZivScanningBanner(
                text = pluralStringResource(R.plurals.library_found, scannedCount, scannedCount),
                cancelDescription = stringResource(R.string.library_cancel),
                onCancel = onCancelScan,
            )
        }
        var lastMessage by remember { mutableStateOf<String?>(null) }
        if (message != null) lastMessage = message
        AnimatedVisibility(
            visible = message != null,
            enter = fadeIn(tween(180)) + expandVertically(spring(dampingRatio = 0.90f, stiffness = 460f)),
            exit = fadeOut(tween(130)) + shrinkVertically(tween(140)),
        ) {
            lastMessage?.let { ZivStatusText(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
        }
        val showMediaAccessCard = onRequestMediaAccess != null &&
            ((mediaAccess == MediaStoreAccessState.DENIED && directories.isNotEmpty()) ||
                mediaAccess == MediaStoreAccessState.PARTIAL)
        AnimatedVisibility(
            visible = showMediaAccessCard,
            enter = fadeIn(tween(180)) + expandVertically(spring(dampingRatio = 0.90f, stiffness = 460f)),
            exit = fadeOut(tween(130)) + shrinkVertically(tween(140)),
        ) {
            if (onRequestMediaAccess != null) {
                ZivCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ZivLibraryText(
                            text = stringResource(
                                if (mediaAccess == MediaStoreAccessState.PARTIAL) R.string.library_partial_access_hint
                                else R.string.library_media_access_banner,
                            ),
                            modifier = Modifier.weight(1f),
                            secondary = true,
                        )
                        ZivSecondaryButton(
                            text = stringResource(
                                if (mediaAccess == MediaStoreAccessState.PARTIAL) R.string.library_manage_access
                                else R.string.library_allow_access,
                            ),
                            onClick = onRequestMediaAccess,
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = browseMedia,
            enter = fadeIn(tween(180)) + expandVertically(spring(dampingRatio = 0.90f, stiffness = 460f)),
            exit = fadeOut(tween(130)) + shrinkVertically(tween(140)),
        ) {
            val playAllLabel = stringResource(R.string.library_play_all)
            val folderPrefix = selectedFolder?.let { folder ->
                if (selectedPath.isEmpty()) "${folder.name} · " else "${folder.name} › $selectedPath · "
            }.orEmpty()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZivLibraryText(
                    text = folderPrefix + pluralStringResource(R.plurals.library_items, shown.size, shown.size),
                    modifier = Modifier.weight(1f).padding(start = 4.dp, end = 8.dp),
                    secondary = true,
                    maxLines = 1,
                )
                ZivPlayAllButton(
                    label = playAllLabel,
                    enabled = shown.isNotEmpty(),
                    onClick = {
                        val (window, startIdx) = buildLibraryQueueWindow(shown, 0)
                        onOpenQueue(window, startIdx)
                    },
                )
            }
        }
        var lastDirectories by remember { mutableStateOf<List<LibraryDirectory>>(emptyList()) }
        var lastShown by remember { mutableStateOf<List<LibraryMedia>>(emptyList()) }
        if (currentProjection != null) {
            if (!browseMedia) lastDirectories = currentProjection.directories
            else lastShown = currentProjection.media
        }
        val navTarget = LibraryNavTarget(browseMedia, selectedFolderId, selectedPath)
        AnimatedContent(
            targetState = navTarget,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val forward = targetState.browseMedia && !initialState.browseMedia
                val backward = !targetState.browseMedia && initialState.browseMedia
                val enter = when {
                    forward -> fadeIn(tween(200)) + slideInHorizontally(spring(dampingRatio = 0.90f, stiffness = 440f)) { it / 10 }
                    backward -> fadeIn(tween(200)) + slideInHorizontally(spring(dampingRatio = 0.90f, stiffness = 440f)) { -it / 10 }
                    else -> fadeIn(tween(180))
                }
                val exit = when {
                    forward -> fadeOut(tween(130)) + slideOutHorizontally(tween(130)) { -it / 12 }
                    backward -> fadeOut(tween(130)) + slideOutHorizontally(tween(130)) { it / 10 }
                    else -> fadeOut(tween(120))
                }
                (enter togetherWith exit).using(SizeTransform(clip = false))
            },
            label = "library_content_transition",
        ) { target ->
            val isActiveTarget = target == navTarget
            if (isActiveTarget && loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ZivLoadingIndicator() }
            } else {
                val branchListState = if (isActiveTarget) listState else rememberLazyListState()
                val branchDirectories = if (isActiveTarget) directories else lastDirectories
                val branchShown = if (isActiveTarget) shown else lastShown
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = branchListState,
                    contentPadding = PaddingValues(bottom = bottomPadding + 16.dp),
                ) {
                    if (!target.browseMedia) {
                        items(branchDirectories, key = { it.key }) { directory ->
                            val files = directory.media
                            val audio = directory.audioCount
                            val count = mediaCountText(files.size - audio, audio)
                            val status = folderStatus(directory.root.status)
                            val location = if (directory.path.isEmpty()) null else "${directory.root.name}/${directory.path}"
                            ZivLibraryRow(
                                directory.name,
                                listOfNotNull(count, location, status).joinToString(" · "),
                                ZivPlaybackIcon.FOLDER,
                                onClick = {
                                    if (isActiveTarget) {
                                        selectedFolderId = directory.root.id
                                        selectedPath = directory.path
                                        search = ""
                                        searching = false
                                    }
                                },
                                modifier = Modifier.animateItem(),
                                enabled = isActiveTarget,
                            ) {
                                ZivLibraryIconButton(ZivPlaybackIcon.MORE, stringResource(R.string.library_folder_actions, directory.name), {
                                    actionFolder = directory.root; menu = Menu.FOLDER
                                }, enabled = isActiveTarget)
                            }
                        }
                        if (isActiveTarget && !loading && branchDirectories.isEmpty()) item {
                            val canGrantMedia = mediaAccess == MediaStoreAccessState.DENIED && onRequestMediaAccess != null
                            ZivEmptyState(
                                icon = ZivPlaybackIcon.FOLDER,
                                message = stringResource(
                                    when {
                                        canGrantMedia -> R.string.library_media_access_hint
                                        folders.isEmpty() -> R.string.library_folder_hint
                                        else -> R.string.library_empty
                                    },
                                ),
                                action = when {
                                    canGrantMedia -> ({
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            ZivPrimaryButton(stringResource(R.string.library_allow_access), onRequestMediaAccess)
                                            ZivSecondaryButton(stringResource(R.string.library_add_folder), onAddFolder)
                                        }
                                    })
                                    folders.isEmpty() -> ({
                                        ZivPrimaryButton(stringResource(R.string.library_add_folder), onAddFolder)
                                    })
                                    else -> null
                                },
                            )
                        }
                    } else {
                        items(branchShown, key = { "${it.folderId}:${it.sourceUri.value}" }) { item ->
                            val audio = MediaFileClassifier.isAudio(item.title, item.mimeType)
                            val ext = item.title.substringAfterLast('.', "").uppercase(Locale.US).takeIf { it.length in 2..5 }
                            val favBadge = if (item.favorite) "★" else null
                            val detail = listOfNotNull(
                                favBadge,
                                ext,
                                item.sizeBytes?.let(::formatLibrarySize),
                                item.directoryPath().takeIf { it.isNotBlank() && target.folderId == null },
                            ).joinToString(" · ")
                            ZivLibraryRow(
                                item.title,
                                detail,
                                if (audio) ZivPlaybackIcon.AUDIO else ZivPlaybackIcon.PLAY,
                                onClick = {
                                    if (isActiveTarget) {
                                        val idx = branchShown.indexOf(item).coerceAtLeast(0)
                                        val (window, startIdx) = buildLibraryQueueWindow(branchShown, idx)
                                        onOpenQueue(window, startIdx)
                                    }
                                },
                                modifier = Modifier.animateItem(),
                                enabled = isActiveTarget,
                                leading = mediaPreview?.let { preview -> { preview(item) } },
                            ) {
                                ZivLibraryIconButton(
                                    ZivPlaybackIcon.MORE,
                                    stringResource(R.string.library_file_actions, item.title),
                                    { actionMedia = item; menu = Menu.MEDIA },
                                    enabled = isActiveTarget,
                                )
                            }
                        }
                        if (isActiveTarget && !loading && branchShown.isEmpty()) item {
                            ZivEmptyState(
                                icon = if (mediaKind == LibraryMediaKind.AUDIO) ZivPlaybackIcon.AUDIO else ZivPlaybackIcon.PLAY,
                                message = stringResource(R.string.library_empty),
                            )
                        }
                    }
                }
            }
        }
        nowPlaying()
    }
    menu?.takeIf { active }?.let { activeMenu ->
        ZivLibraryDialog(when (activeMenu) {
            Menu.SORT -> stringResource(R.string.library_sort)
            Menu.MANAGE -> stringResource(R.string.library_manage_folders)
            Menu.FOLDER -> actionFolder?.name.orEmpty()
            Menu.MEDIA -> actionMedia?.title.orEmpty()
            Menu.MEDIA_INFO -> stringResource(R.string.library_file_details)
            Menu.HOME -> stringResource(R.string.library_title)
        }, { menu = null }) {
            when (activeMenu) {
                Menu.HOME -> {
                    ZivLibraryMenuItem(stringResource(R.string.library_open_file), { menu = null; onOpenFile() })
                    if (onRefreshSystemLibrary != null && mediaAccess != MediaStoreAccessState.DENIED) {
                        ZivLibraryMenuItem(stringResource(R.string.library_refresh_device), { menu = null; onRefreshSystemLibrary() })
                    }
                    if (onRequestMediaAccess != null && mediaAccess != MediaStoreAccessState.FULL) {
                        ZivLibraryMenuItem(
                            stringResource(
                                if (mediaAccess == MediaStoreAccessState.PARTIAL) R.string.library_manage_access
                                else R.string.library_allow_access,
                            ),
                            { menu = null; onRequestMediaAccess() },
                        )
                    }
                    ZivLibraryMenuItem(stringResource(R.string.library_add_folder), { menu = null; onAddFolder() })
                    ZivLibraryMenuItem(stringResource(R.string.library_manage_folders), { menu = Menu.MANAGE })
                    ZivLibraryMenuItem(stringResource(R.string.library_hidden), { menu = null; selectedFolderId = null; filter = Filter.HIDDEN })
                }
                Menu.SORT -> {
                    Sort.entries.forEach { item ->
                        val isDefaultDesc = item != Sort.NAME
                        val effectiveDesc = if (isDefaultDesc) !sortDescending else sortDescending
                        val arrow = if (sort == item) (if (effectiveDesc) " ↓" else " ↑") else ""
                        ZivLibraryMenuItem(stringResource(when (item) {
                            Sort.NAME -> R.string.library_sort_name
                            Sort.MODIFIED -> R.string.library_sort_modified
                            Sort.SIZE -> R.string.library_sort_size
                        }) + arrow, {
                            if (sort == item) sortDescending = !sortDescending
                            else { sort = item; sortDescending = false }
                            menu = null
                        }, sort == item)
                    }
                    ZivLibraryMenuItem(
                        stringResource(if (sortDescending) R.string.library_sort_ascending else R.string.library_sort_descending),
                        { sortDescending = !sortDescending; menu = null },
                    )
                }
                Menu.MANAGE -> {
                    val customFolders = folders.filterNot { it.id == MEDIASTORE_FOLDER_ID }
                    customFolders.forEach { folder -> ZivLibraryMenuItem(folder.name, { actionFolder = folder; menu = Menu.FOLDER }) }
                    ZivLibraryMenuItem(stringResource(R.string.library_add_folder), { menu = null; onAddFolder() })
                }
                Menu.FOLDER -> actionFolder?.let { folder ->
                    if (folder.id == MEDIASTORE_FOLDER_ID) {
                        ZivLibraryText(stringResource(R.string.library_device_scope), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), secondary = true)
                        if (onRefreshSystemLibrary != null) {
                            ZivLibraryMenuItem(stringResource(R.string.library_refresh_device), { menu = null; onRefreshSystemLibrary() })
                        }
                        if (onRequestMediaAccess != null && mediaAccess != MediaStoreAccessState.FULL) {
                            ZivLibraryMenuItem(stringResource(R.string.library_manage_access), { menu = null; onRequestMediaAccess() })
                        }
                    } else {
                        ZivLibraryText(stringResource(R.string.library_source_scope, folder.name), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), secondary = true)
                        folderStatus(folder.status)?.let { ZivLibraryText(it, Modifier.padding(horizontal = 24.dp), secondary = true) }
                        folder.message?.let { ZivLibraryText(it, Modifier.padding(horizontal = 24.dp), secondary = true) }
                        ZivLibraryMenuItem(stringResource(if (folder.id == scanningFolderId) R.string.library_cancel else R.string.library_rescan), {
                            menu = null; if (folder.id == scanningFolderId) onCancelScan() else onScan(folder.id)
                        })
                        ZivLibraryMenuItem(stringResource(R.string.library_remove), { menu = null; onRemoveFolder(folder.id) })
                    }
                }
                Menu.MEDIA -> actionMedia?.let { file ->
                    ZivLibraryMenuItem(stringResource(R.string.library_file_details), { menu = Menu.MEDIA_INFO })
                    ZivLibraryMenuItem(stringResource(if (file.favorite) R.string.library_unfavorite else R.string.library_favorite), { menu = null; onFavorite(file) })
                    ZivLibraryMenuItem(stringResource(if (file.hidden) R.string.library_unhide else R.string.library_hide), { menu = null; onHidden(file) })
                }
                Menu.MEDIA_INFO -> actionMedia?.let { file ->
                    val folderName = folders.firstOrNull { it.id == file.folderId }?.name
                    val fullPath = listOfNotNull(folderName, file.relativePath.takeIf { it.isNotBlank() }).joinToString("/")
                    val unknown = stringResource(R.string.library_detail_unknown)
                    val modifiedText = file.modifiedEpochMs?.takeIf { it > 0L }?.let {
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
                    } ?: unknown
                    val statusParts = buildList {
                        if (file.favorite) add(stringResource(R.string.library_favorites))
                        if (file.hidden) add(stringResource(R.string.library_hidden))
                    }.ifEmpty { listOf(stringResource(R.string.library_detail_normal)) }.joinToString(" · ")
                    ZivKeyValueRow(stringResource(R.string.library_detail_path), fullPath.ifBlank { file.title })
                    ZivKeyValueRow(stringResource(R.string.library_detail_type), file.mimeType ?: unknown)
                    ZivKeyValueRow(stringResource(R.string.library_detail_size), file.sizeBytes?.let(::formatLibrarySize) ?: unknown)
                    ZivKeyValueRow(stringResource(R.string.library_detail_modified), modifiedText)
                    ZivKeyValueRow(stringResource(R.string.library_detail_status), statusParts)
                }
            }
        }
    }
}

private fun Filter.label() = when (this) {
    Filter.FOLDERS -> R.string.library_folders_tab
    Filter.ALL -> R.string.library_all
    Filter.VIDEO -> R.string.library_video
    Filter.AUDIO -> R.string.library_audio
    Filter.FAVORITES -> R.string.library_favorites
    Filter.HIDDEN -> R.string.library_hidden
}

@Composable
private fun mediaCountText(video: Int, audio: Int): String = listOfNotNull(
    if (video > 0) pluralStringResource(R.plurals.library_videos, video, video) else null,
    if (audio > 0) pluralStringResource(R.plurals.library_audios, audio, audio) else null,
).joinToString(" · ").ifEmpty { pluralStringResource(R.plurals.library_items, 0, 0) }

@Composable
private fun folderStatus(status: LibraryFolderStatus): String? = when (status) {
    LibraryFolderStatus.READY -> null
    LibraryFolderStatus.NEVER_SCANNED -> stringResource(R.string.library_never_scanned)
    LibraryFolderStatus.SCANNING -> stringResource(R.string.library_scanning)
    LibraryFolderStatus.INTERRUPTED -> stringResource(R.string.library_interrupted)
    LibraryFolderStatus.ACCESS_LOST -> stringResource(R.string.library_access_lost)
    LibraryFolderStatus.FAILED -> stringResource(R.string.library_failed)
}

private fun formatLibrarySize(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "${bytes / 1_073_741_824}.${bytes % 1_073_741_824 * 10 / 1_073_741_824} GB"
    bytes >= 1_048_576 -> "${bytes / 1_048_576}.${bytes % 1_048_576 * 10 / 1_048_576} MB"
    else -> "${bytes / 1024} KB"
}

internal fun buildLibraryQueueWindow(
    items: List<LibraryMedia>,
    clickedIndex: Int,
    maxSize: Int = MAX_LIBRARY_QUEUE_ITEMS,
): Pair<List<LibraryMedia>, Int> {
    require(items.isNotEmpty() && maxSize > 0)
    val clampedIndex = clickedIndex.coerceIn(items.indices)
    if (items.size <= maxSize) return items.toList() to clampedIndex
    val windowStart = (clampedIndex - maxSize / 2).coerceIn(0, items.size - maxSize)
    return items.subList(windowStart, windowStart + maxSize).toList() to (clampedIndex - windowStart)
}
