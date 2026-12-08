package app.conduit.android.data

import app.conduit.android.proto.ProjectSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plan 2 task 2.7 slice B: the New Project sheet's clash rules (iOS `projectCreationProblem`). */
class ProjectsManagementTest {

    private fun project(id: String, title: String, path: String? = null, home: Boolean = false, auto: Boolean = false) =
        ProjectSummary(id = id, title = title, primaryPath = path, isHome = home, isAuto = auto)

    private val existing = listOf(
        project("__no_project__", "Home", home = true),
        project("p_1", "Skunkworks", "/src/skunk"),
        project("p_2", "Lib", "/src/lib"),
    )

    @Test
    fun `a second project of the same name clashes, case-insensitively`() {
        assertEquals(
            "There’s already a project named Skunkworks.",
            ProjectsManagement.creationProblem("  skunkWORKS ", emptyList(), existing),
        )
    }

    @Test
    fun `a folder another project owns clashes`() {
        assertEquals(
            "/src/lib/ is already the folder of Lib.",
            ProjectsManagement.creationProblem("New", listOf("/src/lib/"), existing),
        )
    }

    @Test
    fun `home and discovered repos never clash`() {
        val found = project("/tmp/repo", "Skunkworks", "/src/skunk", auto = true)
        assertNull(ProjectsManagement.creationProblem("Skunkworks", listOf("/src/skunk"), listOf(found)))
        assertTrue(ProjectsManagement.isEditable(project("p_3", "Mine")))
        assertTrue(!ProjectsManagement.isEditable(found))
        assertTrue(!ProjectsManagement.isEditable(project("__no_project__", "Home", home = true)))
    }

    @Test
    fun `a fresh name and folder are fine`() {
        assertNull(ProjectsManagement.creationProblem("New", listOf("/src/new"), existing))
    }
}
