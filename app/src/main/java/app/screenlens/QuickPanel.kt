package app.screenlens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

enum class PanelItem(val icon: Int, val label: String, val phase: Int) {
    COPY(R.drawable.ic_copy, "Copy text", 3), CONVERT(R.drawable.ic_convert, "Convert", 5), FILES(R.drawable.ic_files, "Files", 4), PLUGINS(R.drawable.ic_plugin, "Plugins", 7), FLOAT(R.drawable.ic_float, "Float button", 2), CLOSE(R.drawable.ic_close, "Close", 2)
}

@Composable
fun QuickPanel(
    close: () -> Unit, open: (PanelItem) -> Unit,
    plugins: List<org.json.JSONObject>, openPlugin: (String) -> Unit,
) {
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = close), Alignment.Center) {
            Surface(Modifier.padding(24.dp).widthIn(max = 360.dp).clickable {}, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(16.dp)) {
                    plugins.take(4).forEach { p ->
                        TextButton({ openPlugin(p.getString("id")) }, Modifier.fillMaxWidth()) { Text(p.getString("name")) }
                    }
                    PanelItem.entries.chunked(3).forEach { row ->
                        Row {
                            row.forEach { item ->
                                Column(
                                    Modifier.weight(1f).clickable { if (item == PanelItem.CLOSE) close() else open(item) }
                                        .padding(vertical = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Icon(painterResource(item.icon), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                                    Text(item.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
