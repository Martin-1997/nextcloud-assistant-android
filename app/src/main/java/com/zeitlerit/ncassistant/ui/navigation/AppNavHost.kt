package com.zeitlerit.ncassistant.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
            navController.navigate(Routes.LOGIN) { popUpTo(navController.graph.id) { inclusive = true } }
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
                    navController.navigate(Routes.MAIN) { popUpTo(Routes.LOGIN) { inclusive = true } }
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
                onSignedOut = {
                    navController.navigate(Routes.LOGIN) { popUpTo(Routes.MAIN) { inclusive = true } }
                },
            )
        }
        composable(Routes.ABOUT) {
            AboutScreen(onBack = { navController.popBackStack() })
        }
    }
}
