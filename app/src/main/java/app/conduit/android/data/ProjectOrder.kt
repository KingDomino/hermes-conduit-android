package app.conduit.android.data

import app.conduit.android.proto.ProjectSummary
import java.text.Collator

/**
 * How the Projects list is ordered, picked from the sort button on the
 * Projects heading (iOS `ProjectSort`, `Conduit/Models/ProjectOrder.swift:25-37`).
 * Home leads every order. Custom, the person's own dragged order that iOS
 * also offers, is not ported yet.
 */
enum class ProjectSort(private val titleEn: String) {
    Recent("Recent"),
    Name("Name"),;
    val title: String get() = tr(titleEn)
}

object ProjectOrder {

    /** `projects` as the list shows them: Home first, then the rest in [sort] (iOS `arranged`). */
    fun arranged(projects: List<ProjectSummary>, sort: ProjectSort): List<ProjectSummary> {
        val rest = projects.filterNot { it.isHome }
        val ordered = when (sort) {
            ProjectSort.Recent -> byRecent(rest)
            ProjectSort.Name -> rest.sortedWith(::compareByName)
        }
        return projects.filter { it.isHome } + ordered
    }

    /** A project's place in an order: its main folder, else its id (iOS `key(of:)`). */
    fun key(project: ProjectSummary): String =
        project.primaryPath?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: project.id

    /** When a project last had a chat: Hermes' own time, else its newest preview's (iOS `lastActivity`). */
    fun lastActivity(project: ProjectSummary): Double? =
        project.lastActive ?: project.previewSessions.mapNotNull { it.updatedAt }.maxOrNull()

    /** Newest activity first; ones with none last, by name (iOS `byRecent`). */
    private fun byRecent(projects: List<ProjectSummary>): List<ProjectSummary> =
        projects.sortedWith { a, b ->
            val x = lastActivity(a)
            val y = lastActivity(b)
            when {
                x != null && y != null && x != y -> y.compareTo(x)
                x != null && y == null -> -1
                x == null && y != null -> 1
                else -> compareByName(a, b)
            }
        }

    private fun compareByName(a: ProjectSummary, b: ProjectSummary): Int {
        val compared = Collator.getInstance().compare(a.title, b.title)
        return if (compared == 0) key(a).compareTo(key(b)) else compared
    }

    /**
     * The search: a project whose title, or one of its preview chats' titles,
     * holds the query, ignoring case and accents (iOS `displayedProjects`,
     * SidebarView.swift:776-785, and `matchesChatSearch`).
     */
    fun search(projects: List<ProjectSummary>, query: String): List<ProjectSummary> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return projects
        return projects.filter { project ->
            matches(project.title, trimmed) || project.previewSessions.any { matches(it.title, trimmed) }
        }
    }

    /** Case- and diacritic-insensitive "contains" (iOS `matchesChatSearch`). */
    fun matches(text: String, query: String): Boolean =
        fold(text).contains(fold(query))

    private fun fold(text: String): String =
        java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
}
