package pipe.video.app.ui.navigation

import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import pipe.video.app.ui.AppEvent
import pipe.video.app.ui.AppViewModel
import pipe.video.app.ui.carousel.CarouselScreen
import pipe.video.app.ui.editor.EditorScreen
import pipe.video.app.ui.foldable.DevicePosture
import pipe.video.app.ui.home.HomeScreen
import pipe.video.app.ui.result.ResultScreen
import pipe.video.app.data.CookieService
import pipe.video.app.ui.settings.ServiceLoginScreen
import pipe.video.app.ui.settings.SettingsScreen

object Routes {
    const val HOME = "home"
    const val EDITOR = "editor"
    const val RESULT = "result"
    const val CAROUSEL = "carousel"
    const val SETTINGS = "settings"
    /** Sign-in for one service; the argument is a [CookieService] name. */
    const val LOGIN = "login/{service}"

    fun login(service: CookieService) = "login/${service.name}"
}

@Composable
fun PipeNavHost(
    appViewModel: AppViewModel,
    windowSizeClass: WindowSizeClass,
    devicePosture: DevicePosture,
    initialSharedUrl: String?,
    onSharedUrlConsumed: () -> Unit,
) {
    val navController = rememberNavController()

    LaunchedEffect(Unit) {
        appViewModel.events.collect { event ->
            when (event) {
                AppEvent.OpenEditor -> navController.navigate(Routes.EDITOR)
                AppEvent.OpenResult -> navController.navigate(Routes.RESULT)
                AppEvent.OpenCarousel -> navController.navigate(Routes.CAROUSEL)
            }
        }
    }

    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                appViewModel = appViewModel,
                initialSharedUrl = initialSharedUrl,
                onSharedUrlConsumed = onSharedUrlConsumed,
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.EDITOR) {
            EditorScreen(
                appViewModel = appViewModel,
                windowSizeClass = windowSizeClass,
                devicePosture = devicePosture,
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.RESULT) {
            ResultScreen(
                appViewModel = appViewModel,
                onDone = {
                    appViewModel.reset()
                    navController.popBackStack(Routes.HOME, inclusive = false)
                },
            )
        }
        composable(Routes.CAROUSEL) {
            CarouselScreen(
                appViewModel = appViewModel,
                onDone = {
                    appViewModel.reset()
                    navController.popBackStack(Routes.HOME, inclusive = false)
                },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenLogin = { service -> navController.navigate(Routes.login(service)) },
            )
        }
        composable(
            Routes.LOGIN,
            arguments = listOf(navArgument("service") { type = NavType.StringType }),
        ) { entry ->
            // An unknown or missing name would be a routing bug, not user input:
            // fall back rather than crash on it.
            val service = entry.arguments?.getString("service")
                ?.let { name -> CookieService.entries.firstOrNull { it.name == name } }
                ?: CookieService.INSTAGRAM
            ServiceLoginScreen(service = service, onDone = { navController.popBackStack() })
        }
    }
}
