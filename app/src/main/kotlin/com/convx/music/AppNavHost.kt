/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import com.convx.music.ui.screens.navigationBuilder
import com.convx.music.ui.utils.Motion
import com.convx.music.ui.utils.isMorphRoute
import kotlinx.coroutines.launch

/** The app's NavHost: push/pop motion plus the destination graph. */
@OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.animation.ExperimentalSharedTransitionApi::class,
)
@Composable
fun AppNavHost(
    navController: NavHostController,
    startDestination: String,
    scrollBehavior: androidx.compose.material3.TopAppBarScrollBehavior,
    activity: android.app.Activity,
    snackbarHostState: SnackbarHostState,
    accountImageUrl: String?,
    accountName: String,
    onAccountClick: () -> Unit,
) {
    // NavHost with animations (Material 3 Expressive style)
    NavHost(
        navController = navController,
        // Which tab this opens on (launch shortcut / the
        // default-open-tab preference) -- passed in by the caller.
        startDestination = startDestination,
        // The incoming screen slides a full width while the outgoing
        // screen moves a third of that distance and dims. Both use the
        // same curve to keep the parallax in sync.
        enterTransition = {
            if (targetState.destination.route == "youtube_video_home" ||
                initialState.destination.route == "youtube_video_home"
            ) {
                EnterTransition.None
            } else {
                slideInHorizontally(if (isMorphRoute(targetState.destination.route)) Motion.artwork() else Motion.push()) { it }
            }
        },
        exitTransition = {
            if (targetState.destination.route == "youtube_video_home" ||
                initialState.destination.route == "youtube_video_home"
            ) {
                androidx.compose.animation.ExitTransition.None
            } else if (isMorphRoute(targetState.destination.route)) {
                fadeOut(Motion.artwork(), targetAlpha = 0.7f)
            } else {
                slideOutHorizontally(Motion.push()) { Motion.parallaxOffset(it) } +
                    fadeOut(Motion.push(), targetAlpha = Motion.PushDimAlpha)
            }
        },
        popEnterTransition = {
            if (initialState.destination.route == "youtube_video_home" ||
                targetState.destination.route == "youtube_video_home"
            ) {
                EnterTransition.None
            } else if (isMorphRoute(initialState.destination.route)) {
                EnterTransition.None
            } else {
                slideInHorizontally(Motion.push()) { Motion.parallaxOffset(-it) }
            }
        },
        popExitTransition = {
            if (initialState.destination.route == "youtube_video_home" ||
                targetState.destination.route == "youtube_video_home"
            ) {
                androidx.compose.animation.ExitTransition.None
            } else if (isMorphRoute(initialState.destination.route)) {
                fadeOut(Motion.artwork())
            } else {
                slideOutHorizontally(Motion.push()) { it } + fadeOut(Motion.push())
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        navigationBuilder(
            navController = navController,
            scrollBehavior = scrollBehavior,
            activity = activity,
            snackbarHostState = snackbarHostState,
            accountImageUrl = accountImageUrl,
            accountName = accountName,
            onAccountClick = onAccountClick,
        )
    }
}
