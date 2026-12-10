package app.conduit.android.proto

import app.conduit.android.data.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Plan 2 task 2.7 slice B: Hermes' projects (plan2.md §11). Projects are
 * profile-scoped and define session membership by their folders; Conduit
 * only presents that server-side grouping. Normalized as iOS does in
 * `HermesClient.swift:6187-6280`.
 */

/** A server-owned workspace from Hermes' `projects.*` (iOS `ProjectSummary`, Models.swift:1336). */
data class ProjectSummary(
    val id: String,
    val title: String,
    val primaryPath: String? = null,
    val colorHex: String? = null,
    /** Chats in no project. */
    val isHome: Boolean = false,
    /** A repo Hermes discovered on its own: it has no projects.db row to rename or delete. */
    val isAuto: Boolean = false,
    val sessionCount: Int = 0,
    /** When its newest chat was last active, for the list's Recent order. */
    val lastActive: Double? = null,
    val previewSessions: List<SessionSummary> = emptyList(),
    /** Under All, the profile whose project a tap opens (`ProjectAcrossProfiles.listing`). */
    val listedProfile: String? = null,
    /** Under All, every listed profile with the same project. */
    val listedProfiles: List<String>? = null,
) {
    /**
     * A Projects row's id: under All two profiles' folderless projects are
     * separate rows, so the profile is part of the key
     * (iOS `listID`, ProjectAcrossProfiles.swift:128-132).
     */
    val listId: String get() = listedProfile?.let { "$it\u001F$id" } ?: id
}

/** One folder group of a project's chats (iOS `ProjectSessionLane`). */
data class ProjectSessionLane(
    val id: String,
    val title: String,
    val sessions: List<SessionSummary> = emptyList(),
    /** The folder the lane's sessions ran in, when Hermes names one apart from the label. */
    val path: String? = null,
)

/** A project's page: its lanes, newest chats first as Hermes returns them (iOS `ProjectSessionDetail`). */
data class ProjectSessionDetail(
    val id: String,
    val title: String,
    val lanes: List<ProjectSessionLane> = emptyList(),
)

/** One profile's part of a project's page (iOS `ProjectProfileLanes`). */
data class ProjectProfileLanes(
    val profile: String,
    val lanes: List<ProjectSessionLane> = emptyList(),
) {
    val sessionCount: Int get() = lanes.sumOf { it.sessions.size }
}

/**
 * One folder or file in Hermes' host filesystem, for the project folder
 * picker and the Folder screen. [size] and [modified] (epoch seconds) come
 * with the plugin's workspace listing; Hermes' own listing has neither.
 */
data class WorkspaceEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long? = null,
    val modified: Double? = null,
)

/** A folder's listing, or why it couldn't be read (iOS `ProjectFolderPickerSheet.open`). */
data class WorkspaceFolders(
    val entries: List<WorkspaceEntry> = emptyList(),
    val error: String? = null,
)

/** Parsers for projects and the folder picker (`projects.tree`, `projects.project_sessions`). */
object ProjectsParse {

    /** `projects.tree` -> its projects, each tagged with the [profile] that was read. */
    fun tree(result: JsonElement, profile: String? = null): List<ProjectSummary> {
        val records = when (result) {
            is JsonArray -> result
            is JsonObject -> result["projects"] as? JsonArray ?: return emptyList()
            else -> return emptyList()
        }
        return records.mapNotNull { project(it, profile) }
    }

