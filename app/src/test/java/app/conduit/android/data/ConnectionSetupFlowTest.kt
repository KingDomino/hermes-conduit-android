package app.conduit.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionSetupFlowTest {
    @Test
    fun `starts on the dashboard question`() {
        val f = SetupFlow()
        assertEquals(SetupStep.DASHBOARD, f.step)
        assertEquals(1, f.progressStep)
        assertFalse(f.canGoBack)
        assertNull(f.prompt)
    }

    @Test
    fun `yes moves on, no and unknown stay with guidance until confirmed`() {
        assertEquals(SetupStep.ACCESS_METHOD, SetupFlow().answerDashboard(SetupAnswer.YES).step)
        val no = SetupFlow().answerDashboard(SetupAnswer.NO)
        assertEquals(SetupStep.DASHBOARD, no.step)
        assertEquals(SetupPrompt.DASHBOARD_NOT_RUNNING, no.prompt)
        val unknown = SetupFlow().answerDashboard(SetupAnswer.UNKNOWN)
        assertEquals(SetupPrompt.DASHBOARD_UNKNOWN, unknown.prompt)
        val ready = no.confirmDashboardReady()
        assertEquals(SetupStep.ACCESS_METHOD, ready.step)
        assertEquals(SetupAnswer.NO, ready.dashboardAnswer)
        assertEquals(2, ready.progressStep)
    }

    @Test
    fun `each access method opens its branch and its prompt`() {
        val at = SetupFlow().answerDashboard(SetupAnswer.YES)
        assertEquals(SetupStep.LAN, at.selectMethod(AccessMethod.LAN).step)
        assertEquals(SetupPrompt.LAN_DETAILS, at.selectMethod(AccessMethod.LAN).prompt)
        assertEquals(SetupPrompt.TAILSCALE_SERVE, at.selectMethod(AccessMethod.TAILSCALE).prompt)
        assertEquals(SetupStep.CLOUDFLARE, at.selectMethod(AccessMethod.CLOUDFLARE).step)
        assertEquals(SetupPrompt.CLOUDFLARE_TUNNEL, at.selectMethod(AccessMethod.CLOUDFLARE).prompt)
        assertEquals(SetupPrompt.REVERSE_PROXY_DETAILS, at.selectMethod(AccessMethod.REVERSE_PROXY).prompt)
    }

    @Test
    fun `details ready only works on a branch, and back unwinds`() {
        assertEquals(SetupStep.DASHBOARD, SetupFlow().confirmDetailsReady().step)
        val branch = SetupFlow().answerDashboard(SetupAnswer.YES).selectMethod(AccessMethod.TAILSCALE)
        val done = branch.confirmDetailsReady()
        assertEquals(SetupStep.DONE, done.step)
        assertTrue(done.canGoBack)
        assertEquals(SetupStep.TAILSCALE, done.back().step)
        assertEquals(SetupStep.DASHBOARD, done.back().back().back().step)
        assertEquals(SetupStep.DASHBOARD, done.back().back().back().back().step)
    }

    @Test
    fun `prompts keep authentication on and never ask to open a port`() {
        for (p in SetupPrompt.entries) {
            assertTrue(p.name, p.text.contains("authentication", ignoreCase = true))
            assertFalse(p.name, p.text.contains("public IP", ignoreCase = true))
            assertFalse(p.name, p.text.contains("open port", ignoreCase = true))
        }
        assertTrue(SetupPrompt.DASHBOARD_NOT_RUNNING.text.contains("Do not disable authentication"))
    }
}
