package com.wmt.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tapping a bottom tab always lands on that tab, never on Profile left over from before. */
class TabClickTest {

    private val tabs = setOf(
        MainRoutes.DASHBOARD, MainRoutes.MY_TASKS, MainRoutes.PROJECTS,
        MainRoutes.MESSAGES, MainRoutes.INBOX, MainRoutes.APPROVALS,
    )

    @Test
    fun `the tab Profile was opened from goes back to that tab, not to Profile`() {
        // Home -> avatar -> Profile, then tap Home.
        assertEquals(
            TabClick.BackToRoot,
            tabClick(listOf(MainRoutes.DASHBOARD, MainRoutes.PROFILE), tabs, MainRoutes.DASHBOARD),
        )
        // Projects -> avatar -> Profile -> Notes, then tap Projects.
        assertEquals(
            TabClick.BackToRoot,
            tabClick(
                listOf(MainRoutes.DASHBOARD, MainRoutes.PROJECTS, MainRoutes.PROFILE, MainRoutes.NOTES),
                tabs,
                MainRoutes.PROJECTS,
            ),
        )
    }

    @Test
    fun `another tab closes Profile first so it is not restored later`() {
        assertEquals(
            TabClick.SwitchTo(dropProfileFirst = true),
            tabClick(listOf(MainRoutes.DASHBOARD, MainRoutes.PROJECTS, MainRoutes.PROFILE), tabs, MainRoutes.INBOX),
        )
    }

    @Test
    fun `switching tabs without Profile open keeps each tab's own screens`() {
        assertEquals(
            TabClick.SwitchTo(dropProfileFirst = false),
            tabClick(listOf(MainRoutes.DASHBOARD, MainRoutes.PROJECTS, MainRoutes.PROJECT_DETAIL), tabs, MainRoutes.INBOX),
        )
    }

    @Test
    fun `tapping the tab you are on returns to its first screen`() {
        assertEquals(
            TabClick.BackToRoot,
            tabClick(listOf(MainRoutes.DASHBOARD, MainRoutes.PROJECTS, MainRoutes.PROJECT_DETAIL), tabs, MainRoutes.PROJECTS),
        )
    }
}
