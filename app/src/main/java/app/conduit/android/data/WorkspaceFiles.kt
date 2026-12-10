package app.conduit.android.data

import app.conduit.android.net.DashboardHttp
import app.conduit.android.net.DashboardHttpException
import app.conduit.android.proto.WorkspaceEntry
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.io.IOException

/**
 * The Folder tab's reads (iOS `WorkspaceFilesClient`, `WorkspaceFiles.swift:1-489`):
 * one root at a time, read through the host's notifier plugin
 * (`/api/plugins/conduit_push/workspace/...`, plugin 0.109+), with the file's
 * own contents read through Hermes' `/api/fs/...` routes. A listing the plugin
 * doesn't serve (an older host, or the plugin off for the profile) falls back
 * to Hermes' own `/api/fs/list`, which has names only.
 *
 * Writes (make, rename, move, upload, delete) and search stay out of this
 * port: the screen is read-only.
 */
class WorkspaceApi(private val http: DashboardHttp) {

    /** A folder of the plugin's tree, or Hermes' own listing when the plugin can't serve it. */
    suspend fun list(root: String, path: String, profile: String): WorkspaceListing {
        return try {
            val answer = http.json(
                "GET",
                "$PLUGIN_PATH/list",
                // iOS `requestPath` sorts the query's keys: path, then root.
                listOf("path" to path, "root" to root) + profileQuery(profile),
            )
            WorkspaceParse.listing(answer, path) ?: throw WorkspaceFailure(errorOf(answer) ?: tr(MALFORMED))
        } catch (e: DashboardHttpException) {
            // "Plugin not found" on a host without the workspace routes, and a
            // profile that has the plugin off: Hermes' own listing shows the
            // folder's names meanwhile (iOS `workspaceDirectoryEntries`).
            if (e.status == 400 || e.status == 404 || e.status == 405) directory(path, profile) else throw e
        }
    }

    /** The folder's files changed lately (iOS `recent`). */
    suspend fun recent(root: String, profile: String): List<WorkspaceEntry> {
        val answer = http.json("GET", "$PLUGIN_PATH/recent", listOf("root" to root) + profileQuery(profile))
        errorOf(answer)?.let { throw WorkspaceFailure(it) }
        return WorkspaceParse.entries(answer)
    }

    /** A text file's first part, through `/api/fs/read-text` (iOS `readWorkspaceText`). */
    suspend fun readText(path: String, profile: String): WorkspaceFilePreview {
        val answer = http.json("GET", FS_READ_TEXT_PATH, listOf("path" to path) + profileQuery(profile))
        errorOf(answer)?.let { throw WorkspaceFailure(it) }
        return WorkspaceParse.preview(answer) ?: throw WorkspaceFailure(tr(MALFORMED))
    }

    /** A picture's bytes, through `/api/fs/read-data-url` (iOS `GatewayMediaDataURLResolver`). */
    suspend fun imageBytes(path: String, profile: String): ByteArray? {
        val answer = http.json("GET", FS_READ_DATA_URL_PATH, listOf("path" to path) + profileQuery(profile))
        val dataUrl = (answer["dataUrl"] as? JsonPrimitive)?.contentOrNull ?: return null
        return DataURLLimits.decodeBase64DataUrl(dataUrl)
    }

