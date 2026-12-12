package rs.ruffle

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rs.ruffle.games.GameRepository
import rs.ruffle.games.formatSize
import rs.ruffle.saves.SaveEntry
import rs.ruffle.saves.SaveStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveListScreen(
    gameId: String,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf<List<SaveEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(gameId) {
        val result = withContext(Dispatchers.IO) {
            runCatching { SaveStore.list(GameRepository.savesDir(context, gameId)) }
        }
        result
            .onSuccess { entries = it }
            .onFailure {
                error = it.message ?: "无法读取存档目录"
                entries = emptyList()
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("存档") },
                actions = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        "修改存档前请先完全退出游戏。游戏运行时会把内存里的存档重新写回磁盘，覆盖这里的改动。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
            }

            val list = entries
            when {
                error != null -> item {
                    Text(
                        error!!,
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                list == null -> item {
                    Text("读取中…", modifier = Modifier.padding(16.dp))
                }
                list.isEmpty() -> item {
                    Text(
                        "还没有存档。先玩一次游戏并正常退出，存档才会写到磁盘。",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                else -> items(list) { entry ->
                    ListItem(
                        headlineContent = { Text(entry.file.name) },
                        supportingContent = {
                            Column {
                                val folder = entry.relativePath.substringBeforeLast('/', "")
                                if (folder.isNotEmpty()) {
                                    // Ruffle mirrors the movie URL, so the real
                                    // folder is mostly the app's own path; only
                                    // the tail names the movie that owns it.
                                    val tail = folder.split('/').takeLast(2).joinToString("/")
                                    Text(if (tail == folder) folder else "…/$tail")
                                }
                                Text(
                                    "${formatSize(entry.size)} · " +
                                        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                                            .format(Date(entry.modified))
                                )
                            }
                        },
                        modifier = Modifier.clickable { onOpen(entry.relativePath) },
                    )
                }
            }

            item {
                Text(
                    "编辑会自动生成 .bak 备份，改坏了可以恢复。",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
