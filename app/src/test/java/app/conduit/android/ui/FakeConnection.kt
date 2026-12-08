package app.conduit.android.ui

import app.conduit.android.data.ChatIds
import app.conduit.android.data.Credentials
import app.conduit.android.data.Resumed
import app.conduit.android.net.SocketState
import app.conduit.android.proto.Approval
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.ClarifyOutcome
import app.conduit.android.proto.ReactionResult
import app.conduit.android.proto.ReactionTarget
import app.conduit.android.proto.RedirectOutcome
import app.conduit.android.proto.SessionSummary
import app.conduit.android.proto.SlashCatalog
import app.conduit.android.proto.StreamEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** Test fake for [ConduitConnection]. */
class FakeConnection(val signInError: Throwable? = null) : ConduitConnection {
    override val state = MutableStateFlow(SocketState.Open)
    override val status = MutableStateFlow(app.conduit.android.data.ConnectionStatus())
    override val events = MutableSharedFlow<StreamEvent>(extraBufferCapacity = 8192)
    override val reconnected = MutableSharedFlow<Unit>(extraBufferCapacity = 8192)
    override val lastError = MutableStateFlow<app.conduit.android.net.AuthError?>(null)

    var lastCredentials: Credentials? = null
    var saved: Credentials? = null

    /** How many times a waiting message ended the quiet return window. */
    var endQuietReturnCalls = 0

    // send
    var sendError: Throwable? = null
    val sendCalls = mutableListOf<Pair<String, String>>()   // (id, text)

    // queue
    var queuedSendError: Throwable? = null
    /** Thrown per call, in order, before [queuedSendError]; null entries pass. */
    val queuedSendErrors = mutableListOf<Throwable?>()
    val queuedSendCalls = mutableListOf<Pair<String, String>>()   // (id, text)

    // steer / redirect
    var redirectOutcome: RedirectOutcome = RedirectOutcome.Redirected
    var redirectError: Throwable? = null
    val redirectCalls = mutableListOf<Pair<String, String>>()   // (id, text)

    // busy input mode
    var busyInputModeResult: app.conduit.android.data.BusyInputMode = app.conduit.android.data.BusyInputMode.Interrupt
    var busyInputModeError: Throwable? = null
    var busyInputModeCalls = 0

    // reactions
    data class ReactCall(val id: String, val target: ReactionTarget, val emoji: String?)
    var reactResult: ReactionResult = ReactionResult(rowId = 1, reactions = emptyList())
    var reactError: Throwable? = null
    val reactCalls = mutableListOf<ReactCall>()

    // slash commands
    var slashCatalogResult: SlashCatalog = SlashCatalog(commands = emptyList())
    var slashCatalogError: Throwable? = null
    val slashCatalogCalls = mutableListOf<String?>()
    var slashExecResult: String? = null
    var slashExecError: Throwable? = null
    val slashExecCalls = mutableListOf<Pair<String, String>>()   // (id, command)

    // interrupt
    val interruptCalls = mutableListOf<String>()

    // resume
    val resumeCalls = mutableListOf<String>()
    var resumeResult: Resumed? = null
    var resumeMessages: List<ChatMessage> = emptyList()
    var resumeRunning: Boolean = false
    /** Events the gateway sends while the resume answer is on its way. */
    var resumeEmits: List<StreamEvent> = emptyList()

    // approval
    val approvalCalls = mutableListOf<Pair<Approval, String>>()
    var approvalError: Throwable? = null

    // clarify (plan 2, task 2.4)
    data class ClarifyCall(val requestId: String, val questionId: String?, val answer: String)
    var clarifyOutcome: ClarifyOutcome = ClarifyOutcome.Accepted(remaining = null)
    var clarifyError: Throwable? = null
    /** Thrown per call, in order, before [clarifyError]; null entries pass. */
    val clarifyErrors = mutableListOf<Throwable?>()
    val clarifyCalls = mutableListOf<ClarifyCall>()

    // sessions / profiles
    var sessionsResult: List<SessionSummary> = emptyList()
    var profilesResult: List<String> = listOf("default")
    var sessionsError: Throwable? = null
    var sessionsCalls = 0

