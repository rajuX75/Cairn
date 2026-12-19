package com.example

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.cairn.core.ui.components.CairnLiquidGlassBarClearance
import com.cairn.core.ui.components.LiquidGlassBottomBar
import com.cairn.core.ui.components.LiquidGlassNavigationRail
import com.cairn.core.ui.components.LiquidGlassTabItem
import com.cairn.core.ui.components.LocalCairnBottomBarPadding
import com.cairn.feature.chat.ChatRoute
import com.cairn.feature.chat.ChatSettingsRoute
import com.cairn.feature.chat.ChatsRoute
import com.cairn.feature.chat.ModelLoadingRoute
import com.cairn.feature.downloads.DownloadsRoute
import com.cairn.feature.explore.ExploreRoute
import com.cairn.feature.home.HomeRoute
import com.cairn.feature.home.InferenceSpikeOverview
import com.cairn.feature.library.LibraryRoute
import com.cairn.feature.library.ModelSettingsRoute
import com.cairn.feature.library.StorageRoute
import com.cairn.feature.modeldetails.ModelDetailsRoute
import com.cairn.feature.onboarding.DeviceAnalysisRoute
import com.cairn.feature.onboarding.OnboardingScreen
import com.cairn.feature.onboarding.SplashScreen
import com.cairn.feature.settings.AboutScreen
import com.cairn.feature.settings.DiagnosticsRoute
import com.cairn.feature.settings.SettingsRoute
import kotlinx.serialization.Serializable

@Serializable
data object SplashDestination

@Serializable
data object OnboardingDestination

@Serializable
data class DeviceAnalysisDestination(val isOnboarding: Boolean)

@Serializable
data object HomeDestination

@Serializable
data object ExploreDestination

@Serializable
data class ModelDetailsDestination(val repoId: String)

@Serializable
data object LibraryDestination

@Serializable
data object DownloadsDestination

@Serializable
data object StorageDestination

@Serializable
data object ChatsDestination

@Serializable
data class ChatDestination(val conversationId: String? = null, val modelId: String? = null)

@Serializable
data class ChatSettingsDestination(val conversationId: String)

@Serializable
data class ModelLoadingDestination(val installedModelId: String)

@Serializable
data class ModelSettingsDestination(val installedModelId: String)

@Serializable
data object SettingsDestination

@Serializable
data object DiagnosticsDestination

@Serializable
data object AboutDestination

