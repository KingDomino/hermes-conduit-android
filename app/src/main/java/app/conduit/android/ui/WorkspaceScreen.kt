package app.conduit.android.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.data.WorkspaceApi
import app.conduit.android.data.WorkspaceFileKind
import app.conduit.android.data.WorkspacePaths
import app.conduit.android.data.WorkspaceRootOption
import app.conduit.android.data.tr
import app.conduit.android.net.dashboardErrorMessage
import app.conduit.android.proto.ProjectSummary
import app.conduit.android.proto.WorkspaceEntry
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import coil3.ImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The Folder screen: the open chat's working folder, or a project's, as a
 * tree that opens a file in a viewer (iOS `WorkspaceFolderView` +
 * `WorkspaceFileSheet`, V2WorkspaceViews.swift:60-1852). Text and code show
 * with line numbers, Markdown is drawn, and a picture opens in the app's
 * picture viewer. Read-only: the plugin's make, rename, move, duplicate,
 * delete, upload and search routes are not ported.
 */
@Composable
fun WorkspaceScreen(
    connection: ConduitConnection,
    profile: String,
    initialPath: String?,
    onBack: () -> Unit,
) {
    val api = remember(connection) { connection.workspaceApi() }
    val controller = remember(connection, profile) { WorkspaceController(connection, api, profile) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(initialPath) { controller.start(initialPath) }

    var viewing by remember { mutableStateOf<WorkspaceEntry?>(null) }
    var gallery by remember { mutableStateOf<GalleryRequest?>(null) }
    var showsRecent by remember { mutableStateOf(false) }

    // The pictures in the open folders, so one opens among them, as a chat's
    // do (iOS `openImage`).
    val images = remember(controller.entries) {
        controller.entries.values.flatten()
            .filter { !it.isDirectory && WorkspaceFileKind.forName(it.name) == WorkspaceFileKind.Picture }
            .distinctBy { it.path }
    }
    val imageLoader = remember(api, profile, context) {
        ImageLoader.Builder(context)
            .components {
                add(GatewayPictureFetcherFactory { path -> api?.imageBytes(path, profile) })
            }
            .build()
    }

    fun open(entry: WorkspaceEntry) {
        if (entry.isDirectory) {
            scope.launch { controller.toggle(entry) }
            return
        }
        if (WorkspaceFileKind.forName(entry.name) == WorkspaceFileKind.Picture) {
            val listed = if (images.any { it.path == entry.path }) images else listOf(entry)
            gallery = GalleryRequest(
                pictures = listed.map { Picture(it.path, it.name) },
                index = listed.indexOfFirst { it.path == entry.path }.coerceAtLeast(0),
            )
        } else {
            viewing = entry
        }
    }

    val root = controller.roots.firstOrNull { it.path == controller.root }
    val rows = controller.rows()

    ConduitBackdrop {
        Column(modifier = Modifier.fillMaxSize()) {
            WorkspaceHeader(
                root = root,
                roots = controller.roots,
                onBack = onBack,
                onPickRoot = { option -> scope.launch { controller.open(option.path) } },
                onRefresh = { scope.launch { controller.refresh() } },
            )

            when {
                controller.root == null -> WorkspaceUnavailable(
                    title = tr("No Folder Yet"),
                    detail = controller.error ?: tr("Your projects' folders show here."),
                    onRetry = controller.error?.let {
                        { scope.launch { controller.start(initialPath) } }
                    },
                )
                controller.error != null && controller.root?.let { controller.entries[it] } == null ->
                    WorkspaceUnavailable(
                        title = tr("This folder couldn't load"),
                        detail = controller.error.orEmpty(),
                        onRetry = { scope.launch { controller.refresh() } },
                    )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (controller.recent.isNotEmpty()) {
                        item(key = "recent-header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showsRecent = !showsRecent }
                                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = tr("Recently Changed"),
                                    color = ConduitColors.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    if (showsRecent) ConduitIcons.ChevronDown else ConduitIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = ConduitColors.TextSecondary,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                        if (showsRecent) {
                            items(controller.recent.take(12), key = { "recent-${it.path}" }) { entry ->
                                WorkspaceTreeRow(
                                    entry = entry,
                                    depth = 0,
                                    expanded = false,
                                    loading = false,
                                    detail = controller.relativeLocation(entry),
                                    onClick = { open(entry) },
                                )
                            }
                        }
                    }

                    item(key = "files-header") {
                        Text(
                            text = tr("Files"),
                            color = ConduitColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                        )
                    }
                    if (rows.isEmpty()) {
                        item(key = "empty") {
                            Box(modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (controller.loading.isNotEmpty()) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = ConduitColors.TextSecondary,
                                            strokeWidth = 1.5.dp,
                                        )
                                    } else {
                                        Text(tr("Empty Folder"), color = ConduitColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                        Text(tr("Nothing in this folder yet."), color = ConduitColors.TextSecondary, fontSize = 14.sp)
                                    }
                                }
                            }
                        }
                    } else {
                        items(rows, key = { it.first.path }) { (entry, depth) ->
                            WorkspaceTreeRow(
                                entry = entry,
                                depth = depth,
                                expanded = controller.expanded.contains(entry.path),
                                loading = controller.loading.contains(entry.path),
                                detail = controller.detail(entry, context),
                                onClick = { open(entry) },
                            )
                        }
                    }
                }
            }
        }
    }

    viewing?.let { entry ->
        WorkspaceFileViewer(
            api = api,
            profile = profile,
            entry = entry,
            onClose = { viewing = null },
        )
    }

    gallery?.let { request ->
        PictureViewer(
            pictures = request.pictures,
            startIndex = request.index,
            imageLoader = imageLoader,
            onBytes = { url -> api?.imageBytes(url, profile) },
            onClose = { gallery = null },
        )
    }
}

