package com.loopharbor.music.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.ui.components.AddToPlaylistDialog
import com.loopharbor.music.ui.components.MiniPlayerBar
import com.loopharbor.music.ui.screens.AccountScreen
import com.loopharbor.music.ui.screens.CreditsScreen
import com.loopharbor.music.ui.screens.DownloadsScreen
import com.loopharbor.music.ui.screens.ForgotPasswordScreen
import com.loopharbor.music.ui.screens.HomeScreen
import com.loopharbor.music.ui.screens.LibraryScreen
import com.loopharbor.music.ui.screens.LogInScreen
import com.loopharbor.music.ui.screens.NowPlayingScreen
import com.loopharbor.music.ui.screens.PlaylistDetailScreen
import com.loopharbor.music.ui.screens.SearchScreen
import com.loopharbor.music.ui.screens.SignUpScreen
import com.loopharbor.music.ui.screens.YouTubePlayerScreen
import com.loopharbor.music.ui.viewmodel.AccountViewModel
import com.loopharbor.music.ui.viewmodel.DownloadsViewModel
import com.loopharbor.music.ui.viewmodel.HomeViewModel
import com.loopharbor.music.ui.viewmodel.LibraryViewModel
import com.loopharbor.music.ui.viewmodel.MainViewModel
import com.loopharbor.music.ui.viewmodel.SearchViewModel

private sealed class TopLevelRoute(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    data object Home : TopLevelRoute("home", "Home", Icons.Rounded.Home)
    data object Search : TopLevelRoute("search", "Search", Icons.Rounded.Search)
    data object Library : TopLevelRoute("library", "Library", Icons.Rounded.LibraryMusic)
    data object Downloads : TopLevelRoute("downloads", "Downloads", Icons.Rounded.Download)
}

private object Routes {
    const val PLAYLIST_DETAIL = "playlist/{playlistId}"
    const val NOW_PLAYING = "now_playing"
    const val CREDITS = "credits"
    const val ACCOUNT = "account"
    const val LOG_IN = "log_in"
    const val SIGN_UP = "sign_up"
    const val FORGOT_PASSWORD = "forgot_password"
    const val YOUTUBE_PLAYER = "youtube_player"

    fun playlistDetail(playlistId: Long) = "playlist/$playlistId"
}

