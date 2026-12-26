package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.model.VideoItem
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen

object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val PLAYER = "player/{videoId}"

    fun playerRoute(videoId: String): String = "player/$videoId"
}

private data class NavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val TopDestinations = listOf(
    NavDestination(Routes.HOME, "Главная", Icons.Rounded.Home, Icons.Outlined.Home),
    NavDestination(Routes.SEARCH, "Поиск", Icons.Rounded.Search, Icons.Outlined.Search),
    NavDestination(Routes.LIBRARY, "Библиотека", Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary),
    NavDestination(Routes.SETTINGS, "Настройки", Icons.Rounded.Settings, Icons.Outlined.Settings),
)

@Composable
fun NewTubeVotApp(
    viewModel: MainViewModel,
    incomingVideoId: String?,
    onConsumeIncomingVideo: () -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showChrome = currentRoute?.startsWith("player/") != true

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val trendingState by viewModel.trendingState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val historyVideos by viewModel.historyVideos.collectAsStateWithLifecycle()
    val savedVideos by viewModel.savedVideos.collectAsStateWithLifecycle()
    val cachedCount by viewModel.cachedTranslationCount.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val diagnosticResult by viewModel.diagnosticResult.collectAsStateWithLifecycle()
    val isTestingKey by viewModel.isTestingKey.collectAsStateWithLifecycle()

    val savedIds = savedVideos.map { it.id }.toSet()
    val apiConfigured = viewModel.isApiKeyConfigured(settings)
    val providerName = viewModel.detectedProviderName(settings)

    fun openVideo(videoId: String, seed: VideoItem? = null) {
        viewModel.openVideo(videoId, seed)
        navController.navigate(Routes.playerRoute(videoId)) {
            launchSingleTop = true
        }
    }

    LaunchedEffect(incomingVideoId) {
        if (!incomingVideoId.isNullOrBlank()) {
            openVideo(incomingVideoId)
            onConsumeIncomingVideo()
        }
    }

    fun navigateTop(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = if (showChrome) WindowInsets.safeDrawing else WindowInsets(0.dp),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (showChrome && !useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        TopDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTop(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label,
                                    )
                                },
                                label = { Text(dest.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.secondary,
                                    selectedTextColor = MaterialTheme.colorScheme.secondary,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                ),
                                modifier = Modifier.testTag("nav_${dest.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (showChrome && useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        TopDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTop(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label,
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_${dest.route}"),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME,
                    ) {
                        composable(Routes.HOME) {
                            HomeScreen(
                                feedState = trendingState,
                                settings = settings,
                                apiConfigured = apiConfigured,
                                providerName = providerName,
                                savedIds = savedIds,
                                onOpenVideo = ::openVideo,
                                onToggleSave = viewModel::toggleSaveVideo,
                                onSelectRegion = { region ->
                                    viewModel.updateSettings { it.copy(trendingRegion = region) }
                                    viewModel.loadTrending(region)
                                },
                                onRefresh = { viewModel.loadTrending() },
                                onOpenSettings = { navigateTop(Routes.SETTINGS) },
                            )
                        }
                        composable(Routes.SEARCH) {
                            SearchScreen(
                                query = searchQuery,
                                searchState = searchState,
                                savedIds = savedIds,
                                onQueryChange = viewModel::onSearchQueryChange,
                                onSearch = viewModel::performSearch,
                                onOpenVideo = ::openVideo,
                                onToggleSave = viewModel::toggleSaveVideo,
                            )
                        }
                        composable(Routes.LIBRARY) {
                            LibraryScreen(
                                savedVideos = savedVideos,
                                historyVideos = historyVideos,
                                cachedCount = cachedCount,
                                onOpenVideo = ::openVideo,
                                onToggleSave = viewModel::toggleSaveVideo,
                                onClearHistory = viewModel::clearHistory,
                            )
                        }
                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                settings = settings,
                                apiConfigured = apiConfigured,
                                detectedProvider = providerName,
                                cachedCount = cachedCount,
                                diagnosticResult = diagnosticResult,
                                isTestingKey = isTestingKey,
                                onUpdateSettings = viewModel::updateSettings,
                                onRunDiagnostics = viewModel::runApiDiagnostics,
                                onClearCache = viewModel::clearTranslationCache,
                            )
                        }
                        composable(
                            route = Routes.PLAYER,
                            arguments = listOf(navArgument("videoId") { type = NavType.StringType }),
                        ) { entry ->
                            val videoId = entry.arguments?.getString("videoId").orEmpty()
                            LaunchedEffect(videoId) {
                                if (videoId.isNotBlank() && playerState.videoId != videoId) {
                                    viewModel.openVideo(videoId)
                                }
                            }
                            PlayerScreen(
                                state = playerState,
                                settings = settings,
                                apiConfigured = apiConfigured,
                                onBack = { navController.popBackStack() },
                                onPlaybackUpdate = viewModel::onPlaybackUpdate,
                                onSeekRequest = viewModel::requestSeek,
                                onConsumeSeek = viewModel::consumeSeekCommand,
                                onToggleVoiceOver = viewModel::toggleVoiceOver,
                                onToggleSubtitles = viewModel::toggleSubtitlesOverlay,
                                onToggleFullscreen = viewModel::toggleFullscreen,
                                onSelectEngine = viewModel::setPlayerEngine,
                                onToggleSave = viewModel::toggleSaveCurrentVideo,
                                onRetryTranslate = { viewModel.startTranslationPipeline(forceRefresh = true) },
                                onSelectTrack = viewModel::selectSubtitleTrack,
                                onSelectTargetLang = { lang ->
                                    viewModel.updateSettings { it.copy(targetLanguage = lang) }
                                    viewModel.startTranslationPipeline(forceRefresh = true)
                                },
                                onTranslateCustomTranscript = viewModel::translateCustomTranscript,
                                onPauseVoiceOver = viewModel::pauseVoiceOver,
                                onOpenSettings = {
                                    viewModel.pauseVoiceOver()
                                    navigateTop(Routes.SETTINGS)
                                },
                                onSwitchToMyMemory = {
                                    viewModel.switchToMyMemoryAndRetry()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