/** What the picture viewer shows, and which picture was tapped. */
private data class GalleryRequest(val pictures: List<Picture>, val index: Int)

/**
 * The open folders: the root, its listing, which folders are expanded, and
 * the files changed lately (iOS `WorkspaceExplorer`, trimmed to reading).
 */
private class WorkspaceController(
    private val connection: ConduitConnection,
    private val api: WorkspaceApi?,
    private val profile: String,
) {
    var roots by mutableStateOf<List<WorkspaceRootOption>>(emptyList())
        private set
    var root by mutableStateOf<String?>(null)
        private set
    var entries by mutableStateOf<Map<String, List<WorkspaceEntry>>>(emptyMap())
    var expanded by mutableStateOf<Set<String>>(emptySet())
        private set
    var loading by mutableStateOf<Set<String>>(emptySet())
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var recent by mutableStateOf<List<WorkspaceEntry>>(emptyList())
        private set

    /** The folders to open: the chat's own, then the projects' (iOS `workspaceRoots`). */
    suspend fun start(initialPath: String?) {
        if (roots.isEmpty()) roots = loadRoots(initialPath)
        roots.firstOrNull()?.let { if (root == null) open(it.path) }
    }

    private suspend fun loadRoots(initialPath: String?): List<WorkspaceRootOption> {
        val options = ArrayList<WorkspaceRootOption>()
        val chat = initialPath?.trim()?.takeIf { it.isNotEmpty() }
        if (chat != null) options += WorkspaceRootOption(chat, tr("This chat's folder"), isChat = true)
        val projects: List<ProjectSummary> = try {
            connection.projects(profile)
        } catch (t: CancellationException) {
            throw t
        } catch (t: Throwable) {
            // With no chat folder to open, this failure is the screen's to show.
            if (options.isEmpty()) error = message(t)
            emptyList()
        }
        projects.forEach { project ->
            val path = project.primaryPath?.trim().orEmpty()
            if (path.isEmpty()) return@forEach
            val seen = options.any { WorkspacePaths.normalized(it.path) == WorkspacePaths.normalized(path) }
            if (!seen) options += WorkspaceRootOption(path, project.title)
        }
        return options
    }

    /** Opens [path] from scratch: another root's folders aren't this one's. */
    suspend fun open(path: String) {
        if (root == path && entries[path] != null) return
        root = path
        entries = emptyMap()
        expanded = emptySet()
        error = null
        recent = emptyList()
        load(path)
        loadRecent()
    }

    /** The open folders again (pull to refresh, and a chat's files changing). */
    suspend fun refresh() {
        val scope = root ?: return
        val folders = listOf(scope) + expanded.toList()
        folders.forEach { load(it) }
        loadRecent()
    }

    /** Opens or closes [entry]; a folder that can't be read stays closed (iOS `toggle`). */
    suspend fun toggle(entry: WorkspaceEntry) {
        if (!entry.isDirectory) return
        if (expanded.contains(entry.path)) {
            expanded = expanded - entry.path
            return
        }
        expanded = expanded + entry.path
        if (entries[entry.path] == null && !load(entry.path)) expanded = expanded - entry.path
    }

    /** The tree as rows: each folder's entries under it while it's expanded. */
    fun rows(): List<Pair<WorkspaceEntry, Int>> {
        val scope = root ?: return emptyList()
        return flatten(scope, 0)
    }

    private fun flatten(folder: String, depth: Int): List<Pair<WorkspaceEntry, Int>> =
        (entries[folder] ?: emptyList()).flatMap { entry ->
            val row = listOf(entry to depth)
            if (entry.isDirectory && expanded.contains(entry.path)) row + flatten(entry.path, depth + 1) else row
        }

    /** A file's size and modified date (iOS `details`). */
    fun detail(entry: WorkspaceEntry, context: android.content.Context): String {
        if (entry.isDirectory) return ""
        val parts = ArrayList<String>()
        entry.size?.let { parts += Formatter.formatShortFileSize(context, it) }
        entry.modified?.let { parts += WorkspacePaths.dateText(it) }
        return parts.joinToString(" · ")
    }

    /** Where a file sits in the open folder, and when it changed (iOS `relativeLocation`). */
    fun relativeLocation(entry: WorkspaceEntry): String {
        val scope = root ?: return entry.path
        val place = WorkspacePaths.relative(entry.path, scope) ?: entry.path
        val parts = listOf(place, entry.modified?.let { WorkspacePaths.dateText(it) } ?: "").filter { it.isNotEmpty() }
        return parts.joinToString(" · ")
    }

    private suspend fun load(folder: String): Boolean {
        val api = api ?: run {
            error = tr("Connect to Hermes to browse its files.")
            return false
        }
        val scope = root ?: return false
        loading = loading + folder
        try {
            val listing = api.list(scope, folder, profile)
            entries = entries + (folder to listing.entries)
            error = null
            return true
        } catch (t: CancellationException) {
            throw t
        } catch (t: Throwable) {
            if (folder == scope || entries[folder] == null) error = message(t)
            return false
        } finally {
            loading = loading - folder
        }
    }

    private suspend fun loadRecent() {
        val api = api ?: return
        val scope = root ?: return
        val found = try {
            api.recent(scope, profile)
        } catch (t: CancellationException) {
            throw t
        } catch (_: Throwable) {
            return
        }
        if (root == scope) recent = found
    }

    private fun message(t: Throwable): String = dashboardErrorMessage(t)
}

