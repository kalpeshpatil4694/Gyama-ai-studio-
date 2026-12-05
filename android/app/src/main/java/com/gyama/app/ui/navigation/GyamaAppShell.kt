package com.gyama.app.ui.navigation

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.gyama.app.core.localization.AppStrings
import com.gyama.app.ui.screens.AgentMonitorScreen
import com.gyama.app.ui.screens.AiAssistantScreen
import com.gyama.app.ui.screens.AiProvidersScreen
import com.gyama.app.ui.screens.FilesDeliverablesScreen
import com.gyama.app.ui.screens.FounderDashboardScreen
import com.gyama.app.ui.screens.FreeResourcesScreen
import com.gyama.app.ui.screens.NewProjectScreen
import com.gyama.app.ui.screens.NotificationsScreen
import com.gyama.app.ui.screens.OperationalKnowledgeScreen
import com.gyama.app.ui.screens.ProjectDetailsScreen
import com.gyama.app.ui.screens.ProjectsScreen
import com.gyama.app.ui.screens.QuotaMonitorScreen
import com.gyama.app.ui.screens.SettingsScreen
import com.gyama.app.ui.screens.SplashScreen
import com.gyama.app.ui.viewmodel.AiProviderViewModel
import com.gyama.app.ui.viewmodel.GyamaViewModel
import kotlinx.coroutines.launch

object GyamaRoutes {
    const val SPLASH = "splash"
    const val DASHBOARD = "dashboard"
    const val NEW_PROJECT = "new_project"
    const val ASSISTANT = "assistant"
    const val PROJECTS = "projects"
    const val PROJECT_DETAILS = "project_details/{projectId}"
    const val AGENTS = "agents"
    const val RESOURCES = "resources"
    const val QUOTA = "quota"
    const val FILES = "files"
    const val NOTIFICATIONS = "notifications"
    const val SETTINGS = "settings"
    const val AI_PROVIDERS = "ai_providers"
    const val KNOWLEDGE = "knowledge"

    fun projectDetails(id: Long) = "project_details/$id"
}