    /** Hermes' own folder listing, without sizes or dates. */
    private suspend fun directory(path: String, profile: String): WorkspaceListing {
        val answer = http.json("GET", FS_LIST_PATH, listOf("path" to path) + profileQuery(profile))
        errorOf(answer)?.let { throw WorkspaceFailure(it) }
        return WorkspaceListing(
            path = (answer["path"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: path,
            entries = WorkspaceParse.fsEntries(answer),
        )
    }

    /** The host's own words when it refused, or null. */
    private fun errorOf(answer: JsonObject): String? =
        (answer["error"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun profileQuery(profile: String): List<Pair<String, String>> =
        if (profile.isBlank() || profile == DEFAULT_PROFILE) emptyList() else listOf("profile" to profile)

    companion object {
        /** The plugin's workspace routes (iOS `WorkspaceFilesClient.path`). */
        const val PLUGIN_PATH = "/api/plugins/conduit_push/workspace"

        /** Hermes' own routes (iOS `AppState+Workspace.swift:345-388`). */
        const val FS_LIST_PATH = "/api/fs/list"
        const val FS_READ_TEXT_PATH = "/api/fs/read-text"
        const val FS_READ_DATA_URL_PATH = "/api/fs/read-data-url"

        private const val DEFAULT_PROFILE = "default"

        /** iOS `Failure.malformed`, in the words the room files' upload uses. */
        const val MALFORMED = "The host's answer couldn't be read. Update the Conduit plugin and try again."
    }
}

/** A folder's listing as the workspace routes answer it (iOS `WorkspaceListing`). */
data class WorkspaceListing(
    val path: String,
    val entries: List<WorkspaceEntry> = emptyList(),
    /** The folder holds more than the host lists. */
    val truncated: Boolean = false,
)

/** A text file's first part, as `/api/fs/read-text` answers it (iOS `WorkspaceFilePreview`). */
data class WorkspaceFilePreview(
    /** Where Hermes says the file is; null when it didn't say. */
    val resolvedPath: String?,
    val binary: Boolean,
    val byteSize: Long,
    val language: String,
    val mimeType: String,
    val text: String,
    val truncated: Boolean,
)

/** A folder the Folder screen can open (iOS `WorkspaceRoot`). */
data class WorkspaceRootOption(
    val path: String,
    val title: String,
    /** The open chat's own folder, rather than a project's. */
    val isChat: Boolean = false,
)

/** Why the workspace routes couldn't be read: the host's own words. */
class WorkspaceFailure(message: String) : IOException(message)

/** Parsers for the workspace routes and Hermes' file listing. */
object WorkspaceParse {

    /** A `list` answer; null when it holds no `entries` at all (iOS `listing`). */
    fun listing(result: JsonElement, askedPath: String): WorkspaceListing? {
        val obj = result as? JsonObject ?: return null
        val rows = obj["entries"] as? JsonArray ?: return null
        return WorkspaceListing(
            path = (obj["path"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: askedPath,
            entries = rows.mapNotNull { entry(it) },
            truncated = (obj["truncated"] as? JsonPrimitive)?.booleanOrNull ?: false,
        )
    }

    /** An `entries` array's rows, with sizes and dates when the plugin gives them. */
    fun entries(result: JsonElement): List<WorkspaceEntry> {
        val obj = result as? JsonObject ?: return emptyList()
        val rows = obj["entries"] as? JsonArray ?: return emptyList()
        return rows.mapNotNull { entry(it) }
    }

    /** One row: its name and path are required, as iOS `WorkspaceEntry(row:)` has them. */
    fun entry(row: JsonElement): WorkspaceEntry? {
        val obj = row as? JsonObject ?: return null
        val name = text(obj["name"])?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val path = text(obj["path"])?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return WorkspaceEntry(
            name = name,
            path = path,
            isDirectory = (obj["isDirectory"] as? JsonPrimitive)?.booleanOrNull ?: false,
            size = number(obj["size"])?.toLong(),
            modified = number(obj["mtime"]),
        )
    }

    /** Hermes' own listing: names only, folders first, each kind by name (iOS `workspaceDirectoryEntries`). */
    fun fsEntries(result: JsonElement): List<WorkspaceEntry> {
        val obj = result as? JsonObject ?: return emptyList()
        val rows = obj["entries"] as? JsonArray ?: return emptyList()
        return rows.mapNotNull { entry(it) }
            .sortedWith(compareByDescending<WorkspaceEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    /** A `read-text` answer (iOS `readWorkspaceText`), or null when it can't be read. */
    fun preview(result: JsonElement): WorkspaceFilePreview? {
        val obj = result as? JsonObject ?: return null
        return WorkspaceFilePreview(
            resolvedPath = text(obj["path"])?.takeIf { it.isNotBlank() },
            binary = (obj["binary"] as? JsonPrimitive)?.booleanOrNull ?: false,
            byteSize = number(obj["byteSize"])?.toLong() ?: 0,
            language = text(obj["language"]) ?: "text",
            mimeType = text(obj["mimeType"]) ?: "text/plain",
            text = text(obj["text"]) ?: "",
            truncated = (obj["truncated"] as? JsonPrimitive)?.booleanOrNull ?: false,
        )
    }

    private fun text(el: JsonElement?): String? = when (el) {
        null, JsonNull -> null
        is JsonPrimitive -> el.contentOrNull
        else -> null
    }

    private fun number(el: JsonElement?): Double? = (el as? JsonPrimitive)?.doubleOrNull
        ?: (el as? JsonPrimitive)?.longOrNull?.toDouble()
}
