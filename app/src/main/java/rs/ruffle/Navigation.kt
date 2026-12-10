package rs.ruffle

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

object Destinations {
    const val LIBRARY_ROUTE = "library"
    const val CATALOG_ROUTE = "catalog"
    const val CONFIG_ROUTE = "config"
    const val SETTINGS_ROUTE = "settings"
    fun config(gameId: String) = "$CONFIG_ROUTE/$gameId"
}

@Composable
fun RuffleNavHost(
    navController: NavHostController = rememberNavController(),
    openGame: (String) -> Unit,
    openSwf: (Uri) -> Unit,
) {
    NavHost(
        navController = navController,
        startDestination = Destinations.LIBRARY_ROUTE,
    ) {
        composable(Destinations.LIBRARY_ROUTE) {
            GameLibraryScreen(
                openGame = openGame,
                openSwf = openSwf,
                openCatalog = { navController.navigate(Destinations.CATALOG_ROUTE) },
                openSettings = { navController.navigate(Destinations.SETTINGS_ROUTE) },
                openConfig = { navController.navigate(Destinations.config(it)) },
            )
        }
        composable(Destinations.CATALOG_ROUTE) {
            CatalogScreen(
                onBack = { navController.popBackStack() },
                onLaunch = openGame,
            )
        }
        composable(
            route = "${Destinations.CONFIG_ROUTE}/{gameId}",
            arguments = listOf(navArgument("gameId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val gameId = backStackEntry.arguments?.getString("gameId").orEmpty()
            GameConfigScreen(
                gameId = gameId,
                onBack = { navController.popBackStack() },
                onDeleted = { navController.popBackStack() },
            )
        }
        composable(Destinations.SETTINGS_ROUTE) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
