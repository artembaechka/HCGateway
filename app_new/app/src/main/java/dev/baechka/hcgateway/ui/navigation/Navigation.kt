package dev.baechka.hcgateway.ui.navigation

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.baechka.hcgateway.di.AppModule
import dev.baechka.hcgateway.worker.SyncScheduler
import dev.baechka.hcgateway.ui.login.LoginScreen
import dev.baechka.hcgateway.ui.login.LoginViewModel
import dev.baechka.hcgateway.ui.main.MainScreen
import dev.baechka.hcgateway.ui.main.MainViewModel
import kotlinx.coroutines.launch

sealed class Screen(val route: String) {
    object Login : Screen("login")
    object Main : Screen("main")
}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val tokenManager = remember { AppModule.provideTokenManager(context) }
    var startDestination by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        scope.launch {
            val isLoggedIn = tokenManager.isLoggedIn()
            startDestination = if (isLoggedIn) {
                Screen.Main.route
            } else {
                Screen.Login.route
            }
        }
    }

    if (startDestination != null) {
        NavHost(
            navController = navController,
            startDestination = startDestination!!
        ) {
            composable(Screen.Login.route) {
                val syncPreferences = remember { AppModule.provideSyncPreferences(context) }
                val loginViewModel: LoginViewModel = viewModel(
                    factory = LoginViewModelFactory(
                        context.applicationContext,
                        syncPreferences
                    )
                )

                LoginScreen(
                    viewModel = loginViewModel,
                    onLoginSuccess = {
                        navController.navigate(Screen.Main.route) {
                            popUpTo(Screen.Login.route) { inclusive = true }
                        }
                    }
                )
            }

            composable(Screen.Main.route) {
                val mainViewModel: MainViewModel = viewModel(
                    factory = MainViewModelFactory(
                        AppModule.provideAuthRepository(context),
                        AppModule.provideSleepRepository(context),
                        AppModule.provideSyncSleepUseCase(context)
                    )
                )

                val uiState by mainViewModel.uiState.collectAsState()

                LaunchedEffect(uiState.autoSyncEnabled) {
                    if (uiState.autoSyncEnabled) {
                        SyncScheduler.schedule(context)
                    } else {
                        SyncScheduler.cancel(context)
                    }
                }

                MainScreen(
                    viewModel = mainViewModel,
                    onLogout = {
                        SyncScheduler.cancel(context)
                        AppModule.resetApiService()
                        navController.navigate(Screen.Login.route) {
                            popUpTo(Screen.Main.route) { inclusive = true }
                        }
                    }
                )
            }
        }
    }
}
