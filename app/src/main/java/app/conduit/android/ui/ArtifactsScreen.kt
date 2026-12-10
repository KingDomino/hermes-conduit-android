package app.conduit.android.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.data.ArtifactFilter
import app.conduit.android.data.ArtifactItem
import app.conduit.android.data.ArtifactKind
import app.conduit.android.data.ArtifactLogic
import app.conduit.android.data.ArtifactOpenKind
import app.conduit.android.data.ArtifactParse
import app.conduit.android.data.ArtifactsApi
import app.conduit.android.data.DataURLLimits
import app.conduit.android.data.HtmlPreviewDocument
import app.conduit.android.data.tr
import app.conduit.android.net.DashboardHttpException
import app.conduit.android.proto.WorkspaceEntry
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import coil3.ImageLoader
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Artifacts: what a chat (or the profile's every chat) produced, as the
 * host's notifier plugin lists them (iOS `ArtifactsList`, the chat-scoped
 * half of `V2ArtifactsViews.swift`). Kind chips, a search, day sections with
 * a grid for pictures and videos and rows for the rest; a tap opens the
 * entry the chat uses — the picture viewer, a full-screen page, the text
 * reader, or the file in whatever app takes it.
 *
 * Not ported: Saved artifacts with their notes and kept copies, Live Pages,
 * other combined dashboards' stores, Show in Chat (the transcript has no
 * scroll-to-a-message route), and inline audio playback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtifactsScreen(
    connection: ConduitConnection,
    profile: String,
    /** The open chat's ids; empty with [chatScoped] says the chat has none yet. */
    sessionIds: List<String>,
    /** The open chat's folder, for the Folder screen's way in; null opens the projects' folders. */
    chatFolder: String?,
    onBack: () -> Unit,
    onOpenFolder: (String?) -> Unit,
    /** Read one chat's artifacts ([sessionIds]); false reads the profile's every chat. */
    chatScoped: Boolean = true,
) {
    val api = remember(connection) { connection.artifactsApi() }
    val workspace = remember(connection) { connection.workspaceApi() }
    val controller = remember(connection, profile, sessionIds, chatScoped) {
        ArtifactsController(api, profile, sessionIds, chatScoped)
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val chatIsOpen = chatScoped && sessionIds.isNotEmpty()

    val imageLoader = remember(api, profile, context) {
        ImageLoader.Builder(context)
            .components {
                add(GatewayPictureFetcherFactory { path ->
                    api?.dataUrl(path, profile)?.let { DataURLLimits.decodeBase64DataUrl(it) }
                })
            }
            .build()
    }

    var viewing by remember { mutableStateOf<WorkspaceEntry?>(null) }
    var gallery by remember { mutableStateOf<ArtifactGalleryRequest?>(null) }
    var pageView by remember { mutableStateOf<ArtifactPageView?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var missing by remember { mutableStateOf<ArtifactItem?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var pendingSave by remember { mutableStateOf<ArtifactSaveRequest?>(null) }

    val savePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val request = pendingSave
        pendingSave = null
        if (uri != null && request != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(request.bytes) }
            }
        }
    }

    fun readBytes(item: ArtifactItem, onRead: (ByteArray) -> Unit) {
        val path = item.openPath ?: return
        if (busyId != null) return
        busyId = item.id
        scope.launch {
            val bytes = try {
                api?.dataUrl(path, profile)?.let { DataURLLimits.decodeBase64DataUrl(it) }
            } catch (t: CancellationException) {
                throw t
            } catch (_: Throwable) {
                null
            } finally {
                busyId = null
            }
            if (bytes == null) missing = item else onRead(bytes)
        }
    }

    fun openPage(item: ArtifactItem) {
        val path = item.openPath ?: return
        if (busyId != null) return
        busyId = item.id
        scope.launch {
            val html = try {
                api?.dataUrl(path, profile)?.let { HtmlPreviewDocument.decodedDocument(it) }
            } catch (t: CancellationException) {
                throw t
            } catch (_: Throwable) {
                null
            } finally {
                busyId = null
            }
            if (html == null) missing = item else pageView = ArtifactPageView(item.name, html)
        }
    }

    fun openFile(item: ArtifactItem) {
        readBytes(item) { bytes ->
            val uri = PictureSharing.stage(context, bytes, item.name)
            if (uri == null) {
                failure = tr("Couldn't save the file. Try again.")
                return@readBytes
            }
            val view = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, ArtifactLogic.mimeType(item.name))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(Intent.createChooser(view, tr("Open"))) }
                .onFailure { failure = tr("Couldn't open the share sheet. Try again.") }
        }
    }

    fun openWeb(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { failure = tr("Couldn't open the link. Try again.") }
    }

    fun open(item: ArtifactItem) {
        // A web address with no file opens in the browser, as iOS' does.
        if (item.url != null && item.path == null) {
            openWeb(item.url)
            return
        }
        if (item.path == null) {
            missing = item
            return
        }
        when (ArtifactLogic.openKind(item.kind, item.name)) {
            ArtifactOpenKind.Image -> {
                val pictures = controller.items.filter { other ->
                    other.kind == ArtifactKind.Image && other.openPath != null
                }
                val listed = pictures.ifEmpty { listOf(item) }
                gallery = ArtifactGalleryRequest(
                    pictures = listed.map { Picture(it.openPath ?: it.path.orEmpty(), it.name) },
                    index = listed.indexOfFirst { it.id == item.id }.coerceAtLeast(0),
                )
            }
            ArtifactOpenKind.Page -> openPage(item)
            ArtifactOpenKind.Markdown, ArtifactOpenKind.Text -> {
                val path = item.openPath ?: return
                viewing = WorkspaceEntry(
                    name = item.name,
                    path = path,
                    isDirectory = false,
                    size = item.size,
                    modified = item.date,
                )
            }
            ArtifactOpenKind.File, ArtifactOpenKind.Link -> openFile(item)
        }
    }

    fun share(item: ArtifactItem) {
        if (item.path == null) {
            val url = item.url ?: return
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, url)
            }
            runCatching { context.startActivity(Intent.createChooser(send, tr("Share"))) }
                .onFailure { failure = tr("Couldn't open the share sheet. Try again.") }
            return
        }
        readBytes(item) { bytes ->
            val uri = PictureSharing.stage(context, bytes, item.name)
            if (uri == null) {
                failure = tr("Couldn't open the share sheet. Try again.")
                return@readBytes
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = ArtifactLogic.mimeType(item.name)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(Intent.createChooser(send, tr("Share"))) }
                .onFailure { failure = tr("Couldn't open the share sheet. Try again.") }
        }
    }

    fun saveToFiles(item: ArtifactItem) {
        readBytes(item) { bytes ->
            pendingSave = ArtifactSaveRequest(bytes, item.name)
            savePicker.launch(item.name)
        }
    }

    fun copy(item: ArtifactItem) {
        val text = item.url ?: item.path.orEmpty()
        if (text.isNotEmpty()) clipboard.setText(AnnotatedString(text))
    }

    // Typing settles before the host is asked (iOS sleeps 350 ms while a
    // list is up and its words changed).
    LaunchedEffect(controller, controller.filter, controller.query, controller.showMissing) {
        if (controller.loaded && controller.query != controller.loadedQuery) delay(350)
        controller.reload()
    }

    ConduitBackdrop {
        Column(modifier = Modifier.fillMaxSize()) {
            ArtifactsHeader(
                chatFolder = chatFolder,
                onBack = onBack,
                onOpenFolder = onOpenFolder,
            )
            ArtifactsSearch(query = controller.query, onQuery = { controller.query = it })

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (option in ArtifactFilter.legacy) {
                    ArtifactChip(
                        title = option.title,
                        isOn = controller.filter == option,
                        onClick = {
                            if (controller.filter != option) controller.filter = option
                        },
                    )
                }
                ArtifactChip(
                    title = tr("Show Missing Files"),
                    isOn = controller.showMissing,
                    onClick = { controller.showMissing = !controller.showMissing },
                )
            }

            PullToRefreshBox(
                isRefreshing = controller.loading && controller.loaded,
                onRefresh = { scope.launch { controller.reload() } },
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    !controller.loaded -> Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = ConduitColors.TextSecondary)
                    }
                    controller.items.isEmpty() && controller.error != null -> ArtifactsUnavailable(
                        title = tr("Artifacts couldn't load"),
                        detail = controller.error.orEmpty(),
                        onRetry = { scope.launch { controller.reload() } },
                    )
                    controller.items.isEmpty() -> {
                        val narrowed = controller.query.isNotBlank() || controller.filter != ArtifactFilter.All
                        val hiddenNote = if (controller.showMissing) {
                            ""
                        } else {
                            " " + tr("Files no longer on your Hermes host are hidden.")
                        }
                        ArtifactsUnavailable(
                            title = if (narrowed) tr("No Results") else tr("No Artifacts Yet"),
                            detail = when {
                                narrowed -> tr("Nothing here matches.") + hiddenNote
                                chatScoped && sessionIds.isEmpty() ->
                                    tr("Files, pages and links from this chat show up here once Hermes has saved it.") + hiddenNote
                                else ->
                                    tr("Files Hermes sends or writes, pages it draws, files you attach and links show up here.") +
                                        hiddenNote
                            },
                        )
                    }
                    else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                        for (day in ArtifactParse.days(controller.items)) {
                            item(key = "day-${day.day}") {
                                ArtifactDaySection(
                                    title = ArtifactLogic.dayTitle(day.day).uppercase(Locale.getDefault()),
                                    items = day.items,
                                    chatIsOpen = chatIsOpen,
                                    imageLoader = imageLoader,
                                    busyId = busyId,
                                    onOpen = { open(it) },
                                    onSave = { saveToFiles(it) },
                                    onShare = { share(it) },
                                    onCopy = { copy(it) },
                                )
                            }
                        }
                        controller.nextBefore?.let { before ->
                            item(key = "more") {
                                ArtifactsLoadMore(
                                    before = before,
                                    loading = controller.loadingMore,
                                    error = controller.loadMoreError,
                                    onLoad = { scope.launch { controller.loadMore() } },
                                    onRetry = {
                                        controller.loadMoreError = null
                                        scope.launch { controller.loadMore() }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    viewing?.let { entry ->
        WorkspaceFileViewer(
            api = workspace,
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
            onBytes = { url -> api?.dataUrl(url, profile)?.let { DataURLLimits.decodeBase64DataUrl(it) } },
            onClose = { gallery = null },
        )
    }

    pageView?.let { page ->
        ArtifactPageViewer(name = page.name, html = page.html, onClose = { pageView = null })
    }

    missing?.let { item ->
        AlertDialog(
            onDismissRequest = { missing = null },
            confirmButton = { AlertTextButton(tr("OK")) { missing = null } },
            title = { Text(tr("This file is no longer on your Hermes host.")) },
            text = { Text(item.path.orEmpty()) },
        )
    }

    failure?.let { message ->
        AlertDialog(
            onDismissRequest = { failure = null },
            confirmButton = { AlertTextButton(tr("OK")) { failure = null } },
            text = { Text(message) },
        )
    }
}

@Composable
private fun AlertTextButton(title: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(title, color = ConduitColors.Accent, fontWeight = FontWeight.SemiBold)
    }
}

/** What the picture viewer shows, and which picture was tapped. */
private data class ArtifactGalleryRequest(val pictures: List<Picture>, val index: Int)

/** An artifact's page, drawn full screen. */
private data class ArtifactPageView(val name: String, val html: String)

/** Bytes waiting for the Save picker's place, and the name it suggests. */
private data class ArtifactSaveRequest(val bytes: ByteArray, val name: String)

/**
 * The list's reads: a filter, a search and whether missing files show, each
 * a fresh read of the host's first page; [loadMore] pages from the cursor.
 */
private class ArtifactsController(
    private val api: ArtifactsApi?,
    private val profile: String,
    private val sessionIds: List<String>,
    private val chatScoped: Boolean,
) {
    var items by mutableStateOf<List<ArtifactItem>>(emptyList())
        private set
    var nextBefore by mutableStateOf<Int?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var loadMoreError by mutableStateOf<String?>(null)

    var filter by mutableStateOf(ArtifactFilter.All)
    var query by mutableStateOf("")
    /** Off by default, as iOS' `artifacts.showMissing` is (`Artifacts.swift:392`). */
    var showMissing by mutableStateOf(false)

    /** The words the list on screen was read for. */
    val loadedQuery: String get() = loadedKey?.query.orEmpty()

    /** What the rows on screen were read for: a failed read for another key clears them. */
    private data class ListKey(val filter: ArtifactFilter, val query: String, val showMissing: Boolean)

    private var loadedKey by mutableStateOf<ListKey?>(null)
    private var generation = 0

    suspend fun reload() {
        // A chat that isn't saved yet has nothing to read, and is not the
        // profile's list (iOS' `sessionIDs.isEmpty` content, V2ArtifactsViews.swift:146-160).
        if (chatScoped && sessionIds.isEmpty()) {
            items = emptyList()
            nextBefore = null
            error = null
            loadMoreError = null
            loaded = true
            loading = false
            return
        }
        val client = api ?: run {
            error = tr("Conduit isn't connected to Hermes right now. It reconnects on its own, so try again in a moment.")
            loaded = true
            return
        }
        generation += 1
        val ticket = generation
        val key = ListKey(filter, query.trim(), showMissing)
        loading = true
        error = null
        loadMoreError = null
        try {
            val page = client.page(profile, sessionIds, key.filter, key.query, key.showMissing)
            if (ticket != generation) return
            items = page.items
            nextBefore = page.nextBefore
            loadedKey = key
            loaded = true
        } catch (t: CancellationException) {
            throw t
        } catch (t: Throwable) {
            if (ticket != generation) return
            // A failed refresh keeps the list it was refreshing; a read for
            // another chip or search starts empty (iOS `reload`).
            if (loadedKey != key) {
                items = emptyList()
                nextBefore = null
                error = message(t)
            }
            loaded = true
        } finally {
            if (ticket == generation) loading = false
        }
    }

    suspend fun loadMore() {
        val before = nextBefore ?: return
        val client = api ?: return
        val key = loadedKey ?: return
        if (loading || loadingMore) return
        val ticket = generation
        loadingMore = true
        loadMoreError = null
        try {
            val page = client.page(profile, sessionIds, key.filter, key.query, key.showMissing, before)
            if (ticket != generation) return
            items = ArtifactParse.merge(items, page.items)
            nextBefore = page.nextBefore
        } catch (t: CancellationException) {
            throw t
        } catch (t: Throwable) {
            if (ticket == generation) loadMoreError = message(t)
        } finally {
            if (ticket == generation) loadingMore = false
        }
    }

    private fun message(t: Throwable): String = when (t) {
        is DashboardHttpException -> t.userMessage
        is IOException -> t.message ?: DashboardHttpException.NETWORK_MESSAGE
        else -> t.message ?: t.toString()
    }
}

@Composable
private fun ArtifactsHeader(chatFolder: String?, onBack: () -> Unit, onOpenFolder: (String?) -> Unit) {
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
        Text(
            text = tr("Artifacts"),
            color = ConduitColors.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        GlassCircleButton(contentDescription = tr("Folder"), onClick = { onOpenFolder(chatFolder) }) {
            Icon(
                ConduitIcons.Folder,
                contentDescription = null,
                tint = ConduitColors.TextPrimary,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

/** The search field, as the Chats list draws one (iOS' page search). */
@Composable
private fun ArtifactsSearch(query: String, onQuery: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 2.dp)
            .heightIn(min = 40.dp)
            .background(ConduitColors.Surface.copy(alpha = 0.78f), RoundedCornerShape(20.dp))
            .border(1.dp, ConduitColors.overlay(0.16f), RoundedCornerShape(20.dp))
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            ConduitIcons.Search,
            contentDescription = null,
            tint = ConduitColors.TextSecondary,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = TextStyle(color = ConduitColors.TextPrimary, fontSize = 15.sp, lineHeight = 18.sp),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) {
                        Text(
                            text = tr("Search names and chats"),
                            color = ConduitColors.TextSecondary,
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                        )
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clickable { onQuery("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    ConduitIcons.Xmark,
                    contentDescription = tr("Clear search"),
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/** A kind chip (iOS `chip`, V2ArtifactsViews.swift:560-590). */
@Composable
private fun ArtifactChip(title: String, isOn: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .background(
                if (isOn) ConduitColors.Accent.copy(alpha = 0.18f) else ConduitColors.overlay(0.06f),
                CircleShape,
            )
            .border(
                1.dp,
                if (isOn) ConduitColors.Accent.copy(alpha = 0.45f) else ConduitColors.overlay(0.08f),
                CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = if (isOn) ConduitColors.Accent else ConduitColors.TextPrimary.copy(alpha = 0.75f),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** The spinner (or a Try Again) under the list's last page. */
@Composable
private fun ArtifactsLoadMore(
    before: Int,
    loading: Boolean,
    error: String?,
    onLoad: () -> Unit,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            error != null -> Text(
                text = tr("Try Again"),
                color = ConduitColors.Accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onRetry).padding(12.dp),
            )
            loading -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = ConduitColors.TextSecondary,
                strokeWidth = 1.5.dp,
            )
            else -> LaunchedEffect(before) { onLoad() }
        }
    }
}

/** An empty or failed list, with Try Again (iOS `unavailable`). */
@Composable
private fun ArtifactsUnavailable(title: String, detail: String, onRetry: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            ConduitIcons.Grid,
            contentDescription = null,
            tint = ConduitColors.TextSecondary,
            modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            color = ConduitColors.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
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
