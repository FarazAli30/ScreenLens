package app.screenlens

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageView
import android.widget.Toast
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.abs

/** Compose outside an Activity needs its own lifecycle. */
private class OverlayOwner : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry
    init {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }
    fun destroy() { registry.currentState = Lifecycle.State.DESTROYED }
}

class LensService : AccessibilityService() {
    companion object {
        var instance: LensService? = null
            private set
    }

    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var panel: Pair<View, OverlayOwner>? = null
    private var button: View? = null

    override fun onServiceConnected() {
        instance = this
        refreshButton()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hidePanel()
        closeLens()
        removeButton()
        instance = null
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun params(w: Int, h: Int) = LayoutParams(
        w, h, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
    )

    fun showPanel() {
        if (panel != null) return
        val owner = OverlayOwner()
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            val plugins = Plugins.list(this@LensService).filter { it.optBoolean("panel") }
            setContent { QuickPanel(::hidePanel, ::onTile, plugins) { openPlugins(it) } }
        }
        windows.addView(view, params(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        panel = view to owner
        button?.visibility = View.GONE
    }

    private fun openPlugins(id: String?) {
        hidePanel()
        startActivity(Intent(this, PluginsActivity::class.java).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun hidePanel() {
        val (view, owner) = panel ?: return
        windows.removeView(view)
        owner.destroy()
        panel = null
        button?.visibility = View.VISIBLE
    }

    private fun onTile(tile: PanelItem) {
        hidePanel()
        if (tile == PanelItem.PLUGINS) {
            openPlugins(null)
        } else if (tile == PanelItem.COPY) {
            capture()
        } else if (tile == PanelItem.FILES || tile == PanelItem.CONVERT) {
            startActivity(Intent(this, FilesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (tile == PanelItem.FLOAT) {
            val prefs = getSharedPreferences("ui", MODE_PRIVATE)
            prefs.edit().putBoolean("float", !prefs.getBoolean("float", true)).apply()
            refreshButton()
        } else {
            Toast.makeText(this, "${tile.label}: coming in phase ${tile.phase}", Toast.LENGTH_SHORT).show()
        }
    }

    private var lens: Pair<View, OverlayOwner>? = null
    private var capturing = false

    private fun capture() {
        if (capturing || lens != null) return
        capturing = true
        button?.visibility = View.GONE
        // Wait for the panel and button to leave the screen
        Handler(Looper.getMainLooper()).postDelayed({
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    val bitmap = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)!!
                        .copy(Bitmap.Config.ARGB_8888, false)
                    buffer.close()
                    showLens(bitmap)
                }
                override fun onFailure(errorCode: Int) {
                    capturing = false
                    button?.visibility = View.VISIBLE
                    Toast.makeText(this@LensService, "Capture failed ($errorCode)", Toast.LENGTH_LONG).show()
                }
            })
        }, 350)
    }

    private fun showLens(bitmap: Bitmap) {
        capturing = false
        val owner = OverlayOwner()
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent { LensScreen(bitmap, ::closeLens) }
        }
        val lp = params(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            flags = flags or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }
        windows.addView(view, lp)
        lens = view to owner
    }

    private fun closeLens() {
        val (view, owner) = lens ?: return
        windows.removeView(view)
        owner.destroy()
        lens = null
        button?.visibility = View.VISIBLE
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        closeLens() // a frozen frame no longer matches after rotation
    }

    private fun removeButton() {
        button?.let { windows.removeView(it) }
        button = null
    }

    fun refreshButton() {
        removeButton()
        if (!getSharedPreferences("ui", MODE_PRIVATE).getBoolean("float", true)) return
        val d = resources.displayMetrics.density
        val size = (52 * d).toInt()
        val lp = params(size, size).apply {
            gravity = Gravity.TOP or Gravity.START
            y = (240 * d).toInt()
        }
        val view = ImageView(this).apply {
            setImageResource(R.drawable.ic_lens)
            contentDescription = "Open ScreenLens panel"
            setPadding(size / 4, size / 4, size / 4, size / 4)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xCC333344.toInt())
            }
            setOnClickListener { showPanel() }
        }
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        val fade = Runnable { view.animate().alpha(0.3f).setDuration(300).start() }
        view.postDelayed(fade, 2500)
        view.setOnTouchListener { v, e ->
            v.removeCallbacks(fade)
            v.animate().cancel()
            v.alpha = 1f
            if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) v.postDelayed(fade, 2500)
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; dragged = false
                }
                MotionEvent.ACTION_MOVE -> {
                    dragged = dragged || abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop
                    if (dragged) {
                        lp.x = startX + (e.rawX - downX).toInt()
                        lp.y = startY + (e.rawY - downY).toInt()
                        windows.updateViewLayout(v, lp)
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragged) v.performClick()
            }
            true
        }
        windows.addView(view, lp)
        button = view
    }
}