    /** One project record, as `projects.tree` and `projects.create` answer it. */
    fun project(item: JsonElement, profile: String? = null): ProjectSummary? {
        val obj = item as? JsonObject ?: return null
        val id = stringOf(obj["id"])?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val title = firstNonEmpty(obj["label"], obj["name"], obj["title"]) ?: tr("Untitled project")
        val previews = (obj["preview_sessions"] as? JsonArray)
            ?: (obj["previewSessions"] as? JsonArray)
            ?: JsonArray(emptyList())
        val isHome = boolOf(obj["isNoProject"]) ?: boolOf(obj["is_no_project"]) ?: false
        // Only projects made in Hermes have a projects.db row, and their ids are
        // `p_<hex>`; without the flag, any non-Home id without that prefix is
        // auto, so rename and delete fail closed (iOS normalizeProject).
        val isAuto = boolOf(obj["isAuto"]) ?: boolOf(obj["is_auto"])
            ?: (!isHome && !id.startsWith("p_"))
        val folderPath = (obj["folders"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("path") }
            .mapNotNull { stringOf(it)?.trim()?.takeIf { value -> value.isNotEmpty() } }
            .firstOrNull()
        // The tree emits `primary_path` as `path`, null for a project whose
        // primary folder was removed; anchor at its first repo root then, as
        // Hermes Desktop does. Home is excluded: a repo node there must not
        // turn detached chats into folder-anchored ones.
        val repoPath = if (isHome) {
            null
        } else {
            (obj["repos"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.get("path") }
                .mapNotNull { stringOf(it)?.trim()?.takeIf { value -> value.isNotEmpty() } }
                .firstOrNull()
        }
        val previewSessions = Parse.sessions(previews)
        val count = intOf(obj["session_count"]) ?: intOf(obj["sessionCount"]) ?: previewSessions.size
        return ProjectSummary(
            id = id,
            title = title,
            primaryPath = firstNonEmpty(obj["path"], obj["primary_path"], obj["primaryPath"])
                ?: folderPath
                ?: repoPath,
            colorHex = stringOf(obj["color"]),
            isHome = isHome,
            isAuto = isAuto,
            sessionCount = count,
            lastActive = doubleOf(obj["lastActive"]) ?: doubleOf(obj["last_active"]),
            previewSessions = previewSessions,
            listedProfile = profile,
        )
    }

    /** The project a `projects.create` answer names (`{ project: {…} }`). */
    fun createdProject(result: JsonElement, profile: String? = null): ProjectSummary? {
        val obj = result as? JsonObject ?: return null
        return project(obj["project"] ?: return null, profile)
    }

    /** `projects.project_sessions` (plan2.md §11) -> its lanes, as iOS builds them. */
    fun projectSessions(result: JsonElement, profile: String? = null): ProjectSessionDetail? {
        val obj = result as? JsonObject ?: return null
        val projectObject = obj["project"] as? JsonObject ?: return null
        val id = stringOf(projectObject["id"])?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val title = firstNonEmpty(projectObject["label"], projectObject["name"], projectObject["title"]) ?: tr("Project")
        val repos = (projectObject["repos"] as? JsonArray).orEmpty()
        val multipleRepos = repos.size > 1
        val lanes = mutableListOf<ProjectSessionLane>()

        for (repo in repos) {
            val repoObject = repo as? JsonObject ?: continue
            val repoLabel = firstNonEmpty(repoObject["label"], repoObject["path"]) ?: tr("Workspace")
            for (group in (repoObject["groups"] as? JsonArray).orEmpty()) {
                val groupObject = group as? JsonObject ?: continue
                val groupId = stringOf(groupObject["id"]) ?: java.util.UUID.randomUUID().toString()
                val groupLabel = firstNonEmpty(groupObject["label"], groupObject["path"]) ?: tr("Sessions")
                val groupPath = firstNonEmpty(groupObject["path"], groupObject["cwd"])
                val sessions = Parse.sessions((groupObject["sessions"] as? JsonArray) ?: JsonArray(emptyList()))
                if (sessions.isEmpty()) continue
                lanes += ProjectSessionLane(
                    id = groupId,
                    title = if (multipleRepos) "$repoLabel · $groupLabel" else groupLabel,
                    sessions = sessions,
                    path = if (groupPath == groupLabel) null else groupPath,
                )
            }
        }

        if (lanes.isEmpty()) {
            val previews = (projectObject["preview_sessions"] as? JsonArray)
                ?: (projectObject["previewSessions"] as? JsonArray)
                ?: JsonArray(emptyList())
            val sessions = Parse.sessions(previews)
            if (sessions.isNotEmpty()) {
                lanes += ProjectSessionLane(id = "$id-recent", title = tr("Recent"), sessions = sessions)
            }
        }
        return ProjectSessionDetail(id = id, title = title, lanes = lanes)
    }

    /** `GET /api/fs/list` -> the folders and files it names, folders first as iOS sorts them. */
    fun workspaceListing(result: JsonElement): List<WorkspaceEntry> {
        val obj = result as? JsonObject ?: return emptyList()
        val entries = obj["entries"] as? JsonArray ?: return emptyList()
        return entries.mapNotNull { entry ->
            val row = entry as? JsonObject ?: return@mapNotNull null
            val name = stringOf(row["name"])?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val path = stringOf(row["path"])?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            WorkspaceEntry(name = name, path = path, isDirectory = boolOf(row["isDirectory"]) ?: false)
        }.sortedWith(compareByDescending<WorkspaceEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    /** The folder a `workspace/mkdir` answer made, if it names one. */
    fun madeFolder(result: JsonElement): WorkspaceEntry? {
        val obj = result as? JsonObject ?: return null
        val entry = obj["entry"] as? JsonObject ?: obj
        val name = stringOf(entry["name"])?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val path = stringOf(entry["path"])?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return WorkspaceEntry(name = name, path = path, isDirectory = true)
    }

    private fun firstNonEmpty(vararg els: JsonElement?): String? =
        els.firstNotNullOfOrNull { stringOf(it)?.trim()?.takeIf { value -> value.isNotEmpty() } }

    private fun stringOf(el: JsonElement?): String? = when (el) {
        null, JsonNull -> null
        is JsonPrimitive -> el.contentOrNull
        else -> null
    }

    private fun intOf(el: JsonElement?): Int? = when (el) {
        is JsonPrimitive -> el.intOrNull
            ?: el.doubleOrNull?.toInt()
            ?: el.contentOrNull?.trim()?.toIntOrNull()
        else -> null
    }

    private fun doubleOf(el: JsonElement?): Double? = (el as? JsonPrimitive)?.doubleOrNull

    private fun boolOf(el: JsonElement?): Boolean? = (el as? JsonPrimitive)?.booleanOrNull
}
