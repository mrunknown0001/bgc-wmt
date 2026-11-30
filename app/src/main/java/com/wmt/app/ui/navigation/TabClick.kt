package com.wmt.app.ui.navigation

/** What tapping a bottom tab does. */
sealed interface TabClick {
    /** The tab the person is already in: back to its first screen. */
    data object BackToRoot : TabClick

    /**
     * Another tab. [dropProfileFirst]: Profile (opened from the avatar) is on top of the
     * current tab, and is closed first, so it is not saved as part of that tab and
     * reopened the next time the tab is chosen.
     */
    data class SwitchTo(val dropProfileFirst: Boolean) : TabClick
}

/**
 * Decides a tab tap from the routes on the back stack, oldest first.
 *
 * Profile is pushed onto whichever tab was showing. Navigating with the usual
 * save/restore state would save it into that tab and bring it straight back, so tapping
 * the tab you were in would reopen Profile instead of the tab.
 */
fun tabClick(backStack: List<String?>, tabRoutes: Set<String>, tapped: String): TabClick {
    val currentTabIndex = backStack.indexOfLast { it in tabRoutes }
    val currentTab = backStack.getOrNull(currentTabIndex)
    if (currentTab == tapped) return TabClick.BackToRoot
    val aboveTab = if (currentTabIndex >= 0) backStack.drop(currentTabIndex + 1) else backStack
    return TabClick.SwitchTo(dropProfileFirst = MainRoutes.PROFILE in aboveTab)
}