    // chat management (plan 2, task 2.2)
    var renameResult: String? = null
    var renameError: Throwable? = null
    val renameCalls = mutableListOf<Pair<String, String>>()   // (id, title)

    data class PinCall(val id: String, val pinned: Boolean, val profile: String)
    var pinError: Throwable? = null
    val pinCalls = mutableListOf<PinCall>()

    data class ArchiveCall(val id: String, val archived: Boolean, val profile: String)
    var archiveError: Throwable? = null
    val archiveCalls = mutableListOf<ArchiveCall>()

    var deleteError: Throwable? = null
    val deleteCalls = mutableListOf<Pair<String, String>>()   // (id, profile)

    var doneIdsResult: Set<String> = emptySet()
    var doneIdsError: Throwable? = null
    val doneIdsCalls = mutableListOf<String>()

    data class DoneCall(val ids: List<String>, val done: Boolean, val profile: String)
    var doneWriteError: Throwable? = null
    var doneWriteResult: Set<String>? = null
    val doneWriteCalls = mutableListOf<DoneCall>()

    override fun resumeSaved(c: Credentials) { saved = c }
    override suspend fun signIn(c: Credentials) {
        signInError?.let { throw it }
        lastCredentials = c
        saved = c
    }

    override fun signOut() { saved = null }
    override fun savedCredentials(): Credentials? = saved
    override fun endQuietReturn() { endQuietReturnCalls++ }
    override suspend fun sessions(): List<SessionSummary> {
        sessionsCalls++
        sessionsError?.let { throw it }
        return sessionsResult
    }
    override suspend fun profiles(): List<String> = profilesResult
    override suspend fun createSession(): ChatIds = ChatIds(live = "live-new", stored = "stored-new")

    override suspend fun resume(stored: String): Resumed {
        resumeCalls += stored
        // A turn that ends while the answer is on its way: the phone's event
        // collector is already listening (it subscribed when the chat
        // opened), and the gateway writes these before its resume answer
        // lands.
        if (resumeEmits.isNotEmpty()) {
            kotlinx.coroutines.yield()
            resumeEmits.forEach { events.tryEmit(it) }
            kotlinx.coroutines.yield()
        }
        resumeResult?.let { return it }
        return Resumed(ChatIds(live = "live-$stored", stored = stored), resumeMessages, resumeRunning)
    }

    override suspend fun send(id: String, text: String) {
        sendCalls += id to text
        sendError?.let { throw it }
    }

    override suspend fun sendQueued(id: String, text: String) {
        queuedSendCalls += id to text
        if (queuedSendErrors.isNotEmpty()) queuedSendErrors.removeAt(0)?.let { throw it }
        queuedSendError?.let { throw it }
    }

    override suspend fun redirect(id: String, text: String): RedirectOutcome {
        redirectCalls += id to text
        redirectError?.let { throw it }
        return redirectOutcome
    }

    override suspend fun busyInputMode(): app.conduit.android.data.BusyInputMode {
        busyInputModeCalls++
        busyInputModeError?.let { throw it }
        return busyInputModeResult
    }

    override suspend fun react(id: String, target: ReactionTarget, emoji: String?): ReactionResult {
        reactCalls += ReactCall(id, target, emoji)
        reactError?.let { throw it }
        return reactResult
    }

    override suspend fun slashCatalog(id: String?): SlashCatalog {
        slashCatalogCalls += id
        slashCatalogError?.let { throw it }
        return slashCatalogResult
    }

    override suspend fun slashExec(id: String, command: String): String? {
        slashExecCalls += id to command
        slashExecError?.let { throw it }
        return slashExecResult
    }

    override suspend fun interrupt(id: String) { interruptCalls += id }
    override suspend fun answerApproval(a: Approval, choice: String) {
        approvalCalls += a to choice
        approvalError?.let { throw it }
    }

    override suspend fun answerClarify(requestId: String, questionId: String?, answer: String): ClarifyOutcome {
        clarifyCalls += ClarifyCall(requestId, questionId, answer)
        if (clarifyErrors.isNotEmpty()) clarifyErrors.removeAt(0)?.let { throw it }
        clarifyError?.let { throw it }
        return clarifyOutcome
    }

