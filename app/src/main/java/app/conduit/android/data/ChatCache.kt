package app.conduit.android.data

import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.MessageReaction
import app.conduit.android.proto.Role
import app.conduit.android.proto.SessionSummary
import app.conduit.android.proto.ToolStep
import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Offline copy of the Chats list and the transcripts opened from it, ported
 * from iOS `OfflineChatCacheStore` (`Conduit/Services/OfflineChatCache.swift`).
 *
 * Everything lives in JSON files under the app's cache directory, one scope
 * for each (dashboard, profile) pair, so a cold launch or a reconnect shows
 * the last list and the last chats at once while the dashboard is asked
 * again. The copy is presentation only: a live listing or `session.resume`
 * replaces it, and [saveTranscript] refuses a snapshot older than the one on
 * disk, so a stale phone can't replace newer live rows.
 *
 * Bounded like the iOS store: at most [maxSessions] list rows and
 * [maxTranscripts] chats / [maxScopeBytes] per scope, the least recently
 * saved chats going first. A corrupt file is deleted and reads as missing.
 */
class ChatCache(
    private val root: File?,
    private val maxSessions: Int = MAX_SESSIONS,
    private val maxTranscripts: Int = MAX_TRANSCRIPTS,
    private val maxScopeBytes: Long = MAX_SCOPE_BYTES,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    /** The Chats list as it was last shown for one (dashboard, profile) scope. */
    data class SavedList(val savedAt: Long, val sessions: List<SessionSummary>)

    /** One saved conversation with its rows. */
    data class SavedTranscript(val sessionId: String, val savedAt: Long, val messages: List<ChatMessage>)

    /** Whether there is a directory to write to (tests may pass none). */
    val enabled: Boolean get() = root != null

    // ------------------------------------------------------------------
    // Chats list
    // ------------------------------------------------------------------

    /** The scope's saved list, or null when nothing is saved (or it is unreadable). */
    @Synchronized
    fun loadList(dashboard: String, profile: String): SavedList? {
        val file = listFile(dashboard, profile) ?: return null
        val obj = readObject(file) ?: return null
        val rows = (obj["sessions"] as? JsonArray) ?: return null
        val sessions = rows.mapNotNull { decodeSession(it) }
        val savedAt = obj.long("saved_at") ?: 0L
        if (sessions.isEmpty() && rows.isNotEmpty()) return null
        return SavedList(savedAt = savedAt, sessions = sessions)
    }

    /** Saves the list shown for the scope, capped at [maxSessions] rows. */
    @Synchronized
    fun saveList(dashboard: String, profile: String, sessions: List<SessionSummary>) {
        val file = listFile(dashboard, profile) ?: return
        val kept = sessions.take(maxSessions)
        val json = buildJsonObject {
            put("version", FORMAT_VERSION)
            put("saved_at", clock())
            put("sessions", JsonArray(kept.map(::encodeSession)))
        }
        writeAtomically(file, json.toString())
    }

    // ------------------------------------------------------------------
    // Transcripts
    // ------------------------------------------------------------------

    /** One saved conversation, or null when the scope has none (or it is unreadable). */
    @Synchronized
    fun loadTranscript(dashboard: String, profile: String, sessionId: String): SavedTranscript? {
        if (sessionId.isBlank()) return null
        val file = transcriptFile(dashboard, profile, sessionId) ?: return null
        val obj = readObject(file) ?: return null
        if (obj.string("session_id") != sessionId) return null
        val rows = (obj["messages"] as? JsonArray) ?: return null
        val messages = rows.mapNotNull { decodeMessage(it) }
        if (messages.isEmpty() && rows.isNotEmpty()) return null
        return SavedTranscript(sessionId, obj.long("saved_at") ?: 0L, messages)
    }

    /**
     * Saves a conversation's rows. Returns false when the copy on disk is
     * newer (its newest row postdates this snapshot's), so a stale phone
     * never replaces data the dashboard already brought. An unchanged copy
     * is not rewritten inside [UNCHANGED_REWRITE_MS].
     */
    @Synchronized
    fun saveTranscript(
        dashboard: String,
        profile: String,
        sessionId: String,
        messages: List<ChatMessage>,
        savedAt: Long = clock(),
    ): Boolean {
        if (sessionId.isBlank()) return false
        val storable = messages.filter { it.role != Role.Clarify && !it.pending }
        if (storable.isEmpty()) return false
        val existing = loadTranscript(dashboard, profile, sessionId)
        if (existing != null) {
            val onDisk = existing.messages.mapNotNull { it.timestamp }.maxOrNull()
            val incoming = storable.mapNotNull { it.timestamp }.maxOrNull()
            if (onDisk != null && incoming != null && onDisk > incoming + TIMESTAMP_SLACK) return false
            if (existing.messages == storable && savedAt - existing.savedAt < UNCHANGED_REWRITE_MS) return true
        }
        val file = transcriptFile(dashboard, profile, sessionId) ?: return false
        val json = buildJsonObject {
            put("version", FORMAT_VERSION)
            put("session_id", sessionId)
            put("saved_at", savedAt)
            put("messages", JsonArray(storable.map(::encodeMessage)))
        }
        if (!writeAtomically(file, json.toString())) return false
        trimScope(file.parentFile ?: return true, keep = file)
        return true
    }

    /** Forgets one conversation's saved rows (deleted or archived from this phone). */
    @Synchronized
    fun removeTranscript(dashboard: String, profile: String, sessionId: String) {
        transcriptFile(dashboard, profile, sessionId)?.delete()
    }

    // ------------------------------------------------------------------
    // Wipes
    // ------------------------------------------------------------------

    /** Sign Out: nothing cached for any dashboard or profile remains. */
    @Synchronized
    fun wipeAll() {
        root?.deleteRecursively()
    }

    /** Remove Dashboard: forget the address's cache, whichever profile was last shown. */
    @Synchronized
    fun wipeDashboard(dashboard: String) {
        if (dashboard.isBlank()) return
        File(root ?: return, scopeKey(dashboard)).deleteRecursively()
    }

    // ------------------------------------------------------------------
    // Files
    // ------------------------------------------------------------------

    private fun listFile(dashboard: String, profile: String): File? =
        File(scopeDirectory(dashboard, profile) ?: return null, LIST_FILE)

    private fun transcriptFile(dashboard: String, profile: String, sessionId: String): File? =
        File(scopeDirectory(dashboard, profile) ?: return null, "chat-" + scopeKey(sessionId) + ".json")

    private fun scopeDirectory(dashboard: String, profile: String): File? {
        val base = root ?: return null
        return File(File(base, scopeKey(dashboard)), scopeKey(profile))
    }

    /** A filesystem-safe, collision-resistant name for a dashboard, profile or chat id. */
    private fun scopeKey(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun readObject(file: File): JsonObject? {
        if (!file.isFile) return null
        return try {
            Json.parseToJsonElement(file.readText()) as? JsonObject
        } catch (t: Throwable) {
            // A half-written or corrupt copy is no copy; the next live answer
            // writes a good one.
            file.delete()
            null
        }
    }

    private fun writeAtomically(file: File, text: String): Boolean = try {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
        true
    } catch (t: Throwable) {
        false
    }

    /** Keeps the scope under its chat and byte budget, oldest file first. */
    private fun trimScope(directory: File, keep: File) {
        val files = directory.listFiles { f -> f.isFile && f.name.startsWith("chat-") }
            ?.sortedBy { it.lastModified() }
            ?: return
        var bytes = files.sumOf { it.length() }
        var count = files.size
        for (file in files) {
            if (file == keep) continue
            if (count <= maxTranscripts && bytes <= maxScopeBytes) break
            val length = file.length()
            if (file.delete()) {
                count -= 1
                bytes -= length
            }
        }
    }

    // ------------------------------------------------------------------
    // JSON shapes
    // ------------------------------------------------------------------

    private fun encodeSession(s: SessionSummary): JsonObject = buildJsonObject {
        put("id", s.id)
        put("title", s.title)
        s.preview?.let { put("preview", it) }
        s.updatedAt?.let { put("updated_at", it) }
        s.profile?.let { put("profile", it) }
        put("archived", s.archived)
        put("pinned", s.pinned)
        s.model?.let { put("model", it) }
        s.source?.let { put("source", it) }
    }

    private fun decodeSession(element: kotlinx.serialization.json.JsonElement): SessionSummary? {
        val obj = element as? JsonObject ?: return null
        val id = obj.string("id")?.takeIf { it.isNotBlank() } ?: return null
        return SessionSummary(
            id = id,
            title = obj.string("title") ?: "",
            preview = obj.string("preview"),
            updatedAt = obj.double("updated_at"),
            profile = obj.string("profile")?.takeIf { it.isNotBlank() },
            archived = obj.boolean("archived") ?: false,
            pinned = obj.boolean("pinned") ?: false,
            model = obj.string("model")?.takeIf { it.isNotBlank() },
            source = obj.string("source")?.takeIf { it.isNotBlank() },
        )
    }

    private fun encodeMessage(m: ChatMessage): JsonObject = buildJsonObject {
        put("id", m.id)
        put("role", when (m.role) {
            Role.User -> "user"
            Role.Assistant -> "assistant"
            Role.System -> "system"
            Role.Clarify -> "clarify"
        })
        put("text", m.text)
        m.reasoning?.let { put("reasoning", it) }
        m.timestamp?.let { put("timestamp", it) }
        m.rowId?.let { put("row_id", it) }
        if (m.reactions.isNotEmpty()) {
            put("reactions", JsonArray(m.reactions.map { r ->
                buildJsonObject {
                    put("emoji", r.emoji)
                    put("author", r.author)
                    r.at?.let { put("at", it) }
                }
            }))
        }
        if (m.tools.isNotEmpty()) {
            put("tools", JsonArray(m.tools.map { t ->
                buildJsonObject {
                    t.id?.let { put("id", it) }
                    put("name", t.name)
                    t.input?.let { put("input", it) }
                    t.output?.let { put("output", it) }
                    put("done", t.done)
                }
            }))
        }
        if (m.attachments.isNotEmpty()) {
            put("attachments", JsonArray(m.attachments.map { a ->
                buildJsonObject {
                    put("id", a.id)
                    put("name", a.name)
                    put("uri", a.uri)
                    put("mime", a.mimeType)
                    put("kind", a.kind.name)
                    a.byteCount?.let { put("bytes", it) }
                    a.preview?.let { put("preview", it) }
                }
            }))
        }
    }

    private fun decodeMessage(element: kotlinx.serialization.json.JsonElement): ChatMessage? {
        val obj = element as? JsonObject ?: return null
        val id = obj.string("id") ?: return null
        val role = when (obj.string("role")) {
            "user" -> Role.User
            "assistant" -> Role.Assistant
            "system" -> Role.System
            else -> return null
        }
        val reactions = (obj["reactions"] as? JsonArray).orEmpty().mapNotNull { entry ->
            val row = entry as? JsonObject ?: return@mapNotNull null
            val emoji = row.string("emoji") ?: return@mapNotNull null
            val author = row.string("author") ?: return@mapNotNull null
            MessageReaction(emoji = emoji, author = author, at = row.double("at"))
        }
        val tools = (obj["tools"] as? JsonArray).orEmpty().mapNotNull { entry ->
            val row = entry as? JsonObject ?: return@mapNotNull null
            ToolStep(
                id = row.string("id"),
                name = row.string("name") ?: return@mapNotNull null,
                input = row.string("input"),
                output = row.string("output"),
                done = row.boolean("done") ?: false,
            )
        }
        val attachments = (obj["attachments"] as? JsonArray).orEmpty().mapNotNull { entry ->
            val row = entry as? JsonObject ?: return@mapNotNull null
            val kind = runCatching { AttachmentKind.valueOf(row.string("kind").orEmpty()) }.getOrNull()
                ?: return@mapNotNull null
            Attachment(
                id = row.string("id") ?: return@mapNotNull null,
                name = row.string("name") ?: return@mapNotNull null,
                uri = row.string("uri") ?: return@mapNotNull null,
                mimeType = row.string("mime") ?: "application/octet-stream",
                kind = kind,
                byteCount = row.long("bytes"),
                preview = row.string("preview"),
            )
        }
        return ChatMessage(
            id = id,
            role = role,
            text = obj.string("text") ?: "",
            reasoning = obj.string("reasoning"),
            tools = tools,
            timestamp = obj.double("timestamp"),
            rowId = obj.long("row_id"),
            reactions = reactions,
            attachments = attachments,
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.boolean(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    companion object {
        const val FORMAT_VERSION = 1
        const val MAX_SESSIONS = 200
        const val MAX_TRANSCRIPTS = 50
        const val MAX_SCOPE_BYTES = 4L * 1024 * 1024
        /** A copy saved again with the same rows within this long keeps its file. */
        const val UNCHANGED_REWRITE_MS = 5 * 60 * 1000L
        /** Clock skew allowed when comparing row times. */
        const val TIMESTAMP_SLACK = 0.5

        private const val LIST_FILE = "list.json"
    }
}
