package org.lineageos.pcclipboard

import android.app.Service
import android.content.ClipboardManager
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps every copy in the history, and shows its panel ([PanelWindow]). SystemUI binds it in the
 * person's user while the desktop status bar shows, which keeps it running; the app reads the
 * clipboard in the background with READ_CLIPBOARD_IN_BACKGROUND. The status bar's clipboard button
 * opens and closes the panel through the binding ([PanelToggle]).
 */
class ClipboardHistoryService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var clipboard: ClipboardManager
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { recordCurrentClip() }
    private var panel: PanelWindow? = null

    override fun onCreate() {
        super.onCreate()
        clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.addPrimaryClipChangedListener(listener)
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        panel?.remove()
        clipboard.removePrimaryClipChangedListener(listener)
        scope.cancel()
        super.onDestroy()
    }

    private fun recordCurrentClip() {
        val clip = clipboard.primaryClip ?: return
        val store = HistoryStore.get(this)
        scope.launch {
            ClipReader.read(this@ClipboardHistoryService, clip, store.imagesDir)?.let { store.record(it) }
        }
    }

    /** The button's click: closes the panel when it shows (or is closing), else opens it. Main thread. */
    private fun togglePanel(args: Bundle) {
        panel?.let {
            it.close()
            return
        }
        val displayId = args.getInt(PanelWindow.EXTRA_DISPLAY_ID)
        panel =
            PanelWindow(this, displayId, args) { closed -> if (panel === closed) panel = null }
                .also { it.show() }
    }

    /**
     * Only callers that may bind the service get here: it needs INTERACT_ACROSS_USERS (the
     * manifest). One way calls, so SystemUI never waits for the app.
     */
    private val binder =
        object : Binder(PanelToggle.DESCRIPTOR) {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code != PanelToggle.TRANSACTION_TOGGLE) return super.onTransact(code, data, reply, flags)
                data.enforceInterface(PanelToggle.DESCRIPTOR)
                val args = data.readBundle(javaClass.classLoader) ?: Bundle.EMPTY
                mainHandler.post { togglePanel(args) }
                return true
            }
        }

    /** The call SystemUI's ClipboardHistoryChip makes on the binding: it keeps a copy of these values. */
    object PanelToggle {
        const val DESCRIPTOR = "org.lineageos.pcclipboard.PanelToggle"
        const val TRANSACTION_TOGGLE = IBinder.FIRST_CALL_TRANSACTION
    }
}
