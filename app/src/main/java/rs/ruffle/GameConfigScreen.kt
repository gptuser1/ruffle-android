package rs.ruffle

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rs.ruffle.games.GameRepository
import rs.ruffle.games.formatSize
import rs.ruffle.input.GamepadMapping
import rs.ruffle.input.GamepadMappingStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameConfigScreen(
    gameId: String,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    onOpenSaves: () -> Unit,
) {
    val context = LocalContext.current
    var game by remember { mutableStateOf(GameRepository.get(context, gameId)) }
    var mapping by remember { mutableStateOf(GamepadMappingStore.load(context, "game:$gameId")) }
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var roleToEdit by remember { mutableStateOf<GamepadMapping.Role?>(null) }
    var sizeBytes by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(gameId) {
        sizeBytes = withContext(Dispatchers.IO) { GameRepository.gameSize(context, gameId) }
    }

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
                actions = { TextButton(onClick = onBack) { Text("返回") } },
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
            ListItem(
                headlineContent = { Text("占用") },
                supportingContent = {
                    val size = sizeBytes
                    Text(if (size == null) "统计中…" else formatSize(size))
                },
            )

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
                headlineContent = { Text("编辑存档") },
                supportingContent = { Text("查看和修改游戏存档，保存前会自动备份") },
                modifier = Modifier.clickable(onClick = onOpenSaves),
            )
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
            current = mapping.tagsFor(role),
            onDismiss = { roleToEdit = null },
            onConfirm = { tags ->
                mapping = mapping.with(role, tags)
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

/** Letter rows in the order a real keyboard prints them. */
private val LETTER_ROWS = listOf(
    listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"),
    listOf("A", "S", "D", "F", "G", "H", "J", "K", "L"),
    listOf("Z", "X", "C", "V", "B", "N", "M"),
)

/**
 * A keyboard-shaped picker: tap keys to add them to the target, tap again to
 * remove. Several keys at once is a combination move, pressed and released
 * together by the router.
 */
@Composable
private fun TagPickerDialog(
    role: GamepadMapping.Role,
    current: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var picked by remember { mutableStateOf(current) }

    fun toggle(tag: String) {
        picked = if (tag in picked) picked - tag else picked + tag
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp),
        ) {
            Column(
                Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text("${role.display} 映射到", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (picked.isEmpty()) "不映射"
                    else picked.joinToString(" + ") { GamepadMapping.tagLabel(it) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(10.dp))

                LETTER_ROWS.forEachIndexed { index, row ->
                    Row(Modifier.fillMaxWidth()) {
                        val inset = when (index) {
                            1 -> 0.5f
                            2 -> 1.5f
                            else -> 0f
                        }
                        if (inset > 0f) Spacer(Modifier.weight(inset))
                        row.forEach { tag ->
                            KeyCap(tag, tag in picked, Modifier.weight(1f)) { toggle(tag) }
                        }
                        if (inset > 0f) Spacer(Modifier.weight(inset))
                    }
                }

                Row(Modifier.fillMaxWidth()) {
                    ((1..9).map { it.toString() } + "0").forEach { tag ->
                        KeyCap(tag, tag in picked, Modifier.weight(1f)) { toggle(tag) }
                    }
                }

                Row(Modifier.fillMaxWidth()) {
                    listOf("UP" to "↑", "DOWN" to "↓", "LEFT" to "←", "RIGHT" to "→")
                        .forEach { (tag, label) ->
                            KeyCap(label, tag in picked, Modifier.weight(1f)) { toggle(tag) }
                        }
                }

                Row(Modifier.fillMaxWidth()) {
                    KeyCap("空格", "SPACE" in picked, Modifier.weight(3f)) { toggle("SPACE") }
                    listOf("ENTER" to "↵", "ESC" to "Esc", "TAB" to "Tab")
                        .forEach { (tag, label) ->
                            KeyCap(label, tag in picked, Modifier.weight(1f)) { toggle(tag) }
                        }
                }

                Row(Modifier.fillMaxWidth()) {
                    listOf(
                        "SHIFT" to "⇧",
                        "CTRL" to "Ctrl",
                        "ALT" to "Alt",
                        "BACKSPACE" to "⌫",
                    ).forEach { (tag, label) ->
                        KeyCap(label, tag in picked, Modifier.weight(1f)) { toggle(tag) }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { picked = emptyList() }) { Text("不映射") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("取消") }
                    TextButton(onClick = { onConfirm(picked) }) { Text("确定") }
                }
            }
        }
    }
}

@Composable
private fun KeyCap(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val background = if (selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.surfaceVariant
    val foreground = if (selected) MaterialTheme.colorScheme.onPrimary
    else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .padding(2.dp)
            .height(36.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = foreground,
            maxLines = 1,
        )
    }
}
