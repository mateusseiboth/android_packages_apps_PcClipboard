package org.lineageos.pcclipboard

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.lineageos.pcclipboard.ui.PanelScreen
import org.lineageos.pcclipboard.ui.PcClipboardTheme

/** The history under the status bar's clipboard button, at the top end of the screen. */
class PanelActivity : ComponentActivity() {
    private val store by lazy { HistoryStore.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        placeUnderStatusBar()
        setContent {
            PcClipboardTheme {
                PanelScreen(
                    store = store,
                    onCopy = ::copyAndClose,
                    onRemove = { id -> lifecycleScope.launch { store.remove(id) } },
                    onClear = { lifecycleScope.launch { store.clear() } },
                    onLimitChange = { limit -> lifecycleScope.launch { store.setLimit(limit) } },
                    isFillingWindow = isInMultiWindowMode,
                )
            }
        }
    }

    /**
     * Like the other status bar panels, it closes when something else gets the focus. A little
     * later: when that click was on the clipboard button, the button's start arrives meanwhile
     * ([onNewIntent]) and closes the panel instead of opening it again.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) window.decorView.postDelayed(::finish, CLOSE_DELAY_MS)
    }

    /** The clipboard button again while the panel shows: it closes, as a toggle. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        finish()
    }

    private fun copyAndClose(entry: ClipEntry) {
        ClipCopier.copy(this, entry)
        Toast.makeText(applicationContext, R.string.copied, Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        private const val CLOSE_DELAY_MS = 300L
        private const val MARGIN_DP = 8
        private const val WIDTH_DP = 400

        /** The clipboard button's right edge and the status bar's bottom (SystemUI's ClipboardHistoryChip). */
        const val EXTRA_ANCHOR_RIGHT = "anchor_right"
        const val EXTRA_ANCHOR_BOTTOM = "anchor_bottom"
    }

    /**
     * On the desktop the status bar opens the panel as a window already under its button
     * (ClipboardHistoryChip gives its bounds), and the panel fills it. Elsewhere it places itself at
     * the top end, under the status bar.
     */
    private fun placeUnderStatusBar() {
        if (isInMultiWindowMode) {
            window.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
            )
            return
        }
        val metrics = resources.displayMetrics
        val margin = (MARGIN_DP * metrics.density).toInt()
        val width = (WIDTH_DP * metrics.density).toInt()
        // The status bar's button gives its right edge and the bar's bottom, in display pixels; without
        // them (started some other way) the panel goes to the top end.
        val anchorRight = intent.getIntExtra(EXTRA_ANCHOR_RIGHT, metrics.widthPixels - margin)
        val anchorBottom = intent.getIntExtra(EXTRA_ANCHOR_BOTTOM, 0)
        window.setGravity(Gravity.TOP or Gravity.START)
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
        window.attributes =
            window.attributes.apply {
                // Display coordinates: the window manager does not push it below the system bars.
                fitInsetsTypes = 0
                x = (anchorRight - width).coerceIn(margin, maxOf(margin, metrics.widthPixels - width - margin))
                y = anchorBottom + margin / 2
                this.width = width
                height = WindowManager.LayoutParams.WRAP_CONTENT
            }
    }
}
