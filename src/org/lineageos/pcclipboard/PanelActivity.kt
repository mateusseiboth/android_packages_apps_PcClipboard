package org.lineageos.pcclipboard

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.AbstractComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.launch
import org.lineageos.pcclipboard.ui.PanelMotion
import org.lineageos.pcclipboard.ui.PanelScreen
import org.lineageos.pcclipboard.ui.PcClipboardTheme

/**
 * The history next to the status bar's clipboard button: under it, or above it with the single bar
 * at the bottom. [ClipboardHistoryService] shows it when SystemUI's button asks.
 *
 * A window of its own over the apps (an application overlay, under the bars), not an activity: an
 * activity's task became the focused one, so the window in front lost the focus, its title bar went
 * inactive, and a maximized window's bar let go of the edge until the panel closed (#346). Like
 * SystemUI's popups it leaves the focus where it is, and takes the keyboard only once it is clicked
 * (Esc then closes it).
 */
class PanelWindow(
    service: Context,
    displayId: Int,
    private val anchors: Bundle,
    private val onClosed: (PanelWindow) -> Unit,
) {
    private val context: Context =
        service.createWindowContext(findDisplay(service, displayId), TYPE, null)
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val store = HistoryStore.get(context)
    private val owner = PanelOwner()

    /** Whether the panel is out of its bar: it moves out when it opens and back in before it goes. */
    private val isShown = mutableStateOf(false)
    private var isHiding = false
    private var isRemoved = false

    /** Where the bar the panel opens from is ([PanelMotion]). */
    private val barSide =
        if (anchors.getInt(EXTRA_ANCHOR_TOP, -1) >= 0) PanelMotion.BAR_BELOW else PanelMotion.BAR_ABOVE

    private val params = buildLayoutParams()
    private val view = PanelView()
    private val onBack = OnBackInvokedCallback { close() }

    fun show() {
        owner.start()
        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        windowManager.addView(view, params)
        view.findOnBackInvokedDispatcher()
            ?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, onBack)
    }

    /**
     * Every close (the button, a click outside, Esc, a copy) first moves the panel back into its bar.
     * The motion runs on the window's frames, which stop while it is out of sight: it never waits
     * longer than the motion.
     */
    fun close() {
        if (isHiding) return
        isHiding = true
        isShown.value = false
        view.postDelayed(::remove, PanelMotion.DURATION_MS + HIDE_GRACE_MS)
    }

    /** Takes the window away now, without the motion. */
    fun remove() {
        if (isRemoved) return
        isRemoved = true
        isHiding = true
        view.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(onBack)
        windowManager.removeViewImmediate(view)
        owner.destroy()
        onClosed(this)
    }

    private val hasKeyboard: Boolean
        get() = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0

    /** The keyboard comes to the panel once it is clicked: the app in front keeps it until then. */
    private fun takeKeyboard() {
        if (hasKeyboard || isRemoved) return
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        windowManager.updateViewLayout(view, params)
    }

    private fun copyAndClose(entry: ClipEntry) {
        ClipCopier.copy(context, entry)
        Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
        close()
    }

    @Composable
    private fun Panel() {
        PcClipboardTheme {
            val shown by
                animateFloatAsState(
                    targetValue = if (isShown.value) 1f else 0f,
                    animationSpec = PanelMotion.spec,
                    label = "panel",
                    finishedListener = { if (it == 0f && isHiding) remove() },
                )
            LaunchedEffect(Unit) { isShown.value = true }
            PanelScreen(
                store = store,
                onCopy = ::copyAndClose,
                onRemove = { id -> owner.lifecycleScope.launch { store.remove(id) } },
                onClear = { owner.lifecycleScope.launch { store.clear() } },
                onLimitChange = { limit -> owner.lifecycleScope.launch { store.setLimit(limit) } },
                shown = { shown },
                barSide = barSide,
            )
        }
    }

    /**
     * At the status bar's button (ClipboardHistoryChip gives its bounds): its right edge on the
     * button's, under the top bar, or above the single bar at the bottom of the screen (#124).
     * Without them, at the top end.
     */
    private fun buildLayoutParams(): WindowManager.LayoutParams {
        val density = context.resources.displayMetrics.density
        val margin = (MARGIN_DP * density).toInt()
        val width = (WIDTH_DP * density).toInt()
        val screen = windowManager.maximumWindowMetrics.bounds
        val anchorRight = anchors.getInt(EXTRA_ANCHOR_RIGHT, screen.width() - margin)
        val anchorBottom = anchors.getInt(EXTRA_ANCHOR_BOTTOM, 0)
        val anchorTop = anchors.getInt(EXTRA_ANCHOR_TOP, -1)
        val isAboveBar = anchorTop >= 0
        return WindowManager.LayoutParams(
                width,
                WindowManager.LayoutParams.WRAP_CONTENT,
                TYPE,
                FLAGS,
                PixelFormat.TRANSLUCENT,
            )
            .apply {
                title = "PcClipboard"
                // The system's own overlay (SYSTEM_APPLICATION_OVERLAY): no "displaying over other
                // apps" notification, and not hidden with the other apps' overlays.
                setSystemApplicationOverlay(true)
                // With BOTTOM gravity, y is the distance from the screen's bottom edge.
                gravity = (if (isAboveBar) Gravity.BOTTOM else Gravity.TOP) or Gravity.START
                // Display coordinates: the window manager does not push it off the system bars.
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                // The panel moves by itself (PanelMotion): the window has no animation.
                windowAnimations = 0
                x = (anchorRight - width).coerceIn(margin, maxOf(margin, screen.width() - width - margin))
                y = if (isAboveBar) screen.height() - anchorTop + margin / 2 else anchorBottom + margin / 2
            }
    }

    /** The panel's window: closes on a click outside it, and on Esc once it has the keyboard. */
    private inner class PanelView : AbstractComposeView(context) {
        @Composable
        override fun Content() = Panel()

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> {
                    close()
                    return true
                }
                MotionEvent.ACTION_DOWN -> takeKeyboard()
            }
            return super.dispatchTouchEvent(event)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode !in CLOSE_KEYS) return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP) close()
            return true
        }

        /** Like the other bar popups, it closes once the keyboard it took goes somewhere else. */
        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (!hasWindowFocus && hasKeyboard) close()
        }
    }

    /** What Compose needs from a window that belongs to no activity. */
    private class PanelOwner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle
            get() = registry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedState.savedStateRegistry

        fun start() {
            savedState.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    companion object {
        /** Over the apps and under the bars, so it comes out from under its bar. */
        private const val TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

        /**
         * Not focusable until clicked ([takeKeyboard]), and told about every click outside it, which
         * goes on to the window under it.
         */
        private const val FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

        /** Esc, and Back where the back callback does not take it. */
        private val CLOSE_KEYS = setOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK)

        /** How much longer than the closing motion the panel waits for it before it goes anyway. */
        private const val HIDE_GRACE_MS = 200L
        private const val MARGIN_DP = 8
        private const val WIDTH_DP = 400

        /**
         * What SystemUI's ClipboardHistoryChip sends: the display, the clipboard button's right edge,
         * and the status bar's bottom or, for the single bar at the bottom of the screen, its top, in
         * screen pixels. ClipboardHistoryChip keeps a copy of these names.
         */
        const val EXTRA_DISPLAY_ID = "display_id"
        const val EXTRA_ANCHOR_RIGHT = "anchor_right"
        const val EXTRA_ANCHOR_BOTTOM = "anchor_bottom"
        const val EXTRA_ANCHOR_TOP = "anchor_top"

        private fun findDisplay(context: Context, displayId: Int): Display {
            val displays = context.getSystemService(DisplayManager::class.java)
            return displays.getDisplay(displayId) ?: displays.getDisplay(Display.DEFAULT_DISPLAY)
        }
    }
}
