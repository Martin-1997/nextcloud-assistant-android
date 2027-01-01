package com.zeitlerit.ncassistant.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.zeitlerit.ncassistant.ui.about.AboutScreen
import com.zeitlerit.ncassistant.ui.launch.LaunchRequest
import com.zeitlerit.ncassistant.ui.login.LoginScreen
import com.zeitlerit.ncassistant.ui.main.MainScreen
import com.zeitlerit.ncassistant.ui.share.SharedContent

object Routes {
    const val LOGIN = "login"
    const val MAIN = "main"
    const val ABOUT = "about"
}

@Composable
fun AppNavHost(
    isLoggedIn: Boolean,
    /** Whether an account is signed in right now ([isLoggedIn] is the state at the start). */
    hasAccount: () -> Boolean,
    sessionExpired: Boolean,
    onLoggedIn: () -> Unit,
    shared: SharedContent?,
    onSharedConsumed: () -> Unit,
    launch: LaunchRequest?,
    onLaunchConsumed: () -> Unit,
) {
    val navController = rememberNavController()
    // The server rejected the stored credentials and the session was ended (see SessionMonitor).
    LaunchedEffect(sessionExpired) {
        if (sessionExpired && navController.currentDestination?.route != Routes.LOGIN) {
            navController.startOver(Routes.LOGIN)
        }
    }
    // The main screen handles the request: leave a screen on top of it.
    LaunchedEffect(launch) {
        if (launch != null) navController.popBackStack(Routes.MAIN, inclusive = false)
    }
    NavHost(navController = navController, startDestination = if (isLoggedIn) Routes.MAIN else Routes.LOGIN) {
        composable(Routes.LOGIN) {
            LoginScreen(
                sessionExpired = sessionExpired,
                onLoginSuccess = {
                    onLoggedIn()
                    navController.startOver(Routes.MAIN)
                },
                // Adding an account, or one of several was signed out: the others are still there.
                onCancel =
                    if (hasAccount()) {
                        {
                            onLoggedIn()
                            navController.startOver(Routes.MAIN)
                        }
                    } else {
                        null
                    },
            )
        }
        composable(Routes.MAIN) {
            MainScreen(
                shared = shared,
                onSharedConsumed = onSharedConsumed,
                launch = launch,
                onLaunchConsumed = onLaunchConsumed,
                onOpenAbout = { navController.navigate(Routes.ABOUT) },
                onAddAccount = { navController.navigate(Routes.LOGIN) },
                onAccountChanged = { navController.startOver(if (hasAccount()) Routes.MAIN else Routes.LOGIN) },
            )
        }
        composable(Routes.ABOUT) {
            AboutScreen(onBack = { navController.popBackStack() })
        }
    }
}

/** Replaces the whole back stack, so that no screen or view model of another account survives. */
private fun NavController.startOver(route: String) = navigate(route) { popUpTo(graph.id) { inclusive = true } }
