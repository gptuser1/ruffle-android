package rs.ruffle

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import rs.ruffle.games.GameRepository
import rs.ruffle.input.GamepadMapping
import rs.ruffle.input.GamepadMappingStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameConfigScreen(
    gameId: String,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    var game by remember { mutableStateOf(GameRepository.get(context, gameId)) }
    var mapping by remember { mutableStateOf(GamepadMappingStore.load(context, "game:$gameId")) }
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var roleToEdit by remember { mutableStateOf<GamepadMapping.Role?>(null) }

    val coverLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) GameRepository.setCover(context, gameId, uri) }

    if (game == null) {
        Scaffold(topBar = { TopAppBar(title = { Text("配置") }) }) { p ->
            Column(Modifier.padding(p).fillMaxSize()) {
                Text("游戏不存在", modifier = Modifier.padding(16.dp))
                Button(onClick = onBack) { Text("返回") }
            }
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(game!!.name) },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Text("基本信息", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            ListItem(
                headlineContent = { Text("名称") },
                supportingContent = { Text(game!!.name) },
                modifier = Modifier.clickable { showRename = true },
            )
            ListItem(
                headlineContent = { Text("封面") },
                supportingContent = {
                    Text(if (GameRepository.hasCover(context, gameId)) "已设置，点击更换" else "未设置，点击添加")
                },
                modifier = Modifier.clickable { coverLauncher.launch("image/*") },
            )
            game!!.sourceUrl?.let { url ->
                ListItem(
                    headlineContent = { Text("来源") },
                    supportingContent = { Text(url) },
                    trailingContent = { Text("复制") },
                    modifier = Modifier.clickable {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("来源", url))
                        Toast.makeText(context, "链接已复制", Toast.LENGTH_SHORT).show()
                    },
                )
            }
            val remotes = remember(gameId) { GameRepository.readRemotes(context, gameId) }
            if (remotes.isNotEmpty()) {
                val missing = remotes.count { it.path == null }
                ListItem(
                    headlineContent = { Text("远程依赖") },
                    supportingContent = {
                        Text(
                            if (missing == 0) {
                                "已镜像 ${remotes.size} 个，断网也能跑"
                            } else {
                                "缺少 $missing 个，可能在加载处停住"
                            }
                        )
                    },
                )
            }

            HorizontalDivider()
            Text("按键映射", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            Text(
                "手柄上的每个键映射成游戏里按下的键。设为「不映射」表示忽略这个键。",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            GamepadMapping.GROUPS.forEach { group ->
                Text(
                    group,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 2.dp),
                )
                GamepadMapping.Role.entries.filter { it.group == group }.forEach { role ->
                    ListItem(
                        headlineContent = { Text(role.display) },
                        supportingContent = { Text(mapping.labelFor(role)) },
                        modifier = Modifier.clickable { roleToEdit = role },
                    )
                }
            }

            HorizontalDivider()
            Text("存档", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            ListItem(
                headlineContent = { Text("清除存档") },
                supportingContent = { Text("删除此游戏的存档，不可恢复") },
                modifier = Modifier.clickable {
                    GameRepository.savesDir(context, gameId).deleteRecursively()
                },
            )

            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                OutlinedButton(onClick = { showDelete = true }) { Text("删除游戏") }
            }
        }
    }

    if (showRename) {
        var name by remember { mutableStateOf(game!!.name) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("重命名") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("游戏名称") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    GameRepository.rename(context, gameId, name.trim())
                    game = GameRepository.get(context, gameId)
                    showRename = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("取消") } },
        )
    }

    roleToEdit?.let { role ->
        TagPickerDialog(
            role = role,
            current = mapping.tagFor(role),
            onDismiss = { roleToEdit = null },
            onPick = { tag ->
                mapping = mapping.with(role, tag)
                GamepadMappingStore.save(context, "game:$gameId", mapping)
                roleToEdit = null
            },
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("删除游戏") },
            text = { Text("将删除该游戏及其存档，不可恢复。确定吗？") },
            confirmButton = {
                TextButton(onClick = {
                    GameRepository.delete(context, gameId)
                    showDelete = false
                    onDeleted()
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun TagPickerDialog(
    role: GamepadMapping.Role,
    current: String?,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${role.display} 映射到") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ListItem(
                    headlineContent = { Text("不映射") },
                    supportingContent = { Text("按下这个键不发任何按键") },
                    trailingContent = { if (current == null) Text("当前") },
                    modifier = Modifier.clickable { onPick(GamepadMapping.NONE) },
                )
                TagSection(
                    title = "方向键",
                    tags = listOf("UP", "DOWN", "LEFT", "RIGHT"),
                    current = current,
                    onPick = onPick,
                )
                TagSection(
                    title = "控制键",
                    tags = listOf("SPACE", "ENTER", "ESC", "TAB", "SHIFT", "CTRL", "ALT", "BACKSPACE"),
                    current = current,
                    onPick = onPick,
                )
                TagSection(
                    title = "字母",
                    tags = ('A'..'Z').map { it.toString() },
                    current = current,
                    onPick = onPick,
                )
                TagSection(
                    title = "数字",
                    tags = (0..9).map { it.toString() },
                    current = current,
                    onPick = onPick,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun TagSection(
    title: String,
    tags: List<String>,
    current: String?,
    onPick: (String) -> Unit,
) {
    HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
    )
    tags.forEach { tag ->
        ListItem(
            headlineContent = { Text(GamepadMapping.tagLabel(tag)) },
            trailingContent = { if (tag == current) Text("当前") },
            modifier = Modifier.clickable { onPick(tag) },
        )
    }
}
