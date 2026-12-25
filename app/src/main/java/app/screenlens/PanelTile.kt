package app.screenlens

import android.accessibilityservice.AccessibilityService
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.TileService

class PanelTile : TileService() {
    @Suppress("DEPRECATION")
    override fun onClick() {
        val service = LensService.instance
        if (service != null) {
            // Close the notification shade first
            service.performGlobalAction(
                if (Build.VERSION.SDK_INT >= 31) AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE
                else AccessibilityService.GLOBAL_ACTION_BACK
            )
            Handler(Looper.getMainLooper()).postDelayed({ service.showPanel() }, 300)
            return
        }
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            startActivityAndCollapse(intent)
        }
    }
}
