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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

enum class PanelItem(val icon: String, val label: String, val phase: Int) {
    COPY("📋", "Copy text", 3), CONVERT("🔄", "Convert", 5), FILES("📁", "Files", 4),
    PLUGINS("🧩", "Plugins", 7), FLOAT("🔘", "Float button", 2), CLOSE("✖️", "Close", 2)
}

@Composable
fun QuickPanel(close: () -> Unit, open: (PanelItem) -> Unit) {
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = close), Alignment.Center) {
            Surface(Modifier.padding(24.dp).widthIn(max = 360.dp).clickable {}, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(16.dp)) {
                    PanelItem.entries.chunked(3).forEach { row ->
                        Row {
                            row.forEach { item ->
                                Column(
                                    Modifier.weight(1f).clickable { if (item == PanelItem.CLOSE) close() else open(item) }
                                        .padding(vertical = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(item.icon, style = MaterialTheme.typography.headlineMedium)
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