private data class DrawerNavItem(
    val route: String,
    val labelKey: String,
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GyamaAppShell(
    viewModel: GyamaViewModel,
    aiViewModel: AiProviderViewModel
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val aiState by aiViewModel.uiState.collectAsStateWithLifecycle()
    val lang = state.settings.language
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: GyamaRoutes.SPLASH
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val drawerItems = listOf(
        DrawerNavItem(GyamaRoutes.DASHBOARD, "nav_dashboard", Icons.Default.Dashboard),
        DrawerNavItem(GyamaRoutes.PROJECTS, "nav_projects", Icons.Default.Folder),
        DrawerNavItem(GyamaRoutes.NEW_PROJECT, "nav_new_project", Icons.Default.AddCircle),
        DrawerNavItem(GyamaRoutes.ASSISTANT, "nav_assistant", Icons.Default.SmartToy),
        DrawerNavItem(GyamaRoutes.AI_PROVIDERS, "nav_ai_providers", Icons.Default.Hub),
        DrawerNavItem(GyamaRoutes.KNOWLEDGE, "nav_knowledge", Icons.Default.Lightbulb),
        DrawerNavItem(GyamaRoutes.AGENTS, "nav_agents", Icons.Default.Memory),
        DrawerNavItem(GyamaRoutes.RESOURCES, "nav_resources", Icons.Default.Verified),
        DrawerNavItem(GyamaRoutes.QUOTA, "nav_quota", Icons.Default.Speed),
        DrawerNavItem(GyamaRoutes.FILES, "nav_files", Icons.Default.Description),
        DrawerNavItem(GyamaRoutes.NOTIFICATIONS, "nav_notifications", Icons.Default.Notifications),
        DrawerNavItem(GyamaRoutes.SETTINGS, "nav_settings", Icons.Default.Settings)
    )

    val bottomItems = listOf(
        DrawerNavItem(GyamaRoutes.DASHBOARD, "nav_dashboard", Icons.Default.Dashboard),
        DrawerNavItem(GyamaRoutes.PROJECTS, "nav_projects", Icons.Default.Folder),
        DrawerNavItem(GyamaRoutes.ASSISTANT, "nav_assistant", Icons.Default.SmartToy),
        DrawerNavItem(GyamaRoutes.FILES, "nav_files", Icons.Default.Description),
        DrawerNavItem(GyamaRoutes.SETTINGS, "nav_settings", Icons.Default.Settings)
    )

    fun navigateTop(route: String) {
        navController.navigate(route) {
            popUpTo(GyamaRoutes.DASHBOARD) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val showChrome = currentRoute != GyamaRoutes.SPLASH
    val isDetailScreen = currentRoute.startsWith("project_details")

    val screenTitle = when {
        currentRoute == GyamaRoutes.DASHBOARD -> AppStrings.get(lang, "nav_dashboard")
        currentRoute == GyamaRoutes.NEW_PROJECT -> AppStrings.get(lang, "nav_new_project")
        currentRoute == GyamaRoutes.ASSISTANT -> AppStrings.get(lang, "nav_assistant")
        currentRoute == GyamaRoutes.PROJECTS -> AppStrings.get(lang, "nav_projects")
        isDetailScreen -> AppStrings.get(lang, "nav_project_details")
        currentRoute == GyamaRoutes.AI_PROVIDERS -> AppStrings.get(lang, "nav_ai_providers")
        currentRoute == GyamaRoutes.KNOWLEDGE -> AppStrings.get(lang, "nav_knowledge")
        currentRoute == GyamaRoutes.AGENTS -> AppStrings.get(lang, "nav_agents")
        currentRoute == GyamaRoutes.RESOURCES -> AppStrings.get(lang, "nav_resources")
        currentRoute == GyamaRoutes.QUOTA -> AppStrings.get(lang, "nav_quota")
        currentRoute == GyamaRoutes.FILES -> AppStrings.get(lang, "nav_files")
        currentRoute == GyamaRoutes.NOTIFICATIONS -> AppStrings.get(lang, "nav_notifications")
        currentRoute == GyamaRoutes.SETTINGS -> AppStrings.get(lang, "nav_settings")
        else -> AppStrings.get(lang, "app_name")
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = showChrome,
        drawerContent = {
            ModalDrawerSheet {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "GYAMA",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
                Text(
                    text = AppStrings.get(lang, "founder_label"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                drawerItems.forEach { item ->
                    NavigationDrawerItem(
                        label = { Text(AppStrings.get(lang, item.labelKey)) },
                        icon = { Icon(item.icon, contentDescription = null) },
                        selected = currentRoute == item.route,
                        onClick = {
                            scope.launch { drawerState.close() }
                            navigateTop(item.route)
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                if (showChrome) {
                    TopAppBar(
                        title = {
                            Text(
                                text = screenTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        navigationIcon = {
                            if (isDetailScreen) {
                                IconButton(onClick = { navController.popBackStack() }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                                }
                            } else {
                                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                    Icon(Icons.Default.Menu, contentDescription = null)
                                }
                            }
                        },
                        actions = {
                            IconButton(onClick = { navigateTop(GyamaRoutes.NOTIFICATIONS) }) {
                                Icon(Icons.Default.Notifications, contentDescription = AppStrings.get(lang, "nav_notifications"))
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (showChrome && !isDetailScreen) {
                    NavigationBar {
                        bottomItems.forEach { item ->
                            NavigationBarItem(
                                selected = currentRoute == item.route,
                                onClick = { navigateTop(item.route) },
                                icon = { Icon(item.icon, contentDescription = null) },
                                label = {
                                    Text(
                                        text = AppStrings.get(lang, item.labelKey),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = GyamaRoutes.SPLASH,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(GyamaRoutes.SPLASH) {
                    SplashScreen(
                        language = lang,
                        onContinue = {
                            navController.navigate(GyamaRoutes.DASHBOARD) {
                                popUpTo(GyamaRoutes.SPLASH) { inclusive = true }
                            }
                        }
                    )
                }
                composable(GyamaRoutes.DASHBOARD) {
                    FounderDashboardScreen(
                        state = state,
                        aiState = aiState,
                        onNewProject = { navigateTop(GyamaRoutes.NEW_PROJECT) },
                        onOpenProjects = { navigateTop(GyamaRoutes.PROJECTS) },
                        onOpenProjectDetail = { id -> navController.navigate(GyamaRoutes.projectDetails(id)) },
                        onOpenAssistant = { navigateTop(GyamaRoutes.ASSISTANT) },
                        onOpenFiles = { navigateTop(GyamaRoutes.FILES) },
                        onOpenAgents = { navigateTop(GyamaRoutes.AGENTS) },
                        onOpenAiProviders = { navigateTop(GyamaRoutes.AI_PROVIDERS) },
                        onReportFileError = { errKey -> viewModel.reportFileActionError(errKey) }
                    )
                }
                composable(GyamaRoutes.NEW_PROJECT) {
                    NewProjectScreen(
                        state = state,
                        viewModel = viewModel,
                        onProjectCreated = { id ->
                            navController.navigate(GyamaRoutes.projectDetails(id)) {
                                popUpTo(GyamaRoutes.DASHBOARD)
                            }
                        }
                    )
                }
                composable(GyamaRoutes.ASSISTANT) {
                    AiAssistantScreen(
                        state = state,
                        viewModel = viewModel,
                        aiState = aiState,
                        aiViewModel = aiViewModel,
                        onOpenAiProviders = { navigateTop(GyamaRoutes.AI_PROVIDERS) }
                    )
                }
                composable(GyamaRoutes.PROJECTS) {
                    ProjectsScreen(
                        state = state,
                        viewModel = viewModel,
                        onNewProject = { navigateTop(GyamaRoutes.NEW_PROJECT) },
                        onOpenProject = { id -> navController.navigate(GyamaRoutes.projectDetails(id)) }
                    )
                }
                composable(
                    route = GyamaRoutes.PROJECT_DETAILS,
                    arguments = listOf(navArgument("projectId") { type = NavType.LongType })
                ) { entry ->
                    val projectId = entry.arguments?.getLong("projectId") ?: -1L
                    ProjectDetailsScreen(
                        projectId = projectId,
                        state = state,
                        viewModel = viewModel,
                        aiState = aiState,
                        onDeleted = { navController.popBackStack() }
                    )
                }
                composable(GyamaRoutes.AI_PROVIDERS) {
                    AiProvidersScreen(
                        lang = lang,
                        aiState = aiState,
                        aiViewModel = aiViewModel
                    )
                }
                composable(GyamaRoutes.KNOWLEDGE) {
                    OperationalKnowledgeScreen(
                        lang = lang,
                        aiState = aiState,
                        aiViewModel = aiViewModel
                    )
                }
                composable(GyamaRoutes.AGENTS) {
                    AgentMonitorScreen(
                        state = state,
                        aiState = aiState,
                        viewModel = viewModel,
                        onOpenProjectDetail = { id -> navController.navigate(GyamaRoutes.projectDetails(id)) }
                    )
                }
                composable(GyamaRoutes.RESOURCES) {
                    FreeResourcesScreen(
                        state = state,
                        aiState = aiState,
                        viewModel = viewModel,
                        onOpenAiProviders = { navigateTop(GyamaRoutes.AI_PROVIDERS) }
                    )
                }
                composable(GyamaRoutes.QUOTA) {
                    QuotaMonitorScreen(
                        state = state,
                        aiState = aiState,
                        onOpenAiProviders = { navigateTop(GyamaRoutes.AI_PROVIDERS) }
                    )
                }
                composable(GyamaRoutes.FILES) { FilesDeliverablesScreen(state = state, viewModel = viewModel) }
                composable(GyamaRoutes.NOTIFICATIONS) { NotificationsScreen(state = state, viewModel = viewModel) }
                composable(GyamaRoutes.SETTINGS) {
                    SettingsScreen(
                        state = state,
                        viewModel = viewModel,
                        aiState = aiState,
                        onOpenAiProviders = { navigateTop(GyamaRoutes.AI_PROVIDERS) },
                        onOpenKnowledge = { navigateTop(GyamaRoutes.KNOWLEDGE) }
                    )
                }
            }
        }
    }
}
