package com.wmt.app.ui.navigation

import com.wmt.app.ui.components.countBadgeLabel
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.wmt.app.domain.model.NotificationTarget
import com.wmt.app.fcm.InAppMessage
import com.wmt.app.ui.timesheet.TimeCorrectionsScreen
import com.wmt.app.ui.approvals.ApprovalCoverScreen
import com.wmt.app.ui.approvals.SharedRequestsScreen
import com.wmt.app.ui.people.MyPeopleScreen
import com.wmt.app.ui.people.PersonScreen
import com.wmt.app.ui.notes.NoteScreen
import com.wmt.app.ui.notes.NotesScreen
import com.wmt.app.ui.approvals.ApprovalDetailScreen
import com.wmt.app.ui.approvals.ApprovalFormScreen
import com.wmt.app.ui.approvals.ApprovalTrailScreen
import com.wmt.app.ui.approvals.NewRequestProjectScreen
import com.wmt.app.ui.approvals.ApprovalsScreen
import com.wmt.app.ui.auth.LoginScreen
import com.wmt.app.ui.auth.ServerSetupScreen
import com.wmt.app.ui.dashboard.DashboardScreen
import com.wmt.app.ui.inbox.InboxScreen
import com.wmt.app.ui.messages.ChatScreen
import com.wmt.app.ui.messages.GroupInfoScreen
import com.wmt.app.ui.messages.MessagesScreen
import com.wmt.app.ui.messages.NewChatScreen
import com.wmt.app.ui.mytasks.MyTasksScreen
import com.wmt.app.ui.profile.ProfileScreen
import com.wmt.app.ui.projects.ProjectDetailScreen
import com.wmt.app.ui.projects.ProjectsScreen
import com.wmt.app.ui.search.SearchScreen
import com.wmt.app.ui.taskdetail.TaskDetailScreen
import com.wmt.app.ui.timesheet.TimesheetScreen
import com.wmt.app.ui.todos.TodosScreen
import kotlinx.coroutines.flow.Flow

/** Top-level switch between setup, login and the main app based on [RootViewModel] state. */
@Composable
fun WmtApp(
    intentDeepLinks: Flow<NotificationTarget>,
    viewModel: RootViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    when {
        state.booting -> SplashScreen()
        !state.hasServer -> ServerSetupScreen(onConnected = {})
        !state.isLoggedIn -> LoginScreen(onChangeServer = viewModel::changeServer)
        else -> MainScaffold(
            state = state,
            deepLinks = viewModel.deepLinks,
            intentDeepLinks = intentDeepLinks,
            inAppMessages = viewModel.inAppMessages,
            onDeepLinkConsumed = viewModel::onDeepLink,
        )
    }
}

@Composable
private fun SplashScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun MainScaffold(
    state: RootUiState,
    deepLinks: Flow<NotificationTarget>,
    intentDeepLinks: Flow<NotificationTarget>,
    inAppMessages: Flow<InAppMessage>,
    onDeepLinkConsumed: (NotificationTarget?) -> Unit,
) {
    val navController = rememberNavController()
    val snackbarHostState = androidx.compose.runtime.remember { SnackbarHostState() }

    // Read at call time rather than captured: the collectors below start once, while the
    // capability arrives with the user, after the first composition.
    val canUseApprovals by androidx.compose.runtime.rememberUpdatedState(state.canUseApprovals)

    // Where a notification tap lands, whichever half of the inbox it came from.
    //
    // Approvals are gated on the capability the server reports: a push can outrun a
    // right that has since been withdrawn, and the approval screens would only 403.
    // Those taps fall back to the Inbox, which still holds the message.
    val navigateToTarget: (NotificationTarget) -> Unit = { target ->
        fun openTab(route: String) = navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
        when (target) {
            is NotificationTarget.Task ->
                navController.navigate(MainRoutes.taskDetail(target.projectId, target.taskId))
            is NotificationTarget.Project ->
                navController.navigate(MainRoutes.projectDetail(target.projectId))
            is NotificationTarget.ApprovalRequest ->
                if (canUseApprovals) {
                    navController.navigate(
                        MainRoutes.approvalDetail(target.projectId, target.requestId),
                    )
                } else {
                    openTab(MainRoutes.INBOX)
                }
            NotificationTarget.ApprovalQueue ->
                openTab(if (canUseApprovals) MainRoutes.APPROVALS else MainRoutes.INBOX)
            // Chat taps open the conversation, never the Notifications inbox. On a cold
            // start chat may not be confirmed yet; the chat screen asks the server itself.
            is NotificationTarget.Conversation ->
                navController.navigate(MainRoutes.chat(target.conversationId)) { launchSingleTop = true }
        }
    }

    // Route notification taps (both in-app FCM events and launch intents) to their screens.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        intentDeepLinks.collect(onDeepLinkConsumed)
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        deepLinks.collect(navigateToTarget)
    }
    // Foreground FCM messages surface as an in-app snackbar with a "View" action.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        inAppMessages.collect { msg ->
            val result = snackbarHostState.showSnackbar(
                message = if (msg.body.isBlank()) msg.title else "${msg.title}: ${msg.body}",
                actionLabel = if (msg.target != null) "View" else null,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                onDeepLinkConsumed(msg.target)
            }
        }
    }

    // Chat switched off (revoked, or the server said no on the last foreground): leave
    // any chat screen rather than sit on one whose every call would 403. Only on the
    // change from on to off: at a cold start it is off until the server answers, and a
    // notification tap may already have opened a conversation.
    var imWasEnabled by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(state.imEnabled) {
        val switchedOff = imWasEnabled && !state.imEnabled
        imWasEnabled = state.imEnabled
        if (switchedOff) {
            val route = navController.currentDestination?.route.orEmpty()
            if (route.startsWith(MainRoutes.MESSAGES)) {
                navController.navigate(MainRoutes.DASHBOARD) {
                    popUpTo(navController.graph.findStartDestination().id) { inclusive = false }
                    launchSingleTop = true
                }
            }
        }
    }

    Scaffold(
        // Each destination supplies its own TopAppBar, which applies the status-bar
        // inset itself. Zero the outer content insets so the top inset isn't added
        // twice (which left a gap above every screen's app bar).
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { WmtBottomBar(navController, state) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        MainNavHost(
            navController = navController,
            state = state,
            onNotificationTarget = navigateToTarget,
            modifier = Modifier.padding(padding),
        )
    }
}

