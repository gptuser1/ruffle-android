package rs.ruffle

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import rs.ruffle.games.GameRepository
import rs.ruffle.ui.theme.RuffleTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            RuffleTheme {
                // Opaque root: navigation fades the screens over it, so without
                // this the bare window background shows through mid-transition.
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    RuffleNavHost(
                        openGame = { id -> openGame(id) },
                        openSwf = { uri -> openSwf(uri) },
                    )
                }
            }
        }
    }

    /**
     * Launch an installed game package from its own directory. Loading by
     * `file://` rather than through FileProvider is deliberate: the native side
     * resolves relative movie loads against that URL, so a loader pulling
     * `game.swf` finds the sibling copy we downloaded.
     */
    private fun openGame(gameId: String) {
        val swf = GameRepository.swfFile(this, gameId)
        if (!swf.exists()) return
        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = Uri.fromFile(swf)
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
