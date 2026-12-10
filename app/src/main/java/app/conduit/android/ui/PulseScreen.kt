package app.conduit.android.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.ConduitApp
import app.conduit.android.data.PulseCard
import app.conduit.android.data.PulseCardKind
import app.conduit.android.data.PulseDownReason
import app.conduit.android.data.PulseFeedPage
import app.conduit.android.data.PulseFilter
import app.conduit.android.data.PulseLayout
import app.conduit.android.data.PulseLearned
import app.conduit.android.data.PulseLeftOut
import app.conduit.android.data.PulseLesson
import app.conduit.android.data.PulseLookAction
import app.conduit.android.data.PulseLookBody
import app.conduit.android.data.PulseLookState
import app.conduit.android.data.PulseNudgeText
import app.conduit.android.data.PulsePreference
import app.conduit.android.data.PulseProposal
import app.conduit.android.data.PulseQuietReason
import app.conduit.android.data.PulseRest
import app.conduit.android.data.PulseState
import app.conduit.android.data.PulseText
import app.conduit.android.data.PulseTopicTone
import app.conduit.android.data.pulseTopicTone
import app.conduit.android.data.tr
import app.conduit.android.data.trf
import app.conduit.android.launch.ShareDraft
import app.conduit.android.launch.ShareDraftBus
import app.conduit.android.net.dashboardErrorMessage
import app.conduit.android.net.runCatchingDashboard
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the undo bar at the bottom would take back (iOS `PulseUndo`). */
private data class PulseUndoBar(val cardId: Int, val done: Boolean, val message: String)

/** The callbacks a card's buttons call: Do it, Done, thumbs, Not now, Put back. */
private data class PulseCardActions(
    val busy: Set<Int>,
    val expandedWhy: Set<Int>,
    val onWhy: (Int) -> Unit,
    val onDoIt: (PulseCard) -> Unit,
    val onAsk: (PulseCard, PulseLookAction) -> Unit,
    val onDone: (PulseCard) -> Unit,
    val onRateUp: (PulseCard) -> Unit,
    val onRateDown: (PulseCard) -> Unit,
    val onNotNow: (PulseCard) -> Unit,
    val onPutBack: (PulseCard) -> Unit,
    val onUndoDone: (PulseCard) -> Unit,
    val onDismissProposal: (PulseCard) -> Unit,
    val onOpenChat: (storedId: String, profile: String?) -> Unit,
    /** Pulse's hidden home chat: a card pointing there links no chat (iOS `pulseCardHasChat`). */
    val homeChatId: String? = null,
)