private data class TopLevelDestination(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val topLevelDestinations = listOf(
    TopLevelDestination(
        route = HomeDestination,
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_home",
    ),
    TopLevelDestination(
        route = ExploreDestination,
        labelRes = R.string.nav_explore,
        selectedIcon = Icons.Filled.Explore,
        unselectedIcon = Icons.Outlined.Explore,
        testTag = "nav_explore",
    ),
    TopLevelDestination(
        route = LibraryDestination,
        labelRes = R.string.nav_library,
        selectedIcon = Icons.Filled.Inventory2,
        unselectedIcon = Icons.Outlined.Inventory2,
        testTag = "nav_library",
    ),
    TopLevelDestination(
        route = ChatsDestination,
        labelRes = R.string.nav_chats,
        selectedIcon = Icons.Filled.Forum,
        unselectedIcon = Icons.Outlined.Forum,
        testTag = "nav_chats",
    ),
)

@Composable
fun CairnAppRoot(uiState: MainAppUiState, navController: NavHostController = rememberNavController()) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val isTopLevel = currentDestination?.let { dest ->
        dest.hasRoute<HomeDestination>() ||
            dest.hasRoute<ExploreDestination>() ||
            dest.hasRoute<LibraryDestination>() ||
            dest.hasRoute<ChatsDestination>()
    } ?: false

    val navigateToTopLevel: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(HomeDestination) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val tabItems = topLevelDestinations.map { item ->
        LiquidGlassTabItem(
            label = stringResource(item.labelRes),
            selectedIcon = item.selectedIcon,
            unselectedIcon = item.unselectedIcon,
            testTag = item.testTag,
        )
    }
    val selectedTopLevelIndex = currentDestination?.let { dest ->
        topLevelDestinations.indexOfFirst { dest.hasRoute(it.route::class) }
    }?.takeIf { it >= 0 } ?: 0

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val useNavRail = maxWidth >= 600.dp
        val showFloatingBottomBar = isTopLevel && !useNavRail
        val navBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val bottomOverlayClearance = if (showFloatingBottomBar) {
            CairnLiquidGlassBarClearance + navBarBottomInset
        } else {
            0.dp
        }

        Row(modifier = Modifier.fillMaxSize()) {
            if (isTopLevel && useNavRail) {
                LiquidGlassNavigationRail(
                    items = tabItems,
                    selectedIndex = selectedTopLevelIndex,
                    onItemSelected = { index -> navigateToTopLevel(topLevelDestinations[index].route) },
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                CompositionLocalProvider(LocalCairnBottomBarPadding provides bottomOverlayClearance) {
                    CairnNavHost(
                        navController = navController,
                        onboardingCompleted = uiState.settings.onboardingCompleted,
                        isSettingsLoaded = uiState.isSettingsLoaded,
                        spikeOverview = uiState.spikeOverview,
                        onNavigateToTopLevel = navigateToTopLevel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (showFloatingBottomBar) {
                    LiquidGlassBottomBar(
                        items = tabItems,
                        selectedIndex = selectedTopLevelIndex,
                        onItemSelected = { index -> navigateToTopLevel(topLevelDestinations[index].route) },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }
}

@Composable
private fun CairnNavHost(
    navController: NavHostController,
    onboardingCompleted: Boolean,
    isSettingsLoaded: Boolean,
    spikeOverview: InferenceSpikeOverview,
    onNavigateToTopLevel: (Any) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = SplashDestination,
        modifier = modifier,
    ) {
        composable<SplashDestination> {
            SplashScreen(
                isReady = isSettingsLoaded,
                onFinished = {
                    val target: Any = if (onboardingCompleted) HomeDestination else OnboardingDestination
                    navController.navigate(target) {
                        popUpTo(SplashDestination) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }

        composable<OnboardingDestination> {
            OnboardingScreen(
                onContinueToDeviceAnalysis = {
                    navController.navigate(DeviceAnalysisDestination(isOnboarding = true)) {
                        popUpTo(OnboardingDestination) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }

        composable<DeviceAnalysisDestination> { entry ->
            val isOnboarding = runCatching { entry.toRoute<DeviceAnalysisDestination>().isOnboarding }
                .getOrDefault(true)
            DeviceAnalysisRoute(
                isOnboardingFlow = isOnboarding,
                onContinue = {
                    if (isOnboarding) {
                        navController.navigate(HomeDestination) {
                            popUpTo<DeviceAnalysisDestination> { inclusive = true }
                            launchSingleTop = true
                        }
                    } else {
                        navController.popBackStack()
                    }
                },
                onNavigateBack = if (isOnboarding) null else ({ navController.popBackStack() }),
            )
        }

        composable<HomeDestination> {
            HomeRoute(
                spikeOverview = spikeOverview,
                onOpenSettings = { navController.navigate(SettingsDestination) },
                onOpenDeviceAnalysis = { navController.navigate(DeviceAnalysisDestination(isOnboarding = false)) },
                onOpenExplore = { onNavigateToTopLevel(ExploreDestination) },
                onOpenLibrary = { onNavigateToTopLevel(LibraryDestination) },
                onOpenDownloads = { navController.navigate(DownloadsDestination) },
                onOpenChats = { onNavigateToTopLevel(ChatsDestination) },
                onStartChat = { conversationId, modelId ->
                    navController.navigate(ChatDestination(conversationId = conversationId, modelId = modelId))
                },
                onOpenModelLoading = { modelId ->
                    navController.navigate(ModelLoadingDestination(installedModelId = modelId))
                },
                onOpenModelSettings = { modelId ->
                    navController.navigate(ModelSettingsDestination(installedModelId = modelId))
                },
                onOpenDiagnostics = { navController.navigate(DiagnosticsDestination) },
            )
        }

        composable<ExploreDestination> {
            ExploreRoute(
                onOpenDeviceAnalysis = { navController.navigate(DeviceAnalysisDestination(isOnboarding = false)) },
                onOpenModelDetails = { repoId ->
                    navController.navigate(ModelDetailsDestination(repoId = repoId))
                },
            )
        }

        composable<ModelDetailsDestination> { entry ->
            val args = entry.toRoute<ModelDetailsDestination>()
            ModelDetailsRoute(
                repoId = args.repoId,
                onNavigateBack = { navController.popBackStack() },
                onOpenDownloads = { navController.navigate(DownloadsDestination) },
                onOpenLibrary = { onNavigateToTopLevel(LibraryDestination) },
            )
        }

        composable<LibraryDestination> {
            LibraryRoute(
                onOpenExplore = { onNavigateToTopLevel(ExploreDestination) },
                onOpenDownloads = { navController.navigate(DownloadsDestination) },
                onOpenStorage = { navController.navigate(StorageDestination) },
                onOpenModelLoading = { modelId ->
                    navController.navigate(ModelLoadingDestination(installedModelId = modelId))
                },
                onOpenModelSettings = { modelId ->
                    navController.navigate(ModelSettingsDestination(installedModelId = modelId))
                },
            )
        }

        composable<DownloadsDestination> {
            DownloadsRoute(
                onNavigateBack = { navController.popBackStack() },
                onOpenExplore = { onNavigateToTopLevel(ExploreDestination) },
                onOpenLibrary = { onNavigateToTopLevel(LibraryDestination) },
            )
        }

        composable<StorageDestination> {
            StorageRoute(
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<ChatsDestination> {
            ChatsRoute(
                onOpenExplore = { onNavigateToTopLevel(ExploreDestination) },
                onOpenConversation = { conversationId ->
                    navController.navigate(ChatDestination(conversationId = conversationId))
                },
                onOpenModelLoading = { modelId ->
                    navController.navigate(ModelLoadingDestination(installedModelId = modelId))
                },
                onOpenModelSettings = { modelId ->
                    navController.navigate(ModelSettingsDestination(installedModelId = modelId))
                },
            )
        }

        composable<ChatDestination> { entry ->
            val args = entry.toRoute<ChatDestination>()
            ChatRoute(
                conversationId = args.conversationId,
                initialModelId = args.modelId,
                onNavigateBack = { navController.popBackStack() },
                onOpenChatSettings = { convoId ->
                    navController.navigate(ChatSettingsDestination(conversationId = convoId))
                },
                onOpenModelLoading = { modelId ->
                    navController.navigate(ModelLoadingDestination(installedModelId = modelId))
                },
            )
        }

        composable<ChatSettingsDestination> { entry ->
            val args = entry.toRoute<ChatSettingsDestination>()
            ChatSettingsRoute(
                conversationId = args.conversationId,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<ModelLoadingDestination> { entry ->
            val args = entry.toRoute<ModelLoadingDestination>()
            ModelLoadingRoute(
                installedModelId = args.installedModelId,
                onNavigateBack = { navController.popBackStack() },
                onOpenModelSettings = { modelId ->
                    navController.navigate(ModelSettingsDestination(installedModelId = modelId))
                },
                onOpenExplore = { onNavigateToTopLevel(ExploreDestination) },
            )
        }

        composable<ModelSettingsDestination> { entry ->
            val args = entry.toRoute<ModelSettingsDestination>()
            ModelSettingsRoute(
                installedModelId = args.installedModelId,
                onNavigateBack = { navController.popBackStack() },
                onOpenModelLoading = { modelId ->
                    navController.navigate(ModelLoadingDestination(installedModelId = modelId)) {
                        popUpTo<ModelSettingsDestination> { inclusive = true }
                    }
                },
            )
        }

        composable<SettingsDestination> {
            SettingsRoute(
                onNavigateBack = { navController.popBackStack() },
                onOpenDeviceAnalysis = { navController.navigate(DeviceAnalysisDestination(isOnboarding = false)) },
                onOpenDownloads = { navController.navigate(DownloadsDestination) },
                onOpenStorage = { navController.navigate(StorageDestination) },
                onOpenDiagnostics = { navController.navigate(DiagnosticsDestination) },
                onOpenAbout = { navController.navigate(AboutDestination) },
            )
        }

        composable<DiagnosticsDestination> {
            DiagnosticsRoute(
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<AboutDestination> {
            AboutScreen(
                appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }
}
