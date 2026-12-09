package rs.ruffle

import android.content.pm.PackageManager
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
import rs.ruffle.games.CatalogRepository
import rs.ruffle.games.CatalogSources
import rs.ruffle.games.CoverCache
import rs.ruffle.games.Preferences

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var orientation by remember { mutableStateOf(Preferences.orientation(context)) }
    var showOrientation by remember { mutableStateOf(false) }

    var sources by remember { mutableStateOf(CatalogSources.list(context)) }
    var activeId by remember { mutableStateOf(CatalogSources.active(context).id) }
    var showAddSource by remember { mutableStateOf(false) }

    var coverSize by remember { mutableStateOf(CoverCache.sizeBytes(context)) }
    var catalogSize by remember { mutableStateOf(CatalogRepository.cacheSize(context)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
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
        AddSourceDialog(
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
}

@Composable
private fun AddSourceDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val valid = url.trim().startsWith("http://") || url.trim().startsWith("https://")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加游戏库来源") },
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
            TextButton(enabled = valid, onClick = { onConfirm(name, url) }) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun orientationLabel(value: Int): String = when (value) {
    Preferences.ORIENTATION_LANDSCAPE -> "强制横屏"
    Preferences.ORIENTATION_PORTRAIT -> "强制竖屏"
    else -> "跟随系统"
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024f / 1024f)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024f)
    else -> "$bytes B"
}