/**
 * The Pulse screen, after iOS `V2PulsePage`: the newest morning brief with
 * the cards it brought, then what's open (New, then Earlier), then Done and
 * cleared, with what Pulse learned and its settings under them. Pull to
 * refresh reloads the feed. Written in a cloud sandbox without an Android
 * SDK in reach: not compiled.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseScreen(
    connection: ConduitConnection,
    onBack: () -> Unit,
    onOpenChat: (storedId: String, profile: String?) -> Unit,
    onNewChat: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val api = remember(connection) { connection.pulseApi() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val locationController = remember(context) {
        (context.applicationContext as ConduitApp).locationController
    }
    val locationUi by locationController.state.collectAsState()

    var page by remember { mutableStateOf<PulseFeedPage?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var learnedNote by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var busyCards by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var newIds by remember { mutableStateOf<Set<Int>?>(null) }
    var pickedFilter by remember { mutableStateOf<String?>(null) }
    var showsCleared by remember { mutableStateOf(false) }
    var expandedWhy by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var reasonCard by remember { mutableStateOf<PulseCard?>(null) }
    var restCard by remember { mutableStateOf<PulseCard?>(null) }
    var undo by remember { mutableStateOf<PulseUndoBar?>(null) }
    var pulseState by remember { mutableStateOf<PulseState?>(null) }
    var settingsBusy by remember { mutableStateOf(false) }
    var learned by remember { mutableStateOf<PulseLearned?>(null) }
    var leftOut by remember { mutableStateOf<List<PulseLeftOut>>(emptyList()) }
    var showsLeftOut by remember { mutableStateOf(false) }

    fun messageOf(e: Throwable): String = dashboardErrorMessage(e)

    /** Whether location sharing is bound to the dashboard this screen shows. */
    fun locationBoundHere(): Boolean {
        val s = locationController.state.value
        val bound = s.config.binding ?: return false
        val here = s.destination ?: return false
        return bound.dashboardId == here.dashboardId
    }

    fun applyPulseState(next: PulseState) {
        pulseState = next
        // Pulse, Where you are or Walking past off, here or elsewhere: this
        // phone stops watching shops for this dashboard now (iOS `apply`).
        if (locationBoundHere() &&
            (!next.enabled || next.walkingPast == false || next.whereYouAre == false)
        ) {
            locationController.forgetSpots()
        }
    }

    suspend fun loadFeed() {
        val client = api ?: run {
            loadError = tr("Couldn't read Pulse")
            return
        }
        try {
            val loaded = client.feed(proposals = true, looks = true)
            page = loaded
            if (newIds == null) {
                newIds = loaded.cards.filter { it.seenAt == null && !it.isCleared }.map { it.id }.toSet()
            }
            loadError = null
            errorMessage = null
            // learnedNote stays: a rating just made set it, and this reload follows it.
            // Shown, so seen — as iOS marks the feed it just showed.
            if (loaded.unseen > 0) runCatchingDashboard { client.markSeen(proposals = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (page == null) loadError = messageOf(e) else errorMessage = messageOf(e)
        }
    }

    suspend fun loadExtras() {
        val client = api ?: return
        runCatchingDashboard { client.state() }
            .onSuccess { applyPulseState(it) }
            .onFailure { errorMessage = dashboardErrorMessage(it) }
        runCatchingDashboard { client.learned() }
            .onSuccess { learned = it }
            .onFailure { errorMessage = dashboardErrorMessage(it) }
        refreshing = false
    }

    fun reload() {
        scope.launch {
            loadFeed()
            loadExtras()
        }
    }

    LaunchedEffect(Unit) {
        loadFeed()
        loadExtras()
    }

    /** Runs [block] for one card's buttons, then reloads the feed. */
    fun act(card: PulseCard, block: suspend () -> Unit) {
        if (card.id in busyCards) return
        busyCards = busyCards + card.id
        scope.launch {
            try {
                block()
                loadFeed()
                loadExtras()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = messageOf(e)
            } finally {
                busyCards = busyCards - card.id
            }
        }
    }

    fun openWords(card: PulseCard, words: String) {
        // The chat opens first (its words ride along only into a new chat:
        // Android has no composer draft for an existing one), then Pulse is told.
        // A card whose chat is Pulse's hidden home goes where a card from
        // no chat goes, as iOS's Do it does (`pulseCardHasChat`).
        if (app.conduit.android.data.pulseCardHasChat(card, page?.homeChatId)) {
            onOpenChat(card.chatId, card.profile.ifEmpty { null })
        } else {
            ShareDraftBus.set(ShareDraft(words, emptyList()))
            onNewChat()
        }
        val client = api ?: return
        scope.launch { runCatchingDashboard { client.acted(card.id) } }
    }

    fun changeSettings(changes: JsonObject, watchingChange: Boolean = false) {
        val client = api ?: return
        if (settingsBusy) return
        settingsBusy = true
        scope.launch {
            try {
                val next = client.update(changes)
                applyPulseState(next)
                // A change to Pulse, Where you are or Walking past (iOS
                // `changeWatching`): once the host has all on, a settings-only
                // location send brings back the shops to watch (`applyPulseState`
                // above stops watching when one is off).
                if (watchingChange && locationBoundHere() && next.enabled &&
                    next.walkingPast == true && next.whereYouAre == true &&
                    locationController.watchesSpots
                ) {
                    locationController.flushSettingsOnly()
                }
                loadFeed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = messageOf(e)
            } finally {
                settingsBusy = false
            }
        }
    }

    /** Set up Pulse (iOS `createPulseHomeChat`): a new chat titled as Pulse looks for it, pinned so pruning never removes it. */
    fun setupPulseHome() {
        val state = pulseState ?: return
        if (settingsBusy) return
        settingsBusy = true
        scope.launch {
            try {
                val profile = state.profile ?: "default"
                val created = connection.createSession()
                connection.renameSession(created.live ?: created.stored, state.homeTitle)
                // As iOS, the pin is best-effort here: a chat Hermes doesn't pin stays made, and Pin it is offered after the reload.
                runCatchingDashboard {
                    val target = created.stored.takeIf { it.isNotBlank() } ?: created.live
                    if (target != null) connection.setPinned(target, true, profile)
                }
                loadExtras()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = messageOf(e)
            } finally {
                settingsBusy = false
            }
        }
    }

    /** Pins Pulse's chat (iOS `pinPulseHomeChat`): PATCH pinned true, then reloads the settings. */
    fun pinPulseHome() {
        val state = pulseState ?: return
        val chat = state.homeChat ?: return
        if (settingsBusy) return
        settingsBusy = true
        scope.launch {
            try {
                connection.setPinned(chat.id, pinned = true, profile = state.profile ?: "default")
                loadExtras()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = messageOf(e)
            } finally {
                settingsBusy = false
            }
        }
    }

    val actions = PulseCardActions(
        busy = busyCards,
        expandedWhy = expandedWhy,
        onWhy = { id -> expandedWhy = if (id in expandedWhy) expandedWhy - id else expandedWhy + id },
        onDoIt = { card -> openWords(card, card.actionMessage) },
        onAsk = { card, action -> openWords(card, action.value) },
        onDone = { card ->
            act(card) {
                api?.markDone(card.id, true)
                undo = PulseUndoBar(card.id, done = true, message = tr("Marked done"))
            }
        },
        onRateUp = { card ->
            act(card) {
                val rated = api?.rate(card.id, up = true)
                learnedNote = rated?.lessons?.firstOrNull()?.text
            }
        },
        onRateDown = { card -> reasonCard = card },
        onNotNow = { card -> restCard = card },
        onPutBack = { card -> act(card) { api?.dismiss(card.id, dismissed = false) } },
        onUndoDone = { card -> act(card) { api?.markDone(card.id, done = false) } },
        onDismissProposal = { card ->
            act(card) { card.proposal?.let { api?.dismissProposal(it.id) } }
        },
        onOpenChat = onOpenChat,
        homeChatId = page?.homeChatId,
    )

    val layout = page?.let { PulseLayout.of(it.cards) }
    val filters = layout?.let { PulseFilter.filters(it) }.orEmpty()
    val picked = pickedFilter?.takeIf { key -> filters.any { it.key == key } }
    LaunchedEffect(pickedFilter, filters) {
        if (pickedFilter != null && picked == null) pickedFilter = null
    }
    fun shown(card: PulseCard): Boolean = picked == null || PulseFilter.of(card).key == picked

    Box(
        Modifier
            .fillMaxSize()
            .background(ConduitColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(
                        ConduitIcons.ChevronBack,
                        contentDescription = tr("Back"),
                        tint = ConduitColors.TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    tr("Pulse"),
                    color = ConduitColors.TextPrimary,
                    fontSize = 22.sp,
                    lineHeight = 27.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { refreshing = true; reload() }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        ConduitIcons.Refresh,
                        contentDescription = tr("Refresh"),
                        tint = ConduitColors.TextPrimary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            val current = page
            when {
                current == null && loadError != null -> {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            ConduitIcons.WarningTriangle,
                            contentDescription = null,
                            tint = ConduitColors.Attention,
                            modifier = Modifier.size(36.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            tr("Couldn't read Pulse"),
                            color = ConduitColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(loadError ?: "", color = ConduitColors.TextSecondary, fontSize = 14.sp, lineHeight = 19.sp)
                        Spacer(Modifier.height(16.dp))
                        ActionButton(tr("Try again"), ConduitColors.Accent) { reload() }
                    }
                }
                current == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = ConduitColors.Accent)
                    }
                }
                else -> {
                    val lay = layout ?: PulseLayout()
                    val briefs = lay.briefs.filter { shown(it.card) }
                    val fresh = lay.open.filter { newIds?.contains(it.id) == true && shown(it) }
                    val earlier = lay.open.filter { newIds?.contains(it.id) != true && shown(it) }
                    val freshInBriefs = lay.briefs
                        .flatMap { if (it.isSummary) listOf(it.card) else it.items }
                        .count { !it.isCleared && newIds?.contains(it.id) == true }
                    val newCount = if (picked == null) {
                        lay.open.count { newIds?.contains(it.id) == true } + freshInBriefs
                    } else {
                        fresh.size + if (briefs.isEmpty()) 0 else freshInBriefs
                    }

                    PullToRefreshBox(
                        isRefreshing = refreshing,
                        onRefresh = { refreshing = true; reload() },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        LazyColumn(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item { Spacer(Modifier.height(2.dp)) }
                            current.trouble?.let { trouble ->
                                item {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(18.dp))
                                            .border(1.dp, ConduitColors.Attention.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            ConduitIcons.WarningTriangle,
                                            contentDescription = null,
                                            tint = ConduitColors.Attention,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(trouble, color = ConduitColors.TextPrimary, fontSize = 14.sp, lineHeight = 19.sp)
                                    }
                                }
                            }
                            if (current.quietNow != null) {
                                item {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(18.dp))
                                            .border(1.dp, ConduitColors.overlay(0.12f), RoundedCornerShape(18.dp))
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            ConduitIcons.Clock,
                                            contentDescription = null,
                                            tint = ConduitColors.Accent,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                tr("Pulse is quiet"),
                                                color = ConduitColors.TextPrimary,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            current.quietEndsAt?.let { end ->
                                                Text(
                                                    PulseRest.backText(end),
                                                    color = ConduitColors.TextSecondary,
                                                    fontSize = 13.sp,
                                                    lineHeight = 17.sp,
                                                )
                                            }
                                        }
                                        if (current.quietNow == PulseQuietReason.UNTIL) {
                                            TextButton(
                                                onClick = {
                                                    changeSettings(buildJsonObject { put("quiet_until", JsonNull) })
                                                },
                                                enabled = !settingsBusy,
                                            ) { Text(tr("End quiet time"), color = ConduitColors.Accent, fontSize = 13.sp) }
                                        }
                                    }
                                }
                            }
                            if (newCount > 0 || lay.isCaughtUp) {
                                item {
                                    Text(
                                        if (newCount > 0) trf("%s new since you last looked", newCount)
                                        else tr("You're all caught up"),
                                        color = ConduitColors.TextSecondary,
                                        fontSize = 15.sp,
                                        lineHeight = 20.sp,
                                    )
                                }
                            }
                            if (filters.isNotEmpty()) {
                                item {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .background(ConduitColors.overlay(0.06f), RoundedCornerShape(20.dp))
                                            .padding(3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        PulseFilterChip(tr("All"), filters.sumOf { it.count }, picked == null, null) {
                                            pickedFilter = null
                                        }
                                        filters.forEach { filter ->
                                            PulseFilterChip(filter.title, filter.count, picked == filter.key, filter.tone) {
                                                pickedFilter = filter.key
                                            }
                                        }
                                    }
                                }
                            }
                            learnedNote?.let { note ->
                                item {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            ConduitIcons.Lightbulb,
                                            contentDescription = null,
                                            tint = ConduitColors.TextSecondary,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(note, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
                                    }
                                }
                            }
                            errorMessage?.let { message ->
                                item {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            message,
                                            color = ConduitColors.Attention,
                                            fontSize = 13.sp,
                                            lineHeight = 17.sp,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = { reload() }) {
                                            Text(tr("Try again"), color = ConduitColors.Accent, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }

                            if (current.cards.isEmpty()) {
                                item {
                                    Column(
                                        Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Icon(
                                            ConduitIcons.Waveform,
                                            contentDescription = null,
                                            tint = ConduitColors.TextTertiary,
                                            modifier = Modifier.size(40.dp),
                                        )
                                        Spacer(Modifier.height(14.dp))
                                        Text(
                                            tr("Nothing yet"),
                                            color = ConduitColors.TextPrimary,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            tr("Your reports, your morning brief and the news on what Hermes promised to check land here."),
                                            color = ConduitColors.TextSecondary,
                                            fontSize = 14.sp,
                                            lineHeight = 19.sp,
                                        )
                                        Spacer(Modifier.height(18.dp))
                                        TextButton(onClick = {
                                            scope.launch {
                                                runCatchingDashboard { api?.leftOut() }
                                                    .onSuccess { leftOut = it ?: leftOut }
                                                    .onFailure { errorMessage = messageOf(it) }
                                                showsLeftOut = true
                                            }
                                        }) { Text(tr("What Pulse left out"), color = ConduitColors.Accent, fontSize = 15.sp) }
                                        if (current.homeChatId != null) {
                                            TextButton(
                                                onClick = { onOpenChat(current.homeChatId ?: "", current.profile) },
                                            ) { Text(tr("Open Pulse's chat"), color = ConduitColors.Accent, fontSize = 15.sp) }
                                        }
                                    }
                                }
                            }

                            briefs.forEach { brief ->
                                item(key = "brief-${brief.id}") {
                                    PulseBriefBlock(brief, actions)
                                }
                            }
                            if (fresh.isNotEmpty()) {
                                item { PulseSectionHeading(tr("New")) }
                                items(fresh, key = { "card-${it.id}" }) { card ->
                                    PulseCardView(card, actions)
                                }
                            }
                            if (earlier.isNotEmpty()) {
                                if (fresh.isNotEmpty() || briefs.isNotEmpty()) {
                                    item { PulseSectionHeading(tr("Earlier")) }
                                }
                                items(earlier, key = { "card-${it.id}" }) { card ->
                                    PulseCardView(card, actions)
                                }
                            }
                            if (picked == null && lay.clearedCount > 0) {
                                item {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(ConduitColors.overlay(0.06f), RoundedCornerShape(18.dp))
                                            .clickable { showsCleared = !showsCleared }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            ConduitIcons.CheckCircle,
                                            contentDescription = null,
                                            tint = ConduitColors.TextSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            tr("Done and cleared"),
                                            color = ConduitColors.TextSecondary,
                                            fontSize = 15.sp,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text("${lay.clearedCount}", color = ConduitColors.TextTertiary, fontSize = 15.sp)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            if (showsCleared) "⌃" else "⌄",
                                            color = ConduitColors.TextSecondary,
                                            fontSize = 15.sp,
                                        )
                                    }
                                }
                                if (showsCleared) {
                                    lay.clearedBriefs.forEach { brief ->
                                        item(key = "cleared-brief-${brief.id}") {
                                            PulseBriefBlock(brief, actions)
                                        }
                                    }
                                    items(lay.cleared, key = { "cleared-${it.id}" }) { card ->
                                        PulseCardView(card, actions)
                                    }
                                }
                            }
                            if (picked == null && current.homeChatId != null) {
                                item {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clickable { onOpenChat(current.homeChatId ?: "", current.profile) }
                                            .padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            ConduitIcons.Chat,
                                            contentDescription = null,
                                            tint = ConduitColors.TextSecondary,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            tr("Open Pulse's chat"),
                                            color = ConduitColors.TextSecondary,
                                            fontSize = 15.sp,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text("›", color = ConduitColors.TextSecondary, fontSize = 17.sp)
                                    }
                                }
                            }

                            // What Pulse learned (iOS PulseLearnedSheet, folded into the page).
                            learned?.let { what ->
                                item { PulseSectionHeading(tr("What Pulse learned")) }
                                item {
                                    PulseLearnedSection(
                                        learned = what,
                                        onUndoLesson = { lesson ->
                                            scope.launch {
                                                runCatchingDashboard { api?.undoLesson(lesson.id) }
                                                    .onSuccess { learned = it; learnedNote = null }
                                                    .onFailure { errorMessage = messageOf(it) }
                                            }
                                        },
                                        onReset = { preference ->
                                            scope.launch {
                                                runCatchingDashboard { api?.resetPreference(preference) }
                                                    .onSuccess { learned = it }
                                                    .onFailure { errorMessage = messageOf(it) }
                                            }
                                        },
                                    )
                                }
                            }

                            // Settings > Pulse's main options (iOS PulseSettingsViews).
                            pulseState?.let { state ->
                                item { PulseSectionHeading(tr("Pulse")) }
                                item {
                                    PulseSettingsSection(
                                        state = state,
                                        busy = settingsBusy,
                                        watchesSpots = locationUi.watchesSpots,
                                        spotRoomFull = locationUi.spotRoomFull,
                                        onChange = { changes -> changeSettings(changes) },
                                        onSetupPulse = { setupPulseHome() },
                                        onPinHomeChat = { pinPulseHome() },
                                        onChangeWatching = { changes ->
                                            changeSettings(changes, watchingChange = true)
                                        },
                                    )
                                }
                            }

                            item { Spacer(Modifier.height(24.dp)) }
                        }
                    }
                }
            }
        }

        undo?.let { bar ->
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .background(ConduitColors.SurfaceVariant, RoundedCornerShape(25.dp))
                    .border(1.dp, ConduitColors.overlay(0.12f), RoundedCornerShape(25.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    bar.message,
                    color = ConduitColors.TextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    undo = null
                    val card = page?.cards?.firstOrNull { it.id == bar.cardId } ?: return@TextButton
                    act(card) {
                        if (bar.done) api?.markDone(card.id, done = false)
                        else api?.dismiss(card.id, dismissed = false)
                    }
                }) { Text(tr("Undo"), color = ConduitColors.Accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
            }
        }
    }

    reasonCard?.let { card ->
        AlertDialog(
            onDismissRequest = { reasonCard = null },
            title = { Text(tr("What was wrong with it?")) },
            text = {
                Text(
                    tr("A reason changes what Pulse does right away, and you can undo it under What Pulse learned. Just thumbs down only teaches Pulse."),
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                )
            },
            confirmButton = {
                Column {
                    PulseDownReason.entries.forEach { reason ->
                        TextButton(onClick = {
                            reasonCard = null
                            act(card) {
                                val rated = api?.rate(card.id, up = false, reason = reason)
                                learnedNote = rated?.lessons?.firstOrNull()?.text
                                rated?.restUntil?.let { back ->
                                    undo = PulseUndoBar(card.id, done = false, message = PulseRest.returning(back).undoMessage)
                                }
                            }
                        }) { Text(reason.title, color = ConduitColors.TextPrimary, fontSize = 15.sp) }
                    }
                    TextButton(onClick = {
                        reasonCard = null
                        act(card) {
                            val rated = api?.rate(card.id, up = false)
                            learnedNote = rated?.lessons?.firstOrNull()?.text
                        }
                    }) { Text(tr("Just thumbs down"), color = ConduitColors.TextSecondary, fontSize = 15.sp) }
                }
            },
            dismissButton = {
                TextButton(onClick = { reasonCard = null }) { Text(tr("Cancel")) }
            },
        )
    }

    restCard?.let { card ->
        val canForGood = !card.canBeDone && !card.isProposal
        AlertDialog(
            onDismissRequest = { restCard = null },
            title = { Text(tr("Not now, until when?")) },
            text = {
                Text(
                    if (canForGood) tr("With a time, it comes back as new then.")
                    else tr("It comes back as new then, unless it got done meanwhile."),
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                )
            },
            confirmButton = {
                Column {
                    PulseRest.choices(night = page?.night, briefMinutes = page?.briefTime).forEach { rest ->
                        TextButton(onClick = {
                            restCard = null
                            act(card) {
                                val answer = api?.dismiss(card.id, dismissed = true, until = rest)
                                undo = PulseUndoBar(
                                    card.id,
                                    done = false,
                                    message = answer?.restUntil?.let { back ->
                                        PulseRest.returning(back).undoMessage
                                    } ?: rest.undoMessage,
                                )
                            }
                        }) { Text(rest.title, color = ConduitColors.TextPrimary, fontSize = 15.sp) }
                    }
                    if (canForGood) {
                        TextButton(onClick = {
                            restCard = null
                            act(card) {
                                api?.dismiss(card.id, dismissed = true)
                                undo = PulseUndoBar(
                                    card.id,
                                    done = false,
                                    message = tr("Moved to Done and cleared. Pulse learned nothing from it."),
                                )
                            }
                        }) { Text(tr("Don't bring it back"), color = ConduitColors.Attention, fontSize = 15.sp) }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { restCard = null }) { Text(tr("Cancel")) }
            },
        )
    }

    if (showsLeftOut) {
        AlertDialog(
            onDismissRequest = { showsLeftOut = false },
            title = { Text(tr("What Pulse left out")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (leftOut.isEmpty()) {
                        Text(tr("Pulse chose to leave it out"), color = ConduitColors.TextSecondary, fontSize = 14.sp)
                    }
                    leftOut.forEach { entry ->
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Text(entry.text, color = ConduitColors.TextPrimary, fontSize = 15.sp, lineHeight = 20.sp)
                            Spacer(Modifier.height(3.dp))
                            Text(entry.reason, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
                            if (entry.chatTitle.isNotEmpty()) {
                                Text(
                                    trf("From “%s”", entry.chatTitle),
                                    color = ConduitColors.TextSecondary,
                                    fontSize = 13.sp,
                                    lineHeight = 17.sp,
                                )
                            }
                            if (entry.cardId == null) {
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatchingDashboard { api?.bringUp(entry.id) }
                                            .onSuccess { brought ->
                                                leftOut = leftOut.map {
                                                    if (it.id == entry.id) it.copy(cardId = brought?.id) else it
                                                }
                                                loadFeed()
                                            }
                                            .onFailure { errorMessage = messageOf(it) }
                                    }
                                }) { Text(tr("Bring it up"), color = ConduitColors.Accent, fontSize = 14.sp) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showsLeftOut = false }) { Text(tr("Done")) }
            },
        )
    }
}

