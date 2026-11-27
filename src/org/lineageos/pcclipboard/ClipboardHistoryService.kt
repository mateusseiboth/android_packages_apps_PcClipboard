package org.lineageos.pcclipboard

import android.app.Service
import android.content.ClipboardManager
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps every copy in the history. SystemUI binds it in the person's user while the desktop status
 * bar shows, which keeps it running; the app reads the clipboard in the background with
 * READ_CLIPBOARD_IN_BACKGROUND.
 */
class ClipboardHistoryService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var clipboard: ClipboardManager
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { recordCurrentClip() }

    override fun onCreate() {
        super.onCreate()
        clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.addPrimaryClipChangedListener(listener)
    }

    override fun onBind(intent: Intent): IBinder = Binder()

    override fun onDestroy() {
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
}
