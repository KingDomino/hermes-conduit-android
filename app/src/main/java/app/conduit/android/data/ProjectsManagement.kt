package app.conduit.android.data

import app.conduit.android.data.trf
import app.conduit.android.proto.ProjectSummary

/**
 * Plan 2 task 2.7 slice B: the small rules behind the New Project sheet.
 * Copied from iOS `AppState+Projects.swift:588-626` (`projectCreationProblem`)
 * and `:450-470` (`isProjectEditable`).
 */
object ProjectsManagement {

    /** Home and the repos Hermes found on its own have no projects.db row to rename or delete. */
    fun isEditable(project: ProjectSummary): Boolean = !project.isHome && !project.isAuto

    /**
     * Why a new project can't be made as it stands, or null: Hermes would
     * take a second project of the same name, or a folder that is already
     * another project's, and list both (iOS `projectCreationProblem`).
     */
    fun creationProblem(
        name: String,
        folders: List<String>,
        existing: List<ProjectSummary>,
    ): String? {
        val trimmedName = name.trim()
        val made = existing.filter { isEditable(it) }
        if (trimmedName.isNotEmpty()) {
            val clash = made.firstOrNull {
                it.title.trim().equals(trimmedName, ignoreCase = true)
            }
            if (clash != null) return trf("There’s already a project named %s.", clash.title)
        }
        for (folder in folders) {
            val path = normalizedPath(folder)
            val owner = made.firstOrNull { project ->
                project.primaryPath?.let { normalizedPath(it) == path } == true
            }
            if (owner != null) return trf("%s is already the folder of %s.", folder, owner.title)
        }
        return null
    }

    /** A folder as compared: trimmed, without a trailing separator (iOS `normalizedWorkspacePath`). */
    fun normalizedPath(path: String): String {
        var value = path.trim()
        while (value.length > 1 && (value.endsWith("/") || value.endsWith("\\"))) {
            value = value.dropLast(1)
        }
        return value
    }
}
