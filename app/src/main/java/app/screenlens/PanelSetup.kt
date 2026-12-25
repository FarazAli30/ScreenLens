package app.screenlens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
fun PanelSetup() {
    val context = LocalContext.current
    Text("Quick panel setup", style = MaterialTheme.typography.titleMedium)
    Text("1. Open accessibility settings and turn on ScreenLens.\n" +
        "2. If it is blocked as restricted: open App info, tap ⋮, Allow restricted settings, then repeat step 1.\n" +
        "3. Edit Quick Settings and drag in the ScreenLens tile.")
    Button({ context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Accessibility settings") }
    OutlinedButton({
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")))
    }) { Text("App info") }
    Button({ context.startActivity(Intent(context, FilesActivity::class.java)) }) { Text("File manager") }
    Text("Speed checks", style = MaterialTheme.typography.titleMedium)
}
