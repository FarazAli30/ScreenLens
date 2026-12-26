package app.screenlens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

@Composable
fun SetupDialog(close: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    var float by remember { mutableStateOf(prefs.getBoolean("float", true)) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Setup") },
        text = {
            Column {
                Text("Turn on ScreenLens in Accessibility. If it is restricted, open App info, tap ⋮ and allow restricted settings. " +
                    "Then add the ScreenLens tile to Quick Settings.")
                TextButton({ context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Accessibility settings") }
                TextButton({
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")))
                }) { Text("App info") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Floating button", Modifier.weight(1f))
                    Switch(float, {
                        float = it
                        prefs.edit().putBoolean("float", it).apply()
                        LensService.instance?.refreshButton()
                    })
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Done") } },
    )
}
