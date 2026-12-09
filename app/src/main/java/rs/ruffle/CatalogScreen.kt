package rs.ruffle

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import rs.ruffle.games.CatalogRepository
import rs.ruffle.games.CatalogSource
import rs.ruffle.games.CatalogSources
import rs.ruffle.games.GameDownloader
import rs.ruffle.games.GameRepository
import rs.ruffle.games.rememberCover

/**
 * Browsable list of archived Flash games.
 *
 * The index comes from one [CatalogSource]; switching sources re-reads the
 * cached copy and refreshes in the background. Tapping a card downloads only
 * that one game.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    onBack: () -> Unit,
    onLaunch: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val main = remember { Handler(Looper.getMainLooper()) }

    var sources by remember { mutableStateOf(CatalogSources.list(context)) }
    var source by remember { mutableStateOf(CatalogSources.active(context)) }
    var catalog by remember { mutableStateOf(CatalogRepository.load(context, source)) }
    var installed by remember { mutableStateOf(installedMap(context)) }
    var category by remember { mutableStateOf<String?>(null) }
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var stage by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var sourceMenu by remember { mutableStateOf(false) }

    val visible = remember(catalog, category) {
        val all = catalog?.games.orEmpty()
        if (category == null) all else all.filter { it.category == category }
    }

    fun refresh(target: CatalogSource = source) {
        if (refreshing) return
        refreshing = true
        message = null
        scope.launch {
            val fresh = CatalogRepository.refresh(context, target)
            main.post {
                refreshing = false
                if (target.id == source.id) {
                    if (fresh != null) {
                        catalog = fresh
                        category = null
                        message = "已加载 ${fresh.games.size} 个游戏"
                    } else {
                        message = "刷新失败，仍使用本地缓存"
                    }
                }
            }
        }
    }

    fun switchTo(target: CatalogSource) {
        CatalogSources.setActive(context, target.id)
        source = target
        category = null
        message = null
        catalog = CatalogRepository.load(context, target)
        if (catalog == null) refresh(target)
    }

    LaunchedEffect(Unit) {
        sources = CatalogSources.list(context)
        if (catalog == null) refresh()
    }

    fun startDownload(entry: CatalogRepository.Entry) {
        if (downloadingId != null) return
        downloadingId = entry.id
        message = null
        progress = 0f
        stage = "准备中"
        scope.launch {
            val result = GameDownloader.install(
                context = context,
                swfUrl = entry.swf,
                referer = entry.page ?: "https://www.4399.com/",
                name = entry.name,
                coverUrl = entry.cover,
                declaredRemotes = entry.remotes,
            ) { s ->
                main.post {
                    stage = s.label
                    progress = s.progress
                }
            }
            main.post {
                downloadingId = null
                result.onSuccess {
                    installed = installedMap(context)
                    message = "《${entry.name}》已安装"
                }.onFailure {
                    message = it.message ?: "下载失败"
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("游戏库") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("返回") }
                },
                actions = {
                    Box {
                        TextButton(onClick = { sourceMenu = true }) {
                            Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(
                            expanded = sourceMenu,
                            onDismissRequest = { sourceMenu = false },
                        ) {
                            sources.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(if (s.id == source.id) "${s.name}（当前）" else s.name) },
                                    onClick = {
                                        sourceMenu = false
                                        if (s.id != source.id) switchTo(s)
                                    },
                                )
                            }
                        }
                    }
                    TextButton(
                        enabled = !refreshing,
                        onClick = { refresh() },
                    ) { Text(if (refreshing) "刷新中" else "刷新") }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    CategoryChip("全部", category == null) { category = null }
                }
                rowItems(catalog?.categories.orEmpty()) { c ->
                    CategoryChip(c, category == c) { category = c }
                }
            }

            if (downloadingId != null) {
                Column(Modifier.padding(horizontal = 12.dp)) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(stage, style = MaterialTheme.typography.bodySmall)
                }
            }

            message?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            if (visible.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (refreshing) "正在加载清单" else "这个来源里还没有游戏，试试刷新")
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 140.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    gridItems(visible, key = { it.id }) { entry ->
                        CatalogCard(
                            entry = entry,
                            installedId = installed[entry.swf],
                            busy = downloadingId == entry.id,
                            progress = if (downloadingId == entry.id) progress else 0f,
                            onDownload = { startDownload(entry) },
                            onPlay = { installed[entry.swf]?.let { id -> onLaunch(id) } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun CatalogCard(
    entry: CatalogRepository.Entry,
    installedId: String?,
    busy: Boolean,
    progress: Float,
    onDownload: () -> Unit,
    onPlay: () -> Unit,
) {
    val bmp = rememberCover(entry.cover)

    Card(shape = RoundedCornerShape(12.dp)) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        entry.name.take(1),
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                    )
                }
                if (busy) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(),
                    )
                }
            }

            Text(
                entry.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(Modifier.fillMaxWidth().height(42.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(enabled = !busy) {
                            if (installedId != null) onPlay() else onDownload()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            installedId != null -> "启动"
                            busy -> "下载中"
                            else -> "下载"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Box(
                    Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        entry.category.ifBlank { "其他" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** SWF URL -> installed game id, so the grid never touches the filesystem per card. */
private fun installedMap(context: Context): Map<String, String> =
    GameRepository.list(context)
        .mapNotNull { pkg -> pkg.sourceUrl?.let { it to pkg.id } }
        .toMap()