@Composable
private fun PulseSectionHeading(title: String) {
    Text(
        title,
        color = ConduitColors.TextSecondary,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun PulseFilterChip(
    title: String,
    count: Int,
    on: Boolean,
    tone: PulseLookState?,
    onPick: () -> Unit,
) {
    Row(
        Modifier
            .background(
                if (on) ConduitColors.Accent.copy(alpha = 0.22f) else Color.Transparent,
                RoundedCornerShape(17.dp),
            )
            .clickable(onClick = onPick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = when (tone) {
                PulseLookState.WARN -> ConduitColors.Attention
                PulseLookState.FAIL -> Color(0xFFE5484D)
                else -> ConduitColors.TextPrimary
            },
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(5.dp))
        Text("$count", color = ConduitColors.TextSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun PulseBriefBlock(brief: PulseLayout.Brief, actions: PulseCardActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(22.dp))
            .border(1.dp, ConduitColors.overlay(0.12f), RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr("Morning brief"),
                color = ConduitColors.TextPrimary,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            PulseText.briefStamp(brief.card.createdAt, brief.isSummary, brief.isHandled, brief.left)?.let { stamp ->
                Text(stamp, color = ConduitColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
        val parts = brief.card.look?.briefParts
        if (parts != null && !(parts.summary.isEmpty() && parts.today.isEmpty() && parts.open.isEmpty() && parts.held == 0)) {
            if (parts.summary.isNotEmpty()) {
                Text(parts.summary, color = ConduitColors.TextPrimary, fontSize = 15.sp, lineHeight = 20.sp)
            }
            parts.today.forEach { line ->
                Text(line, color = ConduitColors.TextPrimary, fontSize = 14.sp, lineHeight = 19.sp)
            }
            parts.open.forEach { line ->
                Text(line, color = ConduitColors.TextSecondary, fontSize = 14.sp, lineHeight = 19.sp)
            }
            if (parts.held > 0) {
                Text(
                    trf("%s held for the brief", parts.held),
                    color = ConduitColors.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                )
            }
        } else if (brief.card.news.isNotEmpty()) {
            MarkdownContent(
                brief.card.news,
                textColor = ConduitColors.TextPrimary.copy(alpha = 0.86f),
            )
        }
        brief.items.forEachIndexed { index, item ->
            if (index > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(ConduitColors.Accent.copy(alpha = 0.2f)),
                )
            }
            PulseCardView(item, actions, framed = false)
        }
    }
}

/** One card: topic line, words (or its pick), and its actions (iOS `wordsCardView`/`lookCardView`, simplified). */
@Composable
private fun PulseCardView(card: PulseCard, actions: PulseCardActions, framed: Boolean = true) {
    val isBusy = card.id in actions.busy
    val toneColor = when (pulseTopicTone(if (card.isNoticed) card.topic else card.kind)) {
        PulseTopicTone.ACCENT -> ConduitColors.Accent
        PulseTopicTone.BLUE -> ConduitColors.Aura
        PulseTopicTone.PURPLE -> ConduitColors.Voice
        PulseTopicTone.TEAL -> Color(0xFF2FB3A6)
        PulseTopicTone.GREEN -> ConduitColors.Success
        PulseTopicTone.ORANGE -> ConduitColors.Attention
        PulseTopicTone.INDIGO -> ConduitColors.Scheduled
        PulseTopicTone.SECONDARY -> ConduitColors.TextSecondary
    }
    val bodyText = when {
        card.isProposal -> card.proposal?.line?.ifEmpty { card.title } ?: card.title
        card.look != null && card.look.line.isNotEmpty() -> card.look.line
        else -> if (card.news.isNotEmpty()) card.news else card.title
    }
    val container = if (framed) {
        Modifier
            .fillMaxWidth()
            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(22.dp))
            .border(1.dp, ConduitColors.overlay(0.12f), RoundedCornerShape(22.dp))
    } else {
        Modifier.fillMaxWidth()
    }
    Column(
        container
            .alpha(if (card.isCleared || card.isInProgress) 0.72f else 1f)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Topic line: the coloured dot, what it's about, and when.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(toneColor, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(
                card.heading,
                color = toneColor,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            val stamp = if (card.wasUpdated && card.updatedAt != null) {
                trf("Updated %s", PulseText.stamp(card.updatedAt ?: 0L))
            } else {
                card.createdAt?.let { PulseText.stamp(it) }
            }
            if (stamp != null) {
                Text(" · $stamp", color = ConduitColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (card.isHeld) {
                Text(
                    " · " + tr("For the morning brief"),
                    color = ConduitColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.weight(1f))
            if (card.why.isNotEmpty() || card.learned != null || card.lookedText != null || card.backText() != null) {
                TextButton(onClick = { actions.onWhy(card.id) }) {
                    Text(tr("Why?"), color = ConduitColors.TextSecondary, fontSize = 12.sp)
                }
            }
        }

        if (bodyText.isNotEmpty()) {
            MarkdownContent(
                bodyText,
                textColor = if (card.isCleared) ConduitColors.TextSecondary else ConduitColors.TextPrimary,
            )
        }
        card.look?.detail?.takeIf { it.isNotEmpty() }?.let { detail ->
            Text(detail, color = ConduitColors.TextSecondary, fontSize = 15.sp, lineHeight = 20.sp)
        }
        card.look?.let { look -> if (look.drawsBody) PulseLookBodyView(look.body) }

        if (card.quote.isNotEmpty() && !card.isCleared && !card.drawsPromise) {
            Text("“${card.quote}”", color = ConduitColors.TextSecondary, fontSize = 14.sp, lineHeight = 19.sp)
        }

        if (app.conduit.android.data.pulseCardHasChat(card, actions.homeChatId)) {
            Row(
                Modifier.clickable(enabled = !isBusy) {
                    actions.onOpenChat(card.chatId, card.profile.ifEmpty { null })
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    ConduitIcons.Chat,
                    contentDescription = null,
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (card.chatTitle.isEmpty()) tr("Open the chat") else card.chatTitle,
                    color = ConduitColors.TextSecondary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text("›", color = ConduitColors.TextSecondary, fontSize = 16.sp)
            }
        } else if (card.kanbanTask != null) {
            Text(
                trf("Kanban task %s", card.kanbanTask ?: ""),
                color = ConduitColors.TextSecondary,
                fontSize = 14.sp,
                lineHeight = 19.sp,
            )
        }

        if (card.id in actions.expandedWhy) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(ConduitColors.overlay(0.06f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val why = card.backText() ?: card.why
                if (why.isNotEmpty()) {
                    Text(why, color = ConduitColors.TextSecondary, fontSize = 14.sp, lineHeight = 19.sp)
                }
                card.lookedText?.let { looked ->
                    Text(looked, color = ConduitColors.TextSecondary, fontSize = 14.sp, lineHeight = 19.sp)
                }
                card.learned?.let { learned ->
                    Text(
                        learned.subject,
                        color = ConduitColors.TextSecondary,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(learned.detail, color = ConduitColors.TextSecondary, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
        }

        card.inProgressText()?.let { text ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    ConduitIcons.Clock,
                    contentDescription = null,
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(text, color = ConduitColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Actions.
        if (card.isProposal) {
            val proposal = card.proposal
            if (proposal != null && proposal.stateText.isNotEmpty()) {
                Text(proposal.stateText, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
            }
            if (proposal != null && proposal.note.isNotEmpty() &&
                (proposal.state == PulseProposal.State.FAILED || proposal.state == PulseProposal.State.CHANGED)
            ) {
                Text(proposal.note, color = ConduitColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (proposal?.isOpen == true) {
                TextButton(onClick = { actions.onDismissProposal(card) }, enabled = !isBusy) {
                    Text(tr("Not now"), color = ConduitColors.TextPrimary, fontSize = 14.sp)
                }
            }
        } else if (card.isCleared) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (card.isResting || card.isPutAwayByCalendar) ConduitIcons.Clock else ConduitIcons.CheckCircle,
                    contentDescription = null,
                    tint = if (card.isResting || card.isPutAwayByCalendar) ConduitColors.TextSecondary else ConduitColors.Success,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    card.clearedTitle,
                    color = if (card.isResting || card.isPutAwayByCalendar) ConduitColors.TextSecondary else ConduitColors.Success,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (card.isResting) {
                    TextButton(onClick = { actions.onPutBack(card) }, enabled = !isBusy) {
                        Text(tr("Put back"), color = ConduitColors.TextPrimary, fontSize = 13.sp)
                    }
                } else if (card.doneAt != null) {
                    TextButton(onClick = { actions.onUndoDone(card) }, enabled = !isBusy) {
                        Text(tr("Undo"), color = ConduitColors.TextPrimary, fontSize = 13.sp)
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val ask = card.look?.ask
                val canAct = card.isActionable
                if (ask != null) {
                    TextButton(onClick = { actions.onAsk(card, ask) }, enabled = !isBusy) {
                        Text(ask.label.ifEmpty { tr("Do it") }, color = ConduitColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else if (canAct) {
                    TextButton(onClick = { actions.onDoIt(card) }, enabled = !isBusy) {
                        Text(tr("Do it"), color = ConduitColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (card.canBeDone) {
                    TextButton(onClick = { actions.onDone(card) }, enabled = !isBusy) {
                        Text(tr("Done"), color = ConduitColors.TextPrimary, fontSize = 15.sp)
                    }
                }
                card.look?.extraActions?.forEach { action ->
                    PulseExtraActionButton(card, action, actions, isBusy)
                }
                Spacer(Modifier.weight(1f))
                // Android has no swipe/long-press Not now on this list, so it is a button.
                TextButton(onClick = { actions.onNotNow(card) }, enabled = !isBusy) {
                    Text(tr("Not now"), color = ConduitColors.TextSecondary, fontSize = 13.sp)
                }
                if (card.isRatable) {
                    IconButton(onClick = { actions.onRateUp(card) }, enabled = !isBusy, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Outlined.ThumbUp,
                            contentDescription = tr("Useful"),
                            tint = if (card.rating == "up") ConduitColors.Accent else ConduitColors.TextSecondary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    IconButton(onClick = { actions.onRateDown(card) }, enabled = !isBusy, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Outlined.ThumbDown,
                            contentDescription = tr("Not useful"),
                            tint = if (card.rating == "down") ConduitColors.Accent else ConduitColors.TextSecondary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }

        if (card.rating == "down") {
            val reason = PulseDownReason.from(card.reason)
            if (reason != null && !(card.isAwayForWrongTime && card.isResting)) {
                Text(
                    reason.title,
                    color = ConduitColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun PulseExtraActionButton(card: PulseCard, action: PulseLookAction, actions: PulseCardActions, isBusy: Boolean) {
    val uriHandler = LocalUriHandler.current
    TextButton(
        onClick = {
            when (action.does) {
                "open" -> runCatching { uriHandler.openUri(action.value) }
                "draft" -> actions.onAsk(card, action)
                else -> Unit
            }
        },
        enabled = !isBusy,
    ) {
        Text(action.label.ifEmpty { action.does }, color = ConduitColors.TextPrimary, fontSize = 15.sp)
    }
}

/** The pick's basic drawing (iOS `PulseLookBody`, the simple shapes only). */
@Composable
private fun PulseLookBodyView(body: PulseLookBody) {
    when (body) {
        is PulseLookBody.Date -> Column {
            Text(
                PulseText.dayLine(body.day),
                color = ConduitColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            listOf(body.what, body.whose).filter { it.isNotEmpty() }.joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                Text(it, color = ConduitColors.TextSecondary, fontSize = 14.sp, lineHeight = 19.sp)
            }
        }
        is PulseLookBody.Due -> Text(
            PulseText.dueLine(body.due, body.hasTime),
            color = ConduitColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        is PulseLookBody.Runs -> Column {
            if (body.job.isNotEmpty()) {
                Text(body.job, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                body.results.forEach { ok ->
                    Box(
                        Modifier
                            .size(width = 14.dp, height = 20.dp)
                            .background(
                                if (ok) ConduitColors.Success else Color(0xFFE5484D),
                                RoundedCornerShape(3.dp),
                            ),
                    )
                }
            }
        }
        is PulseLookBody.Promise -> Column {
            Text(body.said, color = ConduitColors.TextPrimary, fontSize = 15.sp, lineHeight = 20.sp)
            listOf(body.person, body.place, body.whenSaid).filter { it.isNotEmpty() }
                .joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                    Text(it, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
                }
        }
        is PulseLookBody.Status -> Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(8.dp).background(
                    when (body.state) {
                        PulseLookState.OK -> ConduitColors.Success
                        PulseLookState.WARN -> ConduitColors.Attention
                        PulseLookState.FAIL -> Color(0xFFE5484D)
                    },
                    CircleShape,
                ),
            )
            Spacer(Modifier.width(6.dp))
            Text(body.label, color = ConduitColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        is PulseLookBody.Steps -> Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            body.names.forEachIndexed { index, name ->
                Text(
                    name,
                    color = if (index == body.at) ConduitColors.TextPrimary else ConduitColors.TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = if (index == body.at) FontWeight.SemiBold else FontWeight.Normal,
                    textDecoration = if (index < body.at) TextDecoration.LineThrough else TextDecoration.None,
                )
            }
        }
        is PulseLookBody.Number -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(body.label, color = ConduitColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(8.dp))
            Text(
                listOf(formatPulseNumber(body.value), body.unit).filter { it.isNotEmpty() }.joinToString(" "),
                color = ConduitColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            body.was?.let { was ->
                Text(" · " + formatPulseNumber(was), color = ConduitColors.TextSecondary, fontSize = 14.sp)
            }
        }
        is PulseLookBody.Waiting -> Column {
            Text(
                listOf(body.person, body.what).joinToString(" "),
                color = ConduitColors.TextPrimary,
                fontSize = 15.sp,
                lineHeight = 20.sp,
            )
            body.since?.let { since ->
                Text(
                    trf("Since %s", PulseText.relativeDay(since)),
                    color = ConduitColors.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                )
            }
        }
        is PulseLookBody.Found -> Column {
            Text(body.asked, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
            Text(body.answer, color = ConduitColors.TextPrimary, fontSize = 15.sp, lineHeight = 20.sp)
            Text(body.place, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
        }
        is PulseLookBody.Brief -> Unit
        PulseLookBody.Plain -> Unit
    }
}

private fun formatPulseNumber(value: Double): String =
    if (value == value.toLong().toDouble()) "${value.toLong()}" else value.toString()

@Composable
private fun PulseLearnedSection(
    learned: PulseLearned,
    onUndoLesson: (PulseLesson) -> Unit,
    onReset: (PulsePreference?) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(20.dp))
            .border(1.dp, ConduitColors.overlay(0.07f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        learned.levels.entries.forEach { (kind, level) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    PulseCardKind.name(kind),
                    color = ConduitColors.TextPrimary,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(level.title, color = ConduitColors.TextSecondary, fontSize = 14.sp)
            }
        }
        if (learned.lessons.isEmpty()) {
            Text(
                tr("Nothing yet. Rate Pulse's cards and what it learns shows up here."),
                color = ConduitColors.TextSecondary,
                fontSize = 14.sp,
                lineHeight = 19.sp,
            )
        }
        learned.lessons.forEach { lesson ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    lesson.text,
                    color = ConduitColors.TextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onUndoLesson(lesson) }) {
                    Text(tr("Undo"), color = ConduitColors.Accent, fontSize = 13.sp)
                }
            }
        }
        learned.preferences.forEach { preference ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(preference.subject, color = ConduitColors.TextPrimary, fontSize = 14.sp, lineHeight = 19.sp)
                    Text(preference.detail, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
                }
                if (preference.scope != "all") {
                    TextButton(onClick = { onReset(preference) }) {
                        Text(tr("Reset"), color = ConduitColors.Accent, fontSize = 13.sp)
                    }
                }
            }
        }
        if (learned.preferences.isNotEmpty()) {
            TextButton(onClick = { onReset(null) }) {
                Text(tr("Start over"), color = ConduitColors.Attention, fontSize = 13.sp)
            }
        }
    }
}

/** Settings > Pulse's main options (iOS `PulseSettingsViews` overview + speak-up + reads). */
@Composable
private fun PulseSettingsSection(
    state: PulseState,
    busy: Boolean,
    watchesSpots: Boolean = false,
    spotRoomFull: Boolean = false,
    onChange: (JsonObject) -> Unit,
    onSetupPulse: () -> Unit,
    onPinHomeChat: () -> Unit,
    onChangeWatching: (JsonObject) -> Unit = onChange,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(20.dp))
            .border(1.dp, ConduitColors.overlay(0.07f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            tr("Pulse reads your chats, keeps track of what you and Hermes said you'd do, and brings things up as cards on the Pulse screen."),
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 17.sp,
        )
        SharingSwitchRow(tr("Pulse"), state.enabled, enabled = !busy) { on ->
            onChange(buildJsonObject { put("enabled", on) })
        }
        if (state.enabled) {
            when {
                state.running -> Text(
                    tr("Pulse is running on the dashboard."),
                    color = ConduitColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
                state.hermesTooOld -> Text(
                    tr("This Hermes is too old to run Pulse. Update Hermes, then restart the dashboard."),
                    color = ConduitColors.Attention,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
                else -> Text(
                    tr("The dashboard isn't running Pulse. Restart it after updating the plugin."),
                    color = ConduitColors.Attention,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
        }
        if (state.staleBuild) {
            Text(
                tr("The dashboard is running an older copy of Pulse. Restart it to use the update."),
                color = ConduitColors.Attention,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
        if (state.homeChat != null && state.homeProblem.isNotEmpty()) {
            // Something wrong with Pulse's hidden chat, in the plugin's own words (English).
            Text(state.homeProblem, color = ConduitColors.Attention, fontSize = 12.sp, lineHeight = 16.sp)
        }
        state.homeChat?.let { chat ->
            if (!chat.pinned) {
                // The chats list doesn't show it, so it's pinned from here.
                TextButton(onClick = onPinHomeChat, enabled = !busy) {
                    Text(tr("Pin it"), color = ConduitColors.Accent, fontSize = 15.sp)
                }
            }
        }
        if (state.homeChat == null) {
            PulseSectionHeading(tr("Set up Pulse"))
            Text(
                trf(
                    "Pulse keeps its reports in a chat of its own in the profile it runs in, %s. It stays out of your chats.",
                    profileDisplayName(state.profile ?: "default"),
                ),
                color = ConduitColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            )
            ActionButton(tr("Set up Pulse"), ConduitColors.Accent, enabled = !busy) { onSetupPulse() }
            if (state.homeProblem.isNotEmpty()) {
                // The plugin's own words, in English.
                Text(state.homeProblem, color = ConduitColors.Attention, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }

        PulseSectionHeading(tr("When Pulse speaks up"))
        SharingChoiceRow(
            tr("How often"),
            PulseNudgeText.title(state.nudge),
            PulseNudgeText.levels.map { PulseNudgeText.title(it) },
        ) { index ->
            val picked = PulseNudgeText.levels[index]
            if (picked != state.nudge) onChange(buildJsonObject { put("nudge", picked) })
        }
        Text(
            PulseNudgeText.detail(state.nudge),
            color = ConduitColors.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
        SharingSwitchRow(tr("Look through your chats"), state.dailyReport, enabled = !busy) { on ->
            onChange(buildJsonObject { put("daily_report", on) })
        }
        state.privatePushes?.let { hides ->
            SharingSwitchRow(tr("Hide private reminders on the Lock Screen"), hides, enabled = !busy) { on ->
                onChange(buildJsonObject { put("private_pushes", on) })
            }
        }

        PulseSectionHeading(tr("What Pulse reads"))
        SharingSwitchRow(tr("Memory"), state.memory, enabled = !busy) { on ->
            onChange(buildJsonObject { put("memory", on) })
        }
        Text(
            tr("Pulse keeps short notes on promises, plans and dates, so it can bring them up later. You can remove any of them."),
            color = ConduitColors.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
        state.inboxDeadlines?.let { deadlines ->
            SharingSwitchRow(tr("Deadlines from Shortcuts"), deadlines, enabled = !busy && state.memory) { on ->
                onChange(buildJsonObject { put("inbox_deadlines", on) })
            }
        }
        state.lookFirst?.let { lookFirst ->
            SharingSwitchRow(tr("Look things up first"), lookFirst, enabled = !busy) { on ->
                onChange(buildJsonObject { put("look_first", on) })
            }
            Text(
                tr("Before Pulse writes to you, it can check your calendar, reminders, contacts and alarms, look up places in Maps, and search the web when it follows up on a promise. It never changes anything on your phone."),
                color = ConduitColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
        state.whereYouAre?.let { whereOn ->
            SharingSwitchRow(tr("Where you are"), whereOn, enabled = !busy) { on ->
                onChangeWatching(buildJsonObject { put("where", on) })
            }
            Text(
                tr("Pulse can remind you of what you said you'd do at one of your saved places as you get there or leave, bring up something it saved for that moment, and use where you are when it looks things up. It reads your location only while this is on and Conduit shares it in the background. Each read is listed under When Hermes read your location."),
                color = ConduitColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
            if (whereOn && !state.whereReady) {
                Text(
                    tr("Pulse can't read where you are yet: in Settings > Location, turn on Share in the background, or Resume sharing if it's paused."),
                    color = ConduitColors.Attention,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
            if (whereOn) {
                state.walkingPast?.let { walking ->
                    SharingSwitchRow(tr("Walking past"), walking, enabled = !busy) { on ->
                        onChangeWatching(buildJsonObject { put("spots", on) })
                    }
                    Text(
                        tr("Pulse can ask Conduit to watch for a few kinds of shop near you, like a florist before an anniversary or a shop you said you'd stop at. Conduit searches Maps on this phone and tells your gateway the shop's name, when you came near it, how close, how accurate that was and how fast you were moving, never where the shop is. Only while Conduit shares your precise location in the background. Turning this off deletes the shops your gateway kept."),
                        color = ConduitColors.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                    if (walking && state.whereReady && !watchesSpots) {
                        Text(
                            tr("This phone isn't watching shops: in Settings > Location, share in the background at Precise, and allow Conduit's location all the time, with Precise location on."),
                            color = ConduitColors.Attention,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    } else if (walking && state.whereReady && spotRoomFull) {
                        Text(
                            tr("This phone isn't watching shops: your saved places use all the places Android lets Conduit watch. Remove one in Settings > Location to make room."),
                            color = ConduitColors.Attention,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        }
    }
}
