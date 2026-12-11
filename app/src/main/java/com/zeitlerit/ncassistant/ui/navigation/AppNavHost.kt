package com.zeitlerit.ncassistant.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.zeitlerit.ncassistant.ui.about.AboutScreen
import com.zeitlerit.ncassistant.ui.login.LoginScreen
import com.zeitlerit.ncassistant.ui.main.MainScreen

object Routes {
    const val LOGIN = "login"
    const val MAIN = "main"
    const val ABOUT = "about"
}

@Composable
fun AppNavHost(
    isLoggedIn: Boolean,
    sharedText: String?,
    onSharedTextConsumed: () -> Unit,
) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = if (isLoggedIn) Routes.MAIN else Routes.LOGIN) {
        composable(Routes.LOGIN) {
            LoginScreen(onLoginSuccess = {
                navController.navigate(Routes.MAIN) { popUpTo(Routes.LOGIN) { inclusive = true } }
            })
        }
        composable(Routes.MAIN) {
            MainScreen(
                sharedText = sharedText,
                onSharedTextConsumed = onSharedTextConsumed,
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
