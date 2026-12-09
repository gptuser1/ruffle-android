package rs.ruffle

import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import rs.ruffle.games.Preferences

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var orientation by remember { mutableStateOf(Preferences.orientation(context)) }
    var fullscreen by remember { mutableStateOf(Preferences.fullscreen(context)) }
    var showOrientation by remember { mutableStateOf(false) }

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
            Text("显示", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            ListItem(
                headlineContent = { Text("屏幕方向") },
                supportingContent = { Text(orientationLabel(orientation)) },
                modifier = Modifier.clickable { showOrientation = true },
            )
            ListItem(
                headlineContent = { Text("全屏") },
                trailingContent = {
                    Switch(
                        checked = fullscreen,
                        onCheckedChange = {
                            fullscreen = it
                            Preferences.setFullscreen(context, it)
                        },
                    )
                },
            )

            HorizontalDivider()
            Text("关于", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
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
}

private fun orientationLabel(value: Int): String = when (value) {
    Preferences.ORIENTATION_LANDSCAPE -> "强制横屏"
    Preferences.ORIENTATION_PORTRAIT -> "强制竖屏"
    else -> "跟随系统"
}