    override suspend fun renameSession(sessionId: String, title: String): String {
        renameCalls += sessionId to title
        renameError?.let { throw it }
        return renameResult ?: title
    }

    override suspend fun setPinned(sessionId: String, pinned: Boolean, profile: String) {
        pinCalls += PinCall(sessionId, pinned, profile)
        pinError?.let { throw it }
    }

    override suspend fun setArchived(sessionId: String, archived: Boolean, profile: String) {
        archiveCalls += ArchiveCall(sessionId, archived, profile)
        archiveError?.let { throw it }
    }

    override suspend fun deleteSession(sessionId: String, profile: String) {
        deleteCalls += sessionId to profile
        deleteError?.let { throw it }
    }

    override suspend fun doneIds(profile: String): Set<String> {
        doneIdsCalls += profile
        doneIdsError?.let { throw it }
        return doneIdsResult
    }

    override suspend fun setDone(sessionIds: List<String>, done: Boolean, profile: String): Set<String>? {
        doneWriteCalls += DoneCall(sessionIds, done, profile)
        doneWriteError?.let { throw it }
        return doneWriteResult
    }

    // preview pages (`::preview`)
    var previewHtml: String? = null
    var previewError: Throwable? = null
    val previewCalls = mutableListOf<String>()

    override suspend fun readPreview(path: String): String? {
        previewCalls += path
        previewError?.let { throw it }
        return previewHtml
    }

    // review cards (plan 2, task 2.6)
    var reviewRoundAnswer: kotlinx.serialization.json.JsonObject? = null
    var reviewRoundError: Throwable? = null
    val reviewRoundCalls = mutableListOf<Pair<String, Int?>>()
    var tapCardTaken: Boolean = true
    var tapCardError: Throwable? = null
    val tapCardCalls = mutableListOf<kotlinx.serialization.json.JsonObject>()

    override suspend fun reviewRound(id: String, round: Int?): kotlinx.serialization.json.JsonObject? {
        reviewRoundCalls += id to round
        reviewRoundError?.let { throw it }
        return reviewRoundAnswer
    }

    override suspend fun tapCard(body: kotlinx.serialization.json.JsonObject): Boolean {
        tapCardCalls += body
        tapCardError?.let { throw it }
        return tapCardTaken
    }

    // attachments and pictures (plan 2, task 2.3)
    data class ImageAttachCall(val id: String, val base64: String, val filename: String)
    var attachImageError: Throwable? = null
    var attachImagePath: String? = "/staged/photo.png"
    val attachImageCalls = mutableListOf<ImageAttachCall>()

    data class FileAttachCall(val id: String, val dataUrl: String, val name: String)
    var attachFileError: Throwable? = null
    var attachFileReference: String? = "@file:/staged/file.txt"
    val attachFileCalls = mutableListOf<FileAttachCall>()
    val detachImageCalls = mutableListOf<Pair<String, String>>()   // (id, path)

    var pictureClientValue: okhttp3.OkHttpClient? = null
    var readPictureBytes: ByteArray? = null
    val readPictureCalls = mutableListOf<String>()

    override suspend fun attachImage(id: String, base64: String, filename: String): String? {
        attachImageCalls += ImageAttachCall(id, base64, filename)
        attachImageError?.let { throw it }
        return attachImagePath
    }

    override suspend fun detachImage(id: String, path: String) {
        detachImageCalls += id to path
    }

    override suspend fun attachFile(id: String, dataUrl: String, name: String): String? {
        attachFileCalls += FileAttachCall(id, dataUrl, name)
        attachFileError?.let { throw it }
        return attachFileReference
    }

    override suspend fun pictureClient(): okhttp3.OkHttpClient? = pictureClientValue

    override suspend fun readPicture(url: String): ByteArray? {
        readPictureCalls += url
        return readPictureBytes
    }

    // test helpers
    fun tryEmitEvent(e: StreamEvent): Boolean = events.tryEmit(e)
    suspend fun emitEvent(e: StreamEvent) = events.emit(e)
    fun emitReconnected() { reconnected.tryEmit(Unit) }
}
