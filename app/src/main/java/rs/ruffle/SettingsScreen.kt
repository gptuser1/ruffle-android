package rs.ruffle

import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rs.ruffle.games.CatalogRepository
import rs.ruffle.games.CatalogSource
import rs.ruffle.games.CatalogSources
import rs.ruffle.games.CoverCache
import rs.ruffle.games.GameRepository
import rs.ruffle.games.Preferences
import rs.ruffle.games.formatSize

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var orientation by remember { mutableStateOf(Preferences.orientation(context)) }
    var showOrientation by remember { mutableStateOf(false) }
    var allowExternal by remember { mutableStateOf(Preferences.allowExternalLinks(context)) }

    var sources by remember { mutableStateOf(CatalogSources.list(context)) }
    var activeId by remember { mutableStateOf(CatalogSources.active(context).id) }
    var showAddSource by remember { mutableStateOf(false) }
    var editingSource by remember { mutableStateOf<CatalogSource?>(null) }

    var storage by remember { mutableStateOf(Preferences.storage(context)) }
    var showStorage by remember { mutableStateOf(false) }
    var relocating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    var coverSize by remember { mutableStateOf(CoverCache.sizeBytes(context)) }
    var catalogSize by remember { mutableStateOf(CatalogRepository.cacheSize(context)) }

    var usage by remember { mutableStateOf<GameRepository.Usage?>(null) }
    LaunchedEffect(storage) {
        usage = withContext(Dispatchers.IO) { GameRepository.usage(context) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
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
            Text(
                "显示",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            ListItem(
                headlineContent = { Text("屏幕方向") },
                supportingContent = { Text(orientationLabel(orientation)) },
                modifier = Modifier.clickable { showOrientation = true },
            )

            HorizontalDivider()
            Text(
                "播放",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            ListItem(
                headlineContent = { Text("允许打开外部链接") },
                supportingContent = {
                    Text(
                        if (allowExternal) {
                            "游戏里的网址会在浏览器中打开，会暂时切出游戏"
                        } else {
                            "已拦截，游戏内的网址不会切出应用"
                        }
                    )
                },
                trailingContent = {
                    Switch(
                        checked = allowExternal,
                        onCheckedChange = {
                            allowExternal = it
                            Preferences.setAllowExternalLinks(context, it)
                        },
                    )
                },
                modifier = Modifier.clickable {
                    allowExternal = !allowExternal
                    Preferences.setAllowExternalLinks(context, allowExternal)
                },
            )

            HorizontalDivider()
            Text(
                "游戏库来源",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            Text(
                "进入「游戏库」时可以在这些来源之间切换。",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            sources.forEach { source ->
                ListItem(
                    headlineContent = { Text(source.name) },
                    supportingContent = {
                        Text(if (source.builtin) "随应用内置" else source.url, maxLines = 1)
                    },
                    trailingContent = {
                        Row {
                            if (source.id == activeId) Text("默认")
                            if (!source.builtin) {
                                TextButton(onClick = { editingSource = source }) { Text("编辑") }
                                TextButton(onClick = {
                                    CatalogSources.remove(context, source.id)
                                    sources = CatalogSources.list(context)
                                    activeId = CatalogSources.active(context).id
                                }) { Text("删除") }
                            }
                        }
                    },
                    modifier = Modifier.clickable {
                        CatalogSources.setActive(context, source.id)
                        activeId = source.id
                    },
                )
            }
            ListItem(
                headlineContent = { Text("添加来源") },
                supportingContent = { Text("填入一份清单 JSON 的地址") },
                modifier = Modifier.clickable { showAddSource = true },
            )

            HorizontalDivider()
            Text(
                "存储",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            ListItem(
                headlineContent = { Text("游戏占用") },
                supportingContent = {
                    val u = usage
                    Text(if (u == null) "统计中…" else "${u.games} 个游戏 · ${formatSize(u.bytes)}")
                },
            )
            ListItem(
                headlineContent = { Text("游戏存放位置") },
                supportingContent = {
                    Text(
                        storageLabel(storage) + " · " + GameRepository.baseDir(context).absolutePath + "/games",
                        maxLines = 1,
                    )
                },
                modifier = Modifier.clickable { showStorage = true },
            )
            ListItem(
                headlineContent = { Text("封面缓存") },
                supportingContent = { Text("${formatSize(coverSize)}，图片存在应用私有目录") },
                trailingContent = {
                    TextButton(
                        enabled = coverSize > 0,
                        onClick = {
                            CoverCache.clear(context)
                            coverSize = CoverCache.sizeBytes(context)
                        },
                    ) { Text("清理") }
                },
            )
            ListItem(
                headlineContent = { Text("清单缓存") },
                supportingContent = { Text("${formatSize(catalogSize)}，已下载的游戏库索引") },
                trailingContent = {
                    TextButton(
                        enabled = catalogSize > 0,
                        onClick = {
                            CatalogRepository.clearCache(context)
                            catalogSize = CatalogRepository.cacheSize(context)
                        },
                    ) { Text("清理") }
                },
            )

            HorizontalDivider()
            Text(
                "关于",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            val version = try {
                val p = context.packageManager.getPackageInfo(context.packageName, 0)
                "${p.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(p)})"
            } catch (e: PackageManager.NameNotFoundException) {
                "unknown"
            }
            ListItem(
                headlineContent = { Text("版本") },
                supportingContent = { Text(version) },
            )
            ListItem(
                headlineContent = { Text("引擎") },
                supportingContent = { Text("Ruffle") },
            )
        }
    }

    if (showOrientation) {
        AlertDialog(
            onDismissRequest = { showOrientation = false },
            title = { Text("屏幕方向") },
            text = {
                Column {
                    listOf(
                        Preferences.ORIENTATION_SYSTEM,
                        Preferences.ORIENTATION_LANDSCAPE,
                        Preferences.ORIENTATION_PORTRAIT,
                    ).forEach { value ->
                        ListItem(
                            headlineContent = { Text(orientationLabel(value)) },
                            leadingContent = {
                                RadioButton(
                                    selected = orientation == value,
                                    onClick = {
                                        orientation = value
                                        Preferences.setOrientation(context, value)
                                        showOrientation = false
                                    },
                                )
                            },
                            modifier = Modifier.clickable {
                                orientation = value
                                Preferences.setOrientation(context, value)
                                showOrientation = false
                            },
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showOrientation = false }) { Text("关闭") } },
        )
    }

    if (showAddSource) {
        SourceDialog(
            title = "添加游戏库来源",
            confirmLabel = "添加",
            onDismiss = { showAddSource = false },
            onConfirm = { name, url ->
                val added = CatalogSources.add(context, name, url)
                if (added != null) {
                    sources = CatalogSources.list(context)
                    showAddSource = false
                }
            },
        )
    }

    editingSource?.let { source ->
        SourceDialog(
            title = "编辑来源",
            confirmLabel = "保存",
            initialName = source.name,
            initialUrl = source.url,
            onDismiss = { editingSource = null },
            onConfirm = { name, url ->
                if (CatalogSources.update(context, source.id, name, url)) {
                    sources = CatalogSources.list(context)
                    editingSource = null
                }
            },
        )
    }

    fun chooseStorage(target: Int) {
        if (target == storage) {
            showStorage = false
            return
        }
        showStorage = false
        relocating = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { GameRepository.relocate(context, target) }
            relocating = false
            if (result.isSuccess) {
                storage = Preferences.storage(context)
            } else {
                Toast.makeText(
                    context,
                    "迁移失败：" + (result.exceptionOrNull()?.message ?: "未知错误"),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    if (showStorage) {
        AlertDialog(
            onDismissRequest = { if (!relocating) showStorage = false },
            title = { Text("游戏存放位置") },
            text = {
                Column {
                    listOf(
                        Preferences.STORAGE_INTERNAL to
                            ("内部存储" to "应用私有目录，卸载后一并删除"),
                        Preferences.STORAGE_EXTERNAL to
                            ("外部存储" to "Android/data 下，卸载后一并删除"),
                    ).forEach { (value, labels) ->
                        ListItem(
                            headlineContent = { Text(labels.first) },
                            supportingContent = { Text(labels.second) },
                            leadingContent = {
                                RadioButton(
                                    selected = storage == value,
                                    onClick = { chooseStorage(value) },
                                )
                            },
                            modifier = Modifier.clickable(enabled = !relocating) {
                                chooseStorage(value)
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "切换时先把游戏复制到新位置，全部成功后才删除旧文件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(enabled = !relocating, onClick = { showStorage = false }) {
                    Text(if (relocating) "正在迁移…" else "关闭")
                }
            },
        )
    }
}

@Composable
private fun SourceDialog(
    title: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
    initialName: String = "",
    initialUrl: String = "",
) {
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf(initialUrl) }
    val valid = url.trim().startsWith("http://") || url.trim().startsWith("https://")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称") },
                    placeholder = { Text("我的游戏库") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("清单地址") },
                    placeholder = { Text("https://example.com/catalog.json") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "格式见项目里的 docs/catalog-format.md",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onConfirm(name, url) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun storageLabel(value: Int): String = when (value) {
    Preferences.STORAGE_EXTERNAL -> "外部存储"
    else -> "内部存储"
}

private fun orientationLabel(value: Int): String = when (value) {
    Preferences.ORIENTATION_LANDSCAPE -> "强制横屏"
    Preferences.ORIENTATION_PORTRAIT -> "强制竖屏"
    else -> "跟随系统"
}