@Composable
private fun WmtBottomBar(navController: NavHostController, state: RootUiState) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    Column {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
        ) {
            // Approvals and Messages appear only for people the server says may use
            // them, so nobody gets a tab that would only 403 on tap.
            val tabs = BottomTab.entries.filter {
                (it != BottomTab.APPROVALS || state.canUseApprovals) &&
                    (it != BottomTab.MESSAGES || state.imEnabled)
            }
            val tabRoutes = tabs.map { it.route }.toSet()
            // Icons only: each screen names itself in its top bar. Every icon keeps its
            // content description for screen readers.
            tabs.forEach { tab ->
                val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                NavigationBarItem(
                    selected = selected,
                    onClick = {
                        val backStack = navController.currentBackStack.value.map { it.destination.route }
                        when (val click = tabClick(backStack, tabRoutes, tab.route)) {
                            TabClick.BackToRoot -> navController.popBackStack(tab.route, inclusive = false)
                            is TabClick.SwitchTo -> {
                                if (click.dropProfileFirst) {
                                    navController.popBackStack(MainRoutes.PROFILE, inclusive = true)
                                }
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        }
                    },
                    icon = {
                        val icon = if (selected) tab.selectedIcon else tab.icon
                        val badgeCount = when (tab) {
                            BottomTab.INBOX -> state.unreadCount
                            // Both halves ask something of the person: a decision to
                            // make, or a request of theirs that came back.
                            BottomTab.APPROVALS -> state.approvalCounts.total
                            BottomTab.MESSAGES -> state.imUnread
                            else -> 0
                        }
                        if (badgeCount > 0) {
                            BadgedBox(badge = { Badge { Text(countBadgeLabel(badgeCount)) } }) {
                                Icon(icon, contentDescription = tab.label)
                            }
                        } else {
                            Icon(icon, contentDescription = tab.label)
                        }
                    },
                    label = null,
                    alwaysShowLabel = false,
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

@Composable
private fun MainNavHost(
    navController: NavHostController,
    state: RootUiState,
    onNotificationTarget: (NotificationTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Profile left the navigation bar when Approvals took the fifth slot, so it is
    // pushed from the top-bar avatar like any other detail screen.
    val openProfile: () -> Unit = { navController.navigate(MainRoutes.PROFILE) }

    NavHost(
        navController = navController,
        startDestination = MainRoutes.DASHBOARD,
        modifier = modifier,
        enterTransition = {
            slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(250)) + fadeIn(tween(250))
        },
        exitTransition = {
            slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(250)) + fadeOut(tween(250))
        },
        popEnterTransition = {
            slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(250)) + fadeIn(tween(250))
        },
        popExitTransition = {
            slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(250)) + fadeOut(tween(250))
        },
    ) {
        composable(MainRoutes.DASHBOARD) {
            fun openTab(route: String) = navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
            DashboardScreen(
                onTaskClick = { p, t -> navController.navigate(MainRoutes.taskDetail(p, t)) },
                onProjectClick = { navController.navigate(MainRoutes.projectDetail(it)) },
                onOpenMyTasks = { openTab(MainRoutes.MY_TASKS) },
                onOpenProjects = { openTab(MainRoutes.PROJECTS) },
                onOpenInbox = { openTab(MainRoutes.INBOX) },
                onOpenProfile = openProfile,
                onOpenSearch = { navController.navigate(MainRoutes.SEARCH) },
                onOpenTodos = { navController.navigate(MainRoutes.TODOS) },
                unreadCount = state.unreadCount,
                currentUser = state.currentUser,
            )
        }
        composable(MainRoutes.SEARCH) {
            SearchScreen(
                onBack = { navController.popBackStack() },
                onProjectClick = { navController.navigate(MainRoutes.projectDetail(it)) },
                onTaskClick = { p, t -> navController.navigate(MainRoutes.taskDetail(p, t)) },
            )
        }
        composable(MainRoutes.TODOS) {
            TodosScreen(onBack = { navController.popBackStack() })
        }
        composable(MainRoutes.MY_TASKS) {
            MyTasksScreen(
                onTaskClick = { p, t -> navController.navigate(MainRoutes.taskDetail(p, t)) },
                currentUser = state.currentUser,
                onOpenProfile = openProfile,
            )
        }
        composable(MainRoutes.PROJECTS) {
            ProjectsScreen(
                onProjectClick = { navController.navigate(MainRoutes.projectDetail(it)) },
                currentUser = state.currentUser,
                onOpenProfile = openProfile,
            )
        }
        composable(MainRoutes.INBOX) {
            InboxScreen(
                currentUser = state.currentUser,
                onOpenProfile = openProfile,
                onNotificationClick = { target -> target?.let(onNotificationTarget) },
            )
        }
        composable(MainRoutes.MESSAGES) {
            MessagesScreen(
                currentUser = state.currentUser,
                onOpenProfile = openProfile,
                onOpenConversation = { navController.navigate(MainRoutes.chat(it)) },
                onNewChat = { navController.navigate(MainRoutes.NEW_CHAT) },
            )
        }
        composable(MainRoutes.NEW_CHAT) {
            NewChatScreen(
                onBack = { navController.popBackStack() },
                // The picker is done once the conversation exists; Back from the chat
                // returns to the list, not to the picker.
                onOpenConversation = { id ->
                    navController.navigate(MainRoutes.chat(id)) {
                        popUpTo(MainRoutes.NEW_CHAT) { inclusive = true }
                    }
                },
            )
        }
        composable(
            route = MainRoutes.CHAT,
            arguments = listOf(navArgument("conversationId") { type = NavType.LongType }),
        ) {
            ChatScreen(
                onBack = { navController.popBackStack() },
                onOpenGroupInfo = { id -> navController.navigate(MainRoutes.groupInfo(id)) },
            )
        }
        composable(
            route = MainRoutes.GROUP_INFO,
            arguments = listOf(navArgument("conversationId") { type = NavType.LongType }),
        ) {
            GroupInfoScreen(
                onBack = { navController.popBackStack() },
                // Out of the group: back to the list, past the chat that no longer exists.
                onLeft = {
                    if (!navController.popBackStack(MainRoutes.MESSAGES, inclusive = false)) {
                        navController.navigate(MainRoutes.MESSAGES) { launchSingleTop = true }
                    }
                },
            )
        }
        composable(MainRoutes.APPROVALS) {
            ApprovalsScreen(
                currentUser = state.currentUser,
                onOpenProfile = openProfile,
                onRequestClick = { projectId, requestId ->
                    navController.navigate(MainRoutes.approvalDetail(projectId, requestId))
                },
                onNewRequest = { navController.navigate(MainRoutes.APPROVAL_NEW) },
                onOpenTrail = { navController.navigate(MainRoutes.APPROVAL_TRAIL) },
                onOpenShared = { navController.navigate(MainRoutes.SHARED_REQUESTS) },
            )
        }
        composable(
            route = MainRoutes.APPROVAL_DETAIL,
            arguments = listOf(
                navArgument("projectId") { type = NavType.IntType },
                navArgument("requestId") { type = NavType.IntType },
            ),
        ) {
            ApprovalDetailScreen(
                onBack = { navController.popBackStack() },
                onEdit = { projectId, requestId ->
                    navController.navigate(MainRoutes.approvalForm(projectId, requestId))
                },
            )
        }
        composable(
            route = MainRoutes.TIMESHEET,
            arguments = listOf(navArgument("taskId") { type = NavType.IntType }),
        ) {
            TimesheetScreen(onBack = { navController.popBackStack() })
        }
        composable(MainRoutes.APPROVAL_TRAIL) {
            ApprovalTrailScreen(
                onBack = { navController.popBackStack() },
                onEntryClick = { projectId, requestId ->
                    navController.navigate(MainRoutes.approvalDetail(projectId, requestId))
                },
            )
        }
        composable(MainRoutes.APPROVAL_NEW) {
            NewRequestProjectScreen(
                onBack = { navController.popBackStack() },
                onProjectChosen = { projectId ->
                    navController.navigate(MainRoutes.approvalForm(projectId))
                },
            )
        }
        composable(
            route = MainRoutes.APPROVAL_FORM,
            arguments = listOf(
                navArgument("projectId") { type = NavType.IntType },
                navArgument("requestId") {
                    type = NavType.IntType
                    defaultValue = 0
                },
            ),
        ) {
            ApprovalFormScreen(
                onBack = { navController.popBackStack() },
                // Back past the picker too, so submitting does not land on it again.
                onSaved = {
                    navController.popBackStack(MainRoutes.APPROVALS, inclusive = false)
                },
            )
        }
        composable(MainRoutes.PROFILE) {
            ProfileScreen(
                onChangeServer = {},
                onLoggedOut = {},
                onBack = { navController.popBackStack() },
                onOpenSharedRequests = { navController.navigate(MainRoutes.SHARED_REQUESTS) },
                onOpenTimeCorrections = { navController.navigate(MainRoutes.TIME_CORRECTIONS) },
                onOpenApprovalCover = { navController.navigate(MainRoutes.APPROVAL_COVER) },
                onOpenMyPeople = { navController.navigate(MainRoutes.MY_PEOPLE) },
                onOpenNotes = { navController.navigate(MainRoutes.NOTES) },
            )
        }
        composable(MainRoutes.NOTES) {
            NotesScreen(
                onBack = { navController.popBackStack() },
                onOpenNote = { id -> navController.navigate(MainRoutes.note(id)) },
            )
        }
        composable(
            route = MainRoutes.NOTE,
            arguments = listOf(navArgument("noteId") { type = NavType.IntType }),
        ) {
            NoteScreen(onBack = { navController.popBackStack() })
        }
        composable(MainRoutes.MY_PEOPLE) {
            MyPeopleScreen(
                onBack = { navController.popBackStack() },
                onOpenTask = { projectId, taskId -> navController.navigate(MainRoutes.taskDetail(projectId, taskId)) },
                onOpenPerson = { userId -> navController.navigate(MainRoutes.person(userId)) },
            )
        }
        composable(
            route = MainRoutes.PERSON,
            arguments = listOf(navArgument("userId") { type = NavType.IntType }),
        ) {
            PersonScreen(
                onBack = { navController.popBackStack() },
                onOpenTask = { projectId, taskId -> navController.navigate(MainRoutes.taskDetail(projectId, taskId)) },
            )
        }
        composable(MainRoutes.SHARED_REQUESTS) {
            SharedRequestsScreen(
                onBack = { navController.popBackStack() },
                onOpenRequest = { projectId, requestId ->
                    navController.navigate(MainRoutes.approvalDetail(projectId, requestId))
                },
            )
        }
        composable(MainRoutes.TIME_CORRECTIONS) {
            TimeCorrectionsScreen(
                onBack = { navController.popBackStack() },
                onOpenTask = { projectId, taskId -> navController.navigate(MainRoutes.taskDetail(projectId, taskId)) },
            )
        }
        composable(MainRoutes.APPROVAL_COVER) {
            ApprovalCoverScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = MainRoutes.PROJECT_DETAIL,
            arguments = listOf(navArgument("projectId") { type = NavType.IntType }),
        ) {
            ProjectDetailScreen(
                onBack = { navController.popBackStack() },
                onTaskClick = { p, t -> navController.navigate(MainRoutes.taskDetail(p, t)) },
            )
        }
        composable(
            route = MainRoutes.TASK_DETAIL,
            arguments = listOf(
                navArgument("projectId") { type = NavType.IntType },
                navArgument("taskId") { type = NavType.IntType },
            ),
        ) {
            TaskDetailScreen(
                onBack = { navController.popBackStack() },
                onOpenTask = { p, t -> navController.navigate(MainRoutes.taskDetail(p, t)) },
                onOpenTimesheet = { taskId -> navController.navigate(MainRoutes.timesheet(taskId)) },
            )
        }
    }
}
