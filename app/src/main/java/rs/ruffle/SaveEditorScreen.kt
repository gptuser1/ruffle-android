package rs.ruffle

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rs.ruffle.games.GameRepository
import rs.ruffle.games.formatSize
import rs.ruffle.saves.AmfValue
import rs.ruffle.saves.LsoCodec
import rs.ruffle.saves.LsoElement
import rs.ruffle.saves.LsoFile
import rs.ruffle.saves.SaveStore

private class OpenSave(
    val file: File,
    val lso: LsoFile,
    val size: Long,
    val modified: Long,
)

/** Reads and writes one value of the tree. */
private class NodeTarget(
    val get: () -> AmfValue,
    val update: (AmfValue) -> Unit,
)

private class TreeRow(
    val path: String,
    val label: String,
    val depth: Int,
    val value: AmfValue,
    val childCount: Int,
    val expanded: Boolean,
    val target: NodeTarget,
)

private class FlatNode(
    val path: String,
    val target: NodeTarget,
)

private class EditRequest(
    val label: String,
    val path: String,
    val target: NodeTarget,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveEditorScreen(
    gameId: String,
    token: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val savesDir = remember(gameId) { GameRepository.savesDir(context, gameId) }
    val relativePath = remember(token) { SaveRoute.decode(token) }
    val scope = rememberCoroutineScope()

    var opened by remember { mutableStateOf<OpenSave?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var dirty by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var hasBackup by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    var editing by remember { mutableStateOf<EditRequest?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    // Bumped for every in-memory edit so the list re-reads the model.
    var revision by remember { mutableStateOf(0) }
    // Bumped when the file on disk changed and has to be parsed again.
    var reloadKey by remember { mutableStateOf(0) }

    fun reloadFromDisk() {
        scope.launch {
            if (relativePath == null) {
                error = "存档路径无效"
                return@launch
            }
            val file = SaveStore.resolve(savesDir, relativePath)
            if (file == null || !file.isFile) {
                error = "存档不存在，可能已被删除"
                opened = null
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = SaveStore.read(file)
                    OpenSave(file, LsoCodec.parse(bytes), file.length(), file.lastModified())
                }
            }
            hasBackup = withContext(Dispatchers.IO) { SaveStore.hasBackup(file) }
            result
                .onSuccess { loaded ->
                    opened = loaded
                    error = null
                    dirty = false
                    expanded = initialExpanded(loaded.lso.elements)
                }
                .onFailure {
                    opened = null
                    error = it.message ?: "无法读取这个存档"
                }
        }
    }

    LaunchedEffect(relativePath, reloadKey) { reloadFromDisk() }

    fun saveNow() {
        val current = opened ?: return
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                SaveStore.save(current.file, LsoCodec.serialize(current.lso))
            }
            saving = false
            result
                .onSuccess {
                    dirty = false
                    hasBackup = withContext(Dispatchers.IO) { SaveStore.hasBackup(current.file) }
                    opened = OpenSave(
                        current.file,
                        current.lso,
                        current.file.length(),
                        current.file.lastModified(),
                    )
                    Toast.makeText(context, "已保存，原文件已备份为 .bak", Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    val message = it.message ?: "未知错误"
                    Toast.makeText(context, "保存失败：$message", Toast.LENGTH_LONG).show()
                }
        }
    }

    BackHandler(enabled = dirty) { confirmDiscard = true }

    val title = opened?.file?.name ?: relativePath?.substringAfterLast('/') ?: "存档"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    TextButton(
                        onClick = { saveNow() },
                        enabled = dirty && opened != null && !saving,
                    ) { Text(if (saving) "保存中" else "保存") }
                    TextButton(onClick = { if (dirty) confirmDiscard = true else onBack() }) {
                        Text("返回")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            val current = opened
            if (current != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "大小 ${formatSize(current.size)} · 修改于 ${formatTime(current.modified)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (dirty) {
                            Text(
                                "有未保存的修改",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (hasBackup) {
                        TextButton(onClick = { confirmRestore = true }) { Text("恢复备份") }
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("搜索字段") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
            }

            when {
                error != null -> Column(Modifier.padding(16.dp)) {
                    Text(
                        error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (hasBackup) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { confirmRestore = true }) { Text("恢复备份") }
                    }
                }
                current == null -> Text("读取中…", modifier = Modifier.padding(16.dp))
                query.isNotBlank() -> {
                    val matches = remember(current, query, revision) {
                        flatRows(current.lso.elements)
                            .filter { it.path.contains(query, ignoreCase = true) }
                            .take(200)
                    }
                    if (matches.isEmpty()) {
                        Text("没有匹配的字段", modifier = Modifier.padding(16.dp))
                    } else {
                        LazyColumn(Modifier.weight(1f)) {
                            items(matches) { node ->
                                val value = node.target.get()
                                FlatRowItem(node.path, value) {
                                    if (isEditable(value)) {
                                        editing = EditRequest(node.path, node.path, node.target)
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    val rows = remember(current, expanded, revision) {
                        treeRows(current.lso.elements, expanded)
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        itemsIndexed(rows) { _, row ->
                            TreeRowItem(row) {
                                if (row.childCount > 0) {
                                    expanded = if (row.path in expanded) {
                                        expanded - row.path
                                    } else {
                                        expanded + row.path
                                    }
                                } else if (isEditable(row.value)) {
                                    editing = EditRequest(row.label, row.path, row.target)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { request ->
        EditValueDialog(
            request = request,
            onDismiss = { editing = null },
            onConfirm = { newValue ->
                request.target.update(newValue)
                editing = null
                dirty = true
                revision++
            },
        )
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("恢复备份") },
            text = { Text("用上次保存前自动生成的备份覆盖当前存档，未保存的修改会丢失。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    val current = opened ?: return@TextButton
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { SaveStore.restore(current.file) }
                        result
                            .onSuccess {
                                dirty = false
                                reloadKey++
                                Toast.makeText(context, "已恢复备份", Toast.LENGTH_SHORT).show()
                            }
                            .onFailure {
                                Toast.makeText(
                                    context,
                                    "恢复失败：${it.message ?: "未知错误"}",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                    }
                }) { Text("恢复") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("取消") } },
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("放弃修改？") },
            text = { Text("还有未保存的修改，返回会丢失这些改动。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    dirty = false
                    onBack()
                }) { Text("放弃") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("继续编辑") }
            },
        )
    }
}

@Composable
private fun TreeRowItem(row: TreeRow, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = (12 + row.depth * 16).dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (row.childCount > 0) (if (row.expanded) "▾" else "▸") else "",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(18.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                row.label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                summary(row.value),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (row.childCount == 0 && isEditable(row.value)) {
            Text(
                "编辑",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun FlatRowItem(path: String, value: AmfValue, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                path,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                summary(value),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isEditable(value)) {
            Text(
                "编辑",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun EditValueDialog(
    request: EditRequest,
    onDismiss: () -> Unit,
    onConfirm: (AmfValue) -> Unit,
) {
    when (val value = request.target.get()) {
        is AmfValue.AmfInt -> IntEditDialog(
            label = request.label,
            initial = value.value,
            onDismiss = onDismiss,
            onConfirm = { onConfirm(AmfValue.AmfInt(it)) },
        )
        is AmfValue.AmfDouble -> DoubleEditDialog(
            label = request.label,
            initial = value.value,
            onDismiss = onDismiss,
            onConfirm = { onConfirm(AmfValue.AmfDouble(it)) },
        )
        is AmfValue.AmfString -> StringEditDialog(
            label = request.label,
            initial = value.value,
            onDismiss = onDismiss,
            onConfirm = { onConfirm(AmfValue.AmfString(it)) },
        )
        is AmfValue.AmfBool -> BoolEditDialog(
            label = request.label,
            initial = value.value,
            onDismiss = onDismiss,
            onConfirm = { onConfirm(AmfValue.AmfBool(it)) },
        )
        else -> Unit
    }
}

@Composable
private fun IntEditDialog(
    label: String,
    initial: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial.toString()) }
    val parsed = text.trim().toLongOrNull()
    val valid = parsed != null && parsed >= Int.MIN_VALUE && parsed <= Int.MAX_VALUE
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("整数") },
                    singleLine = true,
                    isError = !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (!valid) {
                    Text(
                        "请输入 -2147483648 到 2147483647 之间的整数",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let { onConfirm(it.toInt()) } },
                enabled = valid,
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun DoubleEditDialog(
    label: String,
    initial: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(formatNumber(initial)) }
    val parsed = text.trim().toDoubleOrNull()
    val valid = parsed != null && parsed.isFinite()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("数值") },
                    singleLine = true,
                    isError = !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (!valid) {
                    Text(
                        "请输入有效的数字",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let { onConfirm(it) } },
                enabled = valid,
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun StringEditDialog(
    label: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("文本") },
                minLines = 2,
                maxLines = 4,
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun BoolEditDialog(
    label: String,
    initial: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit,
) {
    var checked by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (checked) "开启" else "关闭")
                Spacer(Modifier.width(16.dp))
                Switch(checked = checked, onCheckedChange = { checked = it })
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(checked) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun isEditable(value: AmfValue): Boolean = when (value) {
    is AmfValue.AmfInt, is AmfValue.AmfDouble, is AmfValue.AmfString, is AmfValue.AmfBool -> true
    else -> false
}

private fun childCount(value: AmfValue): Int = when (value) {
    is AmfValue.AmfObject -> value.sealed.size + value.dynamic.size
    is AmfValue.AmfArray -> value.items.size + value.assoc.size
    else -> 0
}

/** Opens a few levels of the tree so common fields are visible without tapping. */
private fun initialExpanded(elements: List<LsoElement>): Set<String> {
    val paths = LinkedHashSet<String>()

    fun visit(path: String, value: AmfValue, depth: Int) {
        if (depth > 3 || paths.size >= 80 || childCount(value) == 0) return
        paths.add(path)
        when (value) {
            is AmfValue.AmfObject -> {
                value.sealed.forEach { visit("$path.${it.name}", it.value, depth + 1) }
                value.dynamic.forEach { (key, child) -> visit("$path.$key", child, depth + 1) }
            }
            is AmfValue.AmfArray -> {
                value.items.forEachIndexed { index, child ->
                    visit("$path[$index]", child, depth + 1)
                }
                value.assoc.forEach { (key, child) -> visit("$path.$key", child, depth + 1) }
            }
            else -> Unit
        }
    }

    elements.forEach { visit(it.name, it.value, 0) }
    return paths
}

private fun treeRows(elements: List<LsoElement>, expanded: Set<String>): List<TreeRow> {
    val rows = ArrayList<TreeRow>()

    fun visit(path: String, label: String, depth: Int, value: AmfValue, target: NodeTarget) {
        val children = childCount(value)
        val isOpen = path in expanded
        rows.add(TreeRow(path, label, depth, value, children, isOpen, target))
        if (children == 0 || !isOpen) return
        when (value) {
            is AmfValue.AmfObject -> {
                value.sealed.forEach { member ->
                    visit(
                        "$path.${member.name}",
                        member.name,
                        depth + 1,
                        member.value,
                        NodeTarget({ member.value }, { member.value = it }),
                    )
                }
                value.dynamic.forEach { (key, child) ->
                    visit(
                        "$path.$key",
                        key,
                        depth + 1,
                        child,
                        NodeTarget(
                            { value.dynamic[key] ?: child },
                            { value.dynamic[key] = it },
                        ),
                    )
                }
            }
            is AmfValue.AmfArray -> {
                value.items.forEachIndexed { index, child ->
                    visit(
                        "$path[$index]",
                        "[$index]",
                        depth + 1,
                        child,
                        NodeTarget(
                            { value.items[index] },
                            { value.items[index] = it },
                        ),
                    )
                }
                value.assoc.forEach { (key, child) ->
                    visit(
                        "$path.$key",
                        key,
                        depth + 1,
                        child,
                        NodeTarget(
                            { value.assoc[key] ?: child },
                            { value.assoc[key] = it },
                        ),
                    )
                }
            }
            else -> Unit
        }
    }

    elements.forEach { element ->
        visit(
            element.name,
            element.name,
            0,
            element.value,
            NodeTarget({ element.value }, { element.value = it }),
        )
    }
    return rows
}

private fun flatRows(elements: List<LsoElement>): List<FlatNode> {
    val nodes = ArrayList<FlatNode>()

    fun visit(path: String, value: AmfValue, target: NodeTarget) {
        nodes.add(FlatNode(path, target))
        when (value) {
            is AmfValue.AmfObject -> {
                value.sealed.forEach { member ->
                    visit("$path.${member.name}", member.value,
                        NodeTarget({ member.value }, { member.value = it }))
                }
                value.dynamic.forEach { (key, child) ->
                    visit("$path.$key", child,
                        NodeTarget({ value.dynamic[key] ?: child }, { value.dynamic[key] = it }))
                }
            }
            is AmfValue.AmfArray -> {
                value.items.forEachIndexed { index, child ->
                    visit("$path[$index]", child,
                        NodeTarget({ value.items[index] }, { value.items[index] = it }))
                }
                value.assoc.forEach { (key, child) ->
                    visit("$path.$key", child,
                        NodeTarget({ value.assoc[key] ?: child }, { value.assoc[key] = it }))
                }
            }
            else -> Unit
        }
    }

    elements.forEach { element ->
        visit(element.name, element.value,
            NodeTarget({ element.value }, { element.value = it }))
    }
    return nodes
}

private fun summary(value: AmfValue): String = when (value) {
    is AmfValue.AmfInt -> "整数 · ${value.value}"
    is AmfValue.AmfDouble -> "浮点数 · ${formatNumber(value.value)}"
    is AmfValue.AmfString -> "文本 · ${value.value.take(60)}"
    is AmfValue.AmfBool -> "布尔 · ${if (value.value) "true" else "false"}"
    is AmfValue.AmfNull -> "空值"
    is AmfValue.AmfUndefined -> "未定义"
    is AmfValue.AmfDate -> "日期 · ${formatTime(value.millis.toLong())}"
    is AmfValue.AmfBytes -> "字节数组 · ${value.value.size} 字节"
    is AmfValue.AmfArray -> "数组 · ${value.items.size + value.assoc.size} 项"
    is AmfValue.AmfObject -> "对象 · ${childCount(value)} 个字段"
}

private fun formatNumber(value: Double): String =
    if (value == Math.floor(value) && Math.abs(value) < 1e15) {
        value.toLong().toString()
    } else {
        value.toString()
    }

private fun formatTime(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
