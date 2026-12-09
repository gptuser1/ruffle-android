package rs.ruffle

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import rs.ruffle.games.GamePackage
import rs.ruffle.games.GameRepository

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameLibraryScreen(
    openGame: (String) -> Unit,
    openSwf: (Uri) -> Unit,
    openSettings: () -> Unit,
    openConfig: (String) -> Unit,
) {
    val context = LocalContext.current
    var games by remember { mutableStateOf(GameRepository.list(context)) }
    var addMenuExpanded by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var importName by remember { mutableStateOf("") }

    fun refresh() { games = GameRepository.list(context) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
            importName = uri.displayName(context) ?: ""
            showImportDialog = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ruffle") },
                actions = {
                    Box {
                        TextButton(onClick = { addMenuExpanded = true }) {
                            Text("添加游戏")
                        }
                        DropdownMenu(
                            expanded = addMenuExpanded,
                            onDismissRequest = { addMenuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("导入本地 SWF") },
                                onClick = {
                                    addMenuExpanded = false
                                    importLauncher.launch("*/*")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("打开 URL") },
                                onClick = {
                                    addMenuExpanded = false
                                    showUrlDialog = true
                                },
                            )
                        }
                    }
                    TextButton(onClick = openSettings) { Text("设置") }
                },
            )
        },
    ) { innerPadding ->
        if (games.isEmpty()) {
            EmptyLibrary(
                modifier = Modifier.padding(innerPadding),
                onAdd = { importLauncher.launch("*/*") },
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 140.dp),
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(games, key = { it.id }) { game ->
                    GameCard(
                        game = game,
                        onLaunch = { openGame(game.id) },
                        onConfig = { openConfig(game.id) },
                    )
                }
            }
        }
    }

    if (showImportDialog && pendingImportUri != null) {
        NameDialog(
            title = "导入游戏",
            label = "游戏名称",
            initial = importName,
            confirmText = "导入",
            onDismiss = { showImportDialog = false },
            onConfirm = { name ->
                val pkg = GameRepository.importLocal(context, pendingImportUri!!, name)
                showImportDialog = false
                pendingImportUri = null
                if (pkg != null) refresh()
            },
        )
    }

    if (showUrlDialog) {
        UrlDialog(
            onDismiss = { showUrlDialog = false },
            onOpen = { url ->
                showUrlDialog = false
                openSwf(url)
            },
        )
    }
}

@Composable
private fun GameCard(
    game: GamePackage,
    onLaunch: () -> Unit,
    onConfig: () -> Unit,
) {
    val context = LocalContext.current
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column {
            GameCover(context, game)
            Text(
                text = game.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onLaunch,
                    modifier = Modifier.weight(1f),
                ) { Text("启动") }
                OutlinedButton(
                    onClick = onConfig,
                    modifier = Modifier.weight(1f),
                ) { Text("配置") }
            }
        }
    }
}

@Composable
private fun GameCover(context: Context, game: GamePackage) {
    val coverFile = GameRepository.coverFile(context, game.id)
    val bitmap = remember(game.id, coverFile.lastModified()) {
        if (coverFile.exists()) BitmapFactory.decodeFile(coverFile.absolutePath) else null
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 3f)
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = game.name.take(1).ifBlank { "?" },
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyLibrary(modifier: Modifier, onAdd: () -> Unit) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("还没有游戏", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text("添加一个 SWF 开始游玩", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAdd) { Text("添加游戏") }
    }
}

@Composable
private fun NameDialog(
    title: String,
    label: String,
    initial: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.trim()) }) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun UrlDialog(onDismiss: () -> Unit, onOpen: (Uri) -> Unit) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("打开 URL") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text("SWF 地址") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                if (value.isNotBlank()) onOpen(Uri.parse(value.trim()))
            }) { Text("打开") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun Uri.displayName(context: Context): String? {
    val cursor = context.contentResolver.query(this, null, null, null, null) ?: return null
    return cursor.use {
        val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && it.moveToFirst()) it.getString(idx) else null
    }
}
