package org.lineageos.pcclipboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.lineageos.pcclipboard.ui.PanelMotion
import org.lineageos.pcclipboard.ui.PanelScreen
import org.lineageos.pcclipboard.ui.PcClipboardTheme

/** The history next to the status bar's clipboard button: under it, or above it with the single bar at the bottom. */
class PanelActivity : ComponentActivity() {
    private val store by lazy { HistoryStore.get(this) }

    /** Whether the panel is out of its bar: it moves out when it opens and back in before it finishes. */
    private val isShown = mutableStateOf(false)
    private var isHiding = false

    /** Where the bar the panel opens from is ([PanelMotion]), set when the window is placed. */
    private var barSide = PanelMotion.NO_BAR

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No window transition in or out: the panel moves by itself (PanelMotion). SystemUI opens its
        // task with no animation too (ClipboardHistoryChip).
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        registerReceiver(closeReceiver, IntentFilter(ACTION_CLOSE_PANEL), STATUS_BAR_SERVICE, null, RECEIVER_EXPORTED)
        placeByStatusBarButton()
        setContent {
            PcClipboardTheme {
                val shown by
                    animateFloatAsState(
                        targetValue = if (isShown.value) 1f else 0f,
                        animationSpec = PanelMotion.spec,
                        label = "panel",
                        finishedListener = { if (it == 0f && isHiding) finishNow() },
                    )
                LaunchedEffect(Unit) { isShown.value = true }
                PanelScreen(
                    store = store,
                    onCopy = ::copyAndClose,
                    onRemove = { id -> lifecycleScope.launch { store.remove(id) } },
                    onClear = { lifecycleScope.launch { store.clear() } },
                    onLimitChange = { limit -> lifecycleScope.launch { store.setLimit(limit) } },
                    isFillingWindow = isInMultiWindowMode,
                    shown = { shown },
                    barSide = barSide,
                )
            }
        }
    }

    /**
     * Every close (the button, a click outside, Esc, a copy) first moves the panel back into its bar.
     * The motion runs on the window's frames, which stop while it is out of sight: then the activity
     * finishes right away, and it never waits longer than the motion.
     */
    override fun finish() {
        if (isHiding) return
        isHiding = true
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            finishNow()
            return
        }
        isShown.value = false
        window.decorView.postDelayed(::finishNow, PanelMotion.DURATION_MS + HIDE_GRACE_MS)
    }

    /**
     * Finishes with no window animation: the panel is already back in its bar. The override reaches
     * the task's close because SystemUI started the task with a task animation of its own (none).
     */
    @Suppress("DEPRECATION")
    private fun finishNow() {
        if (isFinishing) return
        super.finish()
        overridePendingTransition(0, 0)
    }

    /** The status bar's button while the panel shows: closes it, and answers so the button does not open it again. */
    private val closeReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                resultCode = RESULT_OK
                finish()
            }
        }

    override fun onDestroy() {
        unregisterReceiver(closeReceiver)
        super.onDestroy()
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

        /** How much longer than the closing motion the panel waits for it before it finishes anyway. */
        private const val HIDE_GRACE_MS = 200L
        private const val MARGIN_DP = 8
        private const val WIDTH_DP = 400

        /**
         * The clipboard button's right edge, and the status bar's bottom or, for the single bar at the
         * bottom of the screen, its top (SystemUI's ClipboardHistoryChip), in screen pixels.
         */
        const val EXTRA_ANCHOR_RIGHT = "anchor_right"
        const val EXTRA_ANCHOR_BOTTOM = "anchor_bottom"
        const val EXTRA_ANCHOR_TOP = "anchor_top"
        const val ACTION_CLOSE_PANEL = "org.lineageos.pcclipboard.action.CLOSE_PANEL"
        private const val STATUS_BAR_SERVICE = "android.permission.STATUS_BAR_SERVICE"
    }

    /**
     * On the desktop the status bar opens the panel as a window already under its button
     * (ClipboardHistoryChip gives its bounds), and the panel fills it. Elsewhere it places itself at
     * the button: under the status bar, or above the single bar (#124). Started some other way, at the
     * top end.
     */
    private fun placeByStatusBarButton() {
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
        val anchorTop = intent.getIntExtra(EXTRA_ANCHOR_TOP, -1)
        val isAboveBar = anchorTop >= 0
        barSide = if (isAboveBar) PanelMotion.BAR_BELOW else PanelMotion.BAR_ABOVE
        // With BOTTOM gravity, y is the distance from the screen's bottom edge.
        val screenHeight = windowManager.maximumWindowMetrics.bounds.height()
        window.setGravity((if (isAboveBar) Gravity.BOTTOM else Gravity.TOP) or Gravity.START)
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
        window.attributes =
            window.attributes.apply {
                // Display coordinates: the window manager does not push it below the system bars.
                fitInsetsTypes = 0
                x = (anchorRight - width).coerceIn(margin, maxOf(margin, metrics.widthPixels - width - margin))
                y = if (isAboveBar) screenHeight - anchorTop + margin / 2 else anchorBottom + margin / 2
                this.width = width
                height = WindowManager.LayoutParams.WRAP_CONTENT
            }
    }
}