@Composable
private fun WorkspaceHeader(
    root: WorkspaceRootOption?,
    roots: List<WorkspaceRootOption>,
    onBack: () -> Unit,
    onPickRoot: (WorkspaceRootOption) -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassCircleButton(contentDescription = tr("Back"), onClick = onBack) {
            Icon(
                ConduitIcons.ChevronBack,
                contentDescription = null,
                tint = ConduitColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            var menuOpen by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = roots.size > 1) { menuOpen = true }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    ConduitIcons.Folder,
                    contentDescription = null,
                    tint = ConduitColors.Accent,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(
                        text = root?.title ?: tr("No folder"),
                        color = ConduitColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    root?.path?.let { path ->
                        Text(
                            text = path,
                            color = ConduitColors.TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (roots.size > 1) {
                    Icon(
                        ConduitIcons.ChevronDown,
                        contentDescription = null,
                        tint = ConduitColors.TextSecondary,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                roots.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.title) },
                        leadingIcon = {
                            Icon(
                                ConduitIcons.Folder,
                                contentDescription = null,
                                tint = if (option.isChat) ConduitColors.Accent else ConduitColors.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onPickRoot(option)
                        },
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .size(40.dp)
                .clickable(onClick = onRefresh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                ConduitIcons.Refresh,
                contentDescription = tr("Refresh"),
                tint = ConduitColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** One row of the tree: a folder with its chevron, or a file (iOS `treeRow`). */
@Composable
private fun WorkspaceTreeRow(
    entry: WorkspaceEntry,
    depth: Int,
    expanded: Boolean,
    loading: Boolean,
    detail: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(onClick = onClick)
            .padding(start = 8.dp + (depth * 16).dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (entry.isDirectory) {
            Icon(
                if (expanded) ConduitIcons.ChevronDown else ConduitIcons.ChevronRight,
                contentDescription = null,
                tint = ConduitColors.TextSecondary,
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Icon(
            if (entry.isDirectory) ConduitIcons.Folder else ConduitIcons.DocText,
            contentDescription = null,
            tint = if (entry.isDirectory) ConduitColors.Accent else ConduitColors.TextSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                color = ConduitColors.TextPrimary,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotEmpty()) {
                Text(
                    text = detail,
                    color = ConduitColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (loading) {
            Spacer(Modifier.width(6.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = ConduitColors.TextSecondary,
                strokeWidth = 1.5.dp,
            )
        }
    }
}

@Composable
private fun WorkspaceUnavailable(title: String, detail: String, onRetry: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            ConduitIcons.Folder,
            contentDescription = null,
            tint = ConduitColors.TextSecondary,
            modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.size(10.dp))
        Text(title, color = ConduitColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            text = detail,
            color = ConduitColors.TextSecondary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (onRetry != null) {
            Text(
                text = tr("Try Again"),
                color = ConduitColors.Accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 12.dp).clickable(onClick = onRetry),
            )
        }
    }
}
