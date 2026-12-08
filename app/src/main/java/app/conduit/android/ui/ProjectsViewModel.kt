package app.conduit.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.conduit.android.data.CredentialStore
import app.conduit.android.data.ProjectAcrossProfiles
import app.conduit.android.data.ProjectsManagement
import app.conduit.android.proto.ProjectProfileLanes
import app.conduit.android.proto.ProjectSessionLane
import app.conduit.android.proto.ProjectSummary
import app.conduit.android.proto.WorkspaceFolders
import app.conduit.android.net.SocketState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the Projects list shows. */
data class ProjectsUiState(
    val projects: List<ProjectSummary> = emptyList(),
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    /** Project `listId`s with a chat the user hasn't seen (plan2.md §12). */
    val unread: Set<String> = emptySet(),
    val profiles: List<String> = emptyList(),
    val currentProfile: String = "default",
)

/** One project's page: its profile's lanes, then every other profile's in the same folder. */
data class ProjectPageState(
    val project: ProjectSummary,
    val parts: List<ProjectProfileLanes> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
) {
    /** The folders across profiles, merged (iOS `ProjectAcrossProfiles.lanes`). */
    fun lanes(filter: String? = null): List<ProjectSessionLane> =
        ProjectAcrossProfiles.lanes(parts, filter)

    /** The profiles with chats here, when there are two or more (iOS `mixedProfiles`). */
    val mixedProfiles: List<String>
        get() = ProjectAcrossProfiles.profilesWithChats(parts).takeIf { it.size > 1 }.orEmpty()
}

/** What the New Project sheet's Create came to. */
sealed interface ProjectCreateOutcome {
    data class Created(val project: ProjectSummary) : ProjectCreateOutcome
    data class Failed(val message: String?) : ProjectCreateOutcome
}

/**
 * The Projects list and a project's page (plan 2, task 2.7 slice B): the
 * profile's `projects.tree`, a page that gathers every profile's chats in
 * the same folder (`ProjectAcrossProfiles`), and making a project from a
 * folder. No Android Context; dependencies come through the constructor.
 */
class ProjectsViewModel(
    private val connection: ConduitConnection,
    private val credentialStore: CredentialStore,
) : ViewModel() {

    private val _state = MutableStateFlow(ProjectsUiState())
    val state: StateFlow<ProjectsUiState> = _state.asStateFlow()

    init {
        // A saved sign-in's socket opens later; Projects loads then, as iOS
        // waits for the gateway before saying "No Projects".
        viewModelScope.launch {
            connection.reconnected.collect { reload() }
        }
        reload()
    }

    /** The profile the dashboard runs as. */
    val currentProfile: String
        get() = connection.savedCredentials()?.profile
            ?: credentialStore.load()?.profile
            ?: _state.value.currentProfile

    /** Read the projects list, its unread dots and the profiles a page can gather. */
    fun reload() {
        if (connection.state.value != SocketState.Open) {
            _state.update { it.copy(loading = true) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loading = true, loadFailed = false) }
            try {
                val projects = connection.projects()
                val profiles = runCatching { connection.profiles() }.getOrDefault(emptyList())
                _state.update {
                    it.copy(
                        projects = projects,
                        profiles = profiles.ifEmpty { listOf(currentProfile) },
                        currentProfile = currentProfile,
                        unread = ProjectAcrossProfiles.projectsWithUnread(projects),
                        loading = false,
                        loadFailed = false,
                    )
                }
            } catch (t: CancellationException) {
                throw t
            } catch (_: Throwable) {
                // A failed read keeps what the list showed; the page offers Try Again.
                _state.update { it.copy(loading = false, loadFailed = true) }
            }
        }
    }

    /** Pull-to-refresh. */
    fun refresh() = reload()

    /**
     * A project's page: the project's own profile first, then the same
     * folder's project in every other profile with chats there
     * (iOS `V2ProjectPage.reload`, AppState+ProjectProfiles.swift:138-195).
     */
    suspend fun loadPage(project: ProjectSummary): ProjectPageState {
        val owner = project.listedProfile ?: currentProfile
        val detail = try {
            connection.projectSessions(project.id, owner)
        } catch (t: CancellationException) {
            throw t
        } catch (_: Throwable) {
            null
        }
        val others = try {
            connection.profiles().filterNot { it.equals(owner, ignoreCase = true) }
        } catch (t: CancellationException) {
            throw t
        } catch (_: Throwable) {
            emptyList()
        }
        val parts = mutableListOf<ProjectProfileLanes>()
        if (detail != null) {
            parts += ProjectProfileLanes(owner, detail.lanes)
        }
        for (profile in others) {
            try {
                val match = ProjectAcrossProfiles.match(project, connection.projects(profile)) ?: continue
                val other = connection.projectSessions(match.id, profile) ?: continue
                if (other.lanes.isEmpty()) continue
                parts += ProjectProfileLanes(profile, other.lanes)
            } catch (t: CancellationException) {
                throw t
            } catch (_: Throwable) {
                // A profile that can't answer is left out; the others still show.
            }
        }
        return ProjectPageState(
            project = project.copy(title = detail?.title ?: project.title),
            parts = parts,
            loading = false,
            failed = detail == null && parts.none { it.sessionCount > 0 },
        )
    }

    /** Why a new project can't be made as it stands, or null (iOS `projectCreationProblem`). */
    fun creationProblem(name: String, folders: List<String>): String? =
        ProjectsManagement.creationProblem(name, folders, _state.value.projects)

    /** `projects.create`: the project goes to the profile in use (iOS `createProject`). */
    suspend fun createProject(name: String, folders: List<String>): ProjectCreateOutcome {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || folders.isEmpty()) return ProjectCreateOutcome.Failed(null)
        creationProblem(trimmed, folders)?.let { return ProjectCreateOutcome.Failed(it) }
        return try {
            val project = connection.createProject(trimmed, folders)
            if (project == null) {
                ProjectCreateOutcome.Failed("Hermes could not create this project.")
            } else {
                reload()
                ProjectCreateOutcome.Created(project)
            }
        } catch (t: CancellationException) {
            throw t
        } catch (t: Throwable) {
            ProjectCreateOutcome.Failed(t.message)
        }
    }

    /** Hermes' folders from [path], for the folder picker. */
    suspend fun folders(path: String): WorkspaceFolders = connection.workspaceFolders(path, currentProfile)

    /** A new folder in [folder], then its path (iOS `makeProjectFolder`). */
    suspend fun makeFolder(folder: String, name: String): String? =
        connection.makeFolder(folder, folder, name, currentProfile)
}
