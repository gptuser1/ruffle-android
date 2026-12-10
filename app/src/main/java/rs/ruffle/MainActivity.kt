package rs.ruffle

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.FileProvider
import rs.ruffle.games.GameRepository
import rs.ruffle.ui.theme.RuffleTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            RuffleTheme {
                RuffleNavHost(
                    openGame = { id -> openGame(id) },
                    openSwf = { uri -> openSwf(uri) },
                )
            }
        }
    }

    /** Launch an installed game package. The SWF is exposed via FileProvider. */
    private fun openGame(gameId: String) {
        val swf = GameRepository.swfFile(this, gameId)
        if (!swf.exists()) return
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", swf)
        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(PlayerActivity.EXTRA_GAME_ID, gameId)
        }
        startActivity(intent)
    }

    /** Launch an arbitrary SWF URI (external URL / file, advanced entry). */
    private fun openSwf(uri: Uri) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = uri
        }
        startActivity(intent)
    }
}
