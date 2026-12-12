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
    const val SAVES_ROUTE = "saves"
    const val SAVE_EDIT_ROUTE = "saveEditor"
    fun config(gameId: String) = "$CONFIG_ROUTE/$gameId"
    fun saves(gameId: String) = "$SAVES_ROUTE/$gameId"
    fun saveEditor(gameId: String, token: String) = "$SAVE_EDIT_ROUTE/$gameId/$token"
}

/** Hex encoding keeps relative save paths safe inside a single route segment. */
object SaveRoute {
    fun encode(path: String): String =
        path.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    fun decode(token: String): String? {
        if (token.length % 2 != 0) return null
        return runCatching {
            val bytes = ByteArray(token.length / 2) { index ->
                token.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
            String(bytes, Charsets.UTF_8)
        }.getOrNull()
    }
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
                onOpenSaves = { navController.navigate(Destinations.saves(gameId)) },
            )
        }
        composable(
            route = "${Destinations.SAVES_ROUTE}/{gameId}",
            arguments = listOf(navArgument("gameId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val gameId = backStackEntry.arguments?.getString("gameId").orEmpty()
            SaveListScreen(
                gameId = gameId,
                onBack = { navController.popBackStack() },
                onOpen = { path ->
                    navController.navigate(Destinations.saveEditor(gameId, SaveRoute.encode(path)))
                },
            )
        }
        composable(
            route = "${Destinations.SAVE_EDIT_ROUTE}/{gameId}/{token}",
            arguments = listOf(
                navArgument("gameId") { type = NavType.StringType },
                navArgument("token") { type = NavType.StringType },
            ),
        ) { backStackEntry ->
            SaveEditorScreen(
                gameId = backStackEntry.arguments?.getString("gameId").orEmpty(),
                token = backStackEntry.arguments?.getString("token").orEmpty(),
                onBack = { navController.popBackStack() },
            )
        }
        composable(Destinations.SETTINGS_ROUTE) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