@Composable
fun LoopHarborApp(
    mainViewModel: MainViewModel = viewModel(),
    homeViewModel: HomeViewModel = viewModel(),
    searchViewModel: SearchViewModel = viewModel(),
    libraryViewModel: LibraryViewModel = viewModel(),
    downloadsViewModel: DownloadsViewModel = viewModel(),
    accountViewModel: AccountViewModel = viewModel(),
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val accountState by mainViewModel.accountState.collectAsStateWithLifecycle()
    val playbackState by mainViewModel.playbackState.collectAsStateWithLifecycle()
    val downloadStates by mainViewModel.downloadStates.collectAsStateWithLifecycle()
    val playlists by mainViewModel.playlists.collectAsStateWithLifecycle()

    var playlistDialogTrack by remember { mutableStateOf<Track?>(null) }

    LaunchedEffect(Unit) {
        mainViewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }
    LaunchedEffect(Unit) {
        libraryViewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val currentRoute = currentDestination?.route
    val showBottomChrome = currentRoute !in setOf(
        Routes.NOW_PLAYING,
        Routes.CREDITS,
        Routes.ACCOUNT,
        Routes.LOG_IN,
        Routes.SIGN_UP,
        Routes.FORGOT_PASSWORD,
        Routes.YOUTUBE_PLAYER,
    )

    val topLevelRoutes = remember {
        listOf(
            TopLevelRoute.Home,
            TopLevelRoute.Search,
            TopLevelRoute.Library,
            TopLevelRoute.Downloads,
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (showBottomChrome) {
                Column {
                    MiniPlayerBar(
                        playbackState = playbackState,
                        onTogglePlayPause = mainViewModel::togglePlayPause,
                        onOpenNowPlaying = { navController.navigate(Routes.NOW_PLAYING) },
                    )
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        topLevelRoutes.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any {
                                it.route == dest.route ||
                                    (dest == TopLevelRoute.Library && it.route == Routes.PLAYLIST_DETAIL)
                            } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = dest.icon,
                                        contentDescription = dest.label,
                                    )
                                },
                                label = { Text(dest.label) },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopLevelRoute.Home.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable(TopLevelRoute.Home.route) {
                val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
                HomeScreen(
                    uiState = homeState,
                    playbackState = playbackState,
                    downloadStates = downloadStates,
                    isSignedIn = accountState.isSignedIn,
                    onPlayTrack = mainViewModel::playTrack,
                    onAddToPlaylist = { playlistDialogTrack = it },
                    onDownloadTrack = mainViewModel::downloadTrack,
                    onRetryDownload = mainViewModel::retryDownload,
                    onRemoveDownload = mainViewModel::removeOrCancelDownload,
                    onClearError = mainViewModel::clearPlaybackError,
                    onOpenCredits = { navController.navigate(Routes.CREDITS) },
                    onOpenAccount = { navController.navigate(Routes.ACCOUNT) },
                    onOpenDownloads = {
                        navController.navigate(TopLevelRoute.Downloads.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }

            composable(TopLevelRoute.Search.route) {
                val searchState by searchViewModel.uiState.collectAsStateWithLifecycle()
                SearchScreen(
                    uiState = searchState,
                    playbackState = playbackState,
                    downloadStates = downloadStates,
                    onModeChange = searchViewModel::setMode,
                    onQueryChange = searchViewModel::onQueryChange,
                    onSubmitSearch = searchViewModel::onSubmitSearch,
                    onClearQuery = searchViewModel::clearQuery,
                    onRetryOnline = searchViewModel::retryOnlineSearch,
                    onLoadMoreOnline = searchViewModel::loadMoreOnline,
                    onPlayTrack = mainViewModel::playTrack,
                    onPlayYouTubeVideo = { video, queue ->
                        mainViewModel.startYouTubeQueue(video, queue)
                        navController.navigate(Routes.YOUTUBE_PLAYER)
                    },
                    onAddToPlaylist = { playlistDialogTrack = it },
                    onDownloadTrack = mainViewModel::downloadTrack,
                    onRetryDownload = mainViewModel::retryDownload,
                    onRemoveDownload = mainViewModel::removeOrCancelDownload,
                )
            }

            composable(TopLevelRoute.Library.route) {
                val libraryPlaylists by libraryViewModel.playlists.collectAsStateWithLifecycle()
                val importedTracks by libraryViewModel.importedTracks.collectAsStateWithLifecycle()
                LibraryScreen(
                    playlists = libraryPlaylists,
                    importedTracks = importedTracks,
                    playbackState = playbackState,
                    downloadStates = downloadStates,
                    onOpenPlaylist = { id -> navController.navigate(Routes.playlistDetail(id)) },
                    onCreatePlaylist = { name -> libraryViewModel.createPlaylist(name) },
                    onRenamePlaylist = libraryViewModel::renamePlaylist,
                    onDeletePlaylist = libraryViewModel::deletePlaylist,
                    onImportAudioUri = libraryViewModel::importAudio,
                    onPlayTrack = mainViewModel::playTrack,
                    onAddToPlaylist = { playlistDialogTrack = it },
                )
            }

            composable(
                route = Routes.PLAYLIST_DETAIL,
                arguments = listOf(navArgument("playlistId") { type = NavType.LongType }),
            ) { backStackEntry ->
                val playlistId = backStackEntry.arguments?.getLong("playlistId") ?: -1L
                val detail by libraryViewModel.observePlaylistDetail(playlistId)
                    .collectAsStateWithLifecycle(initialValue = null)
                PlaylistDetailScreen(
                    detail = detail,
                    playbackState = playbackState,
                    onBack = { navController.popBackStack() },
                    onPlayPlaylist = mainViewModel::playPlaylist,
                    onPlayTrackInPlaylist = mainViewModel::playTrack,
                    onRenamePlaylist = libraryViewModel::renamePlaylist,
                    onDeletePlaylist = libraryViewModel::deletePlaylist,
                    onMoveUp = libraryViewModel::moveTrackUp,
                    onMoveDown = libraryViewModel::moveTrackDown,
                    onRemoveTrack = { id, track ->
                        libraryViewModel.removeTrack(id, track.id, track.title)
                    },
                )
            }

            composable(TopLevelRoute.Downloads.route) {
                val dlState by downloadsViewModel.uiState.collectAsStateWithLifecycle()
                DownloadsScreen(
                    uiState = dlState,
                    playbackState = playbackState,
                    onPlayTrack = mainViewModel::playTrack,
                    onRetryDownload = mainViewModel::retryDownload,
                    onRemoveOrCancelDownload = mainViewModel::removeOrCancelDownload,
                )
            }

            composable(Routes.NOW_PLAYING) {
                NowPlayingScreen(
                    playbackState = playbackState,
                    downloadStates = downloadStates,
                    onBack = { navController.popBackStack() },
                    onTogglePlayPause = mainViewModel::togglePlayPause,
                    onSeekTo = mainViewModel::seekTo,
                    onSkipNext = mainViewModel::skipNext,
                    onSkipPrevious = mainViewModel::skipPrevious,
                    onAddToPlaylist = { playlistDialogTrack = it },
                    onDownload = mainViewModel::downloadTrack,
                    onRetryDownload = mainViewModel::retryDownload,
                    onRemoveDownload = mainViewModel::removeOrCancelDownload,
                    onClearError = mainViewModel::clearPlaybackError,
                    onOpenCredits = { navController.navigate(Routes.CREDITS) },
                )
            }

            composable(Routes.CREDITS) {
                CreditsScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.ACCOUNT) {
                AccountScreen(
                    accountState = accountState,
                    onBack = { navController.popBackStack() },
                    onOpenLogIn = {
                        accountViewModel.clearFormMessages()
                        navController.navigate(Routes.LOG_IN)
                    },
                    onOpenSignUp = {
                        accountViewModel.clearFormMessages()
                        navController.navigate(Routes.SIGN_UP)
                    },
                    onSignOut = accountViewModel::signOut,
                    onRetryProfileSync = accountViewModel::retryProfileSync,
                    onImportGuestData = mainViewModel::importGuestData,
                )
            }

            composable(Routes.LOG_IN) {
                val formState by accountViewModel.formState.collectAsStateWithLifecycle()
                LogInScreen(
                    isFirebaseConfigured = accountState.isFirebaseConfigured,
                    formState = formState,
                    onBack = { navController.popBackStack() },
                    onLogIn = { email, password ->
                        accountViewModel.logIn(email, password) {
                            navController.popBackStack(Routes.ACCOUNT, inclusive = false)
                        }
                    },
                    onOpenSignUp = {
                        accountViewModel.clearFormMessages()
                        navController.navigate(Routes.SIGN_UP)
                    },
                    onOpenForgotPassword = {
                        accountViewModel.clearFormMessages()
                        navController.navigate(Routes.FORGOT_PASSWORD)
                    },
                )
            }

            composable(Routes.SIGN_UP) {
                val formState by accountViewModel.formState.collectAsStateWithLifecycle()
                SignUpScreen(
                    isFirebaseConfigured = accountState.isFirebaseConfigured,
                    formState = formState,
                    onBack = { navController.popBackStack() },
                    onSignUp = { name, email, password, confirm ->
                        accountViewModel.signUp(name, email, password, confirm) {
                            navController.popBackStack(Routes.ACCOUNT, inclusive = false)
                        }
                    },
                    onOpenLogIn = {
                        accountViewModel.clearFormMessages()
                        navController.popBackStack()
                    },
                )
            }

            composable(Routes.FORGOT_PASSWORD) {
                val formState by accountViewModel.formState.collectAsStateWithLifecycle()
                ForgotPasswordScreen(
                    isFirebaseConfigured = accountState.isFirebaseConfigured,
                    formState = formState,
                    onBack = { navController.popBackStack() },
                    onSendReset = accountViewModel::sendPasswordReset,
                )
            }

            composable(Routes.YOUTUBE_PLAYER) {
                val ytQueueState by mainViewModel.youtubeQueueState.collectAsStateWithLifecycle()
                YouTubePlayerScreen(
                    queueState = ytQueueState,
                    onPrevious = mainViewModel::youtubePrevious,
                    onNext = mainViewModel::youtubeNext,
                    onVideoEnded = mainViewModel::onYouTubeVideoEnded,
                    onToggleAutoplaySimilar = mainViewModel::setAutoplaySimilar,
                    onSelectUpNext = mainViewModel::playYouTubeSuggestion,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }

    if (accountState.showGuestImportPrompt) {
        AlertDialog(
            onDismissRequest = mainViewModel::skipGuestImport,
            title = { Text("Import guest data?") },
            text = {
                Text("You have local guest playlists or listening history on this phone. Import them into your account? Guest data will remain available when signed out.")
            },
            confirmButton = {
                Button(onClick = mainViewModel::importGuestData) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = mainViewModel::skipGuestImport) {
                    Text("Skip")
                }
            },
        )
    }

    playlistDialogTrack?.let { targetTrack ->
        AddToPlaylistDialog(
            track = targetTrack,
            playlists = playlists,
            onSelectPlaylist = { playlist ->
                mainViewModel.addTrackToPlaylist(playlist.id, playlist.name, targetTrack)
                playlistDialogTrack = null
            },
            onCreateAndAdd = { name ->
                mainViewModel.createPlaylistAndAddTrack(name, targetTrack)
                playlistDialogTrack = null
            },
            onDismiss = { playlistDialogTrack = null },
        )
    }
}
