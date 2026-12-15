package org.lineageos.pcclipboard.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.lineageos.pcclipboard.ClipEntry
import org.lineageos.pcclipboard.ClipKind
import org.lineageos.pcclipboard.HistoryStore
import org.lineageos.pcclipboard.R

/** Thumbnails are decoded about this wide, in pixels. */
private const val THUMBNAIL_WIDTH = 720

private val PANEL_CORNER_RADIUS = 20.dp

/** The cards on the frosted panel: the text color, see through, as the pills on SystemUI's frosted bars. */
private const val GLASS_CARD_ALPHA = 0x14 / 255f

/**
 * How the panel opens from its bar and closes back into it, like the PC's other panels: SystemUI's
 * PcPanelMotion (frameworks/base ToQuickActionsTransition.kt, the notification and quick settings
 * panels' duration and curve) and Launcher3's Start menu on the desktop. Change them together.
 */
object PanelMotion {
    const val DURATION_MS = 300

    /** How far from its place the panel starts, toward the bar, and fully see through. */
    val DISTANCE = 48.dp

    val spec: AnimationSpec<Float> = tween(DURATION_MS, easing = FastOutSlowInEasing)

    /** [PanelScreen]'s barSide: the bar is above the panel (the top bar), below it (the single bar), or none. */
    const val BAR_ABOVE = -1f
    const val BAR_BELOW = 1f
    const val NO_BAR = 0f
}

@Composable
fun PanelScreen(
    store: HistoryStore,
    onCopy: (ClipEntry) -> Unit,
    onRemove: (Long) -> Unit,
    onClear: () -> Unit,
    onLimitChange: (Int) -> Unit,
    isFillingWindow: Boolean = false,
    shown: () -> Float = { 1f },
    barSide: Float = PanelMotion.NO_BAR,
) {
    val entries by store.entries.collectAsStateWithLifecycle()
    val limit by store.limit.collectAsStateWithLifecycle()
    var isShowingSettings by remember { mutableStateOf(false) }
    val isGlass by rememberGlass()
    val isDark = isSystemInDarkTheme()
    val colors = MaterialTheme.colorScheme
    // Frosted like the PC's shade panels with Transparency and blur on. No shadow on the glass: under
    // a see through panel it would darken the blurred screen; a thin edge keeps the panel apart.
    val frost =
        if (isGlass) Modifier.glass(glassColor(LocalContext.current, isDark), PANEL_CORNER_RADIUS, shown) else Modifier
    val cardColor = if (isGlass) colors.onSurface.copy(alpha = GLASS_CARD_ALPHA) else colors.surfaceContainerHighest
    val edge = colors.onSurface.copy(alpha = if (isDark) 0.08f else 0.06f)
    // Out of the bar while it fades in ([shown] going from 0 to 1), and back as it closes.
    val distancePx = with(LocalDensity.current) { PanelMotion.DISTANCE.toPx() }
    val motion =
        Modifier.graphicsLayer {
            val progress = shown()
            alpha = progress
            translationY = (1f - progress) * barSide * distancePx
        }

    Surface(
        shape = RoundedCornerShape(PANEL_CORNER_RADIUS),
        color = if (isGlass) Color.Transparent else colors.surfaceContainer,
        contentColor = colors.onSurface,
        tonalElevation = 3.dp,
        // In its own desktop window the window manager draws the shadow, around the whole window.
        shadowElevation = if (isFillingWindow || isGlass) 0.dp else 8.dp,
        border = if (isGlass) BorderStroke(1.dp, edge) else null,
        modifier = (if (isFillingWindow) Modifier.fillMaxSize() else Modifier.fillMaxWidth()).then(motion).then(frost),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Header(
                isShowingSettings = isShowingSettings,
                hasEntries = entries.isNotEmpty(),
                onToggleSettings = { isShowingSettings = !isShowingSettings },
                onClear = onClear,
            )
            when {
                isShowingSettings -> SettingsPage(limit = limit, onLimitChange = onLimitChange)
                entries.isEmpty() -> EmptyPage()
                else -> HistoryList(store, entries, cardColor, onCopy, onRemove)
            }
        }
    }
}

@Composable
private fun Header(
    isShowingSettings: Boolean,
    hasEntries: Boolean,
    onToggleSettings: () -> Unit,
    onClear: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        if (isShowingSettings) {
            IconButton(onClick = onToggleSettings) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
        }
        Text(
            text = stringResource(if (isShowingSettings) R.string.settings else R.string.panel_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        if (!isShowingSettings) {
            if (hasEntries) {
                TextButton(onClick = onClear) { Text(stringResource(R.string.clear_all)) }
            }
            IconButton(onClick = onToggleSettings) {
                Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
            }
        }
    }
}

@Composable
private fun EmptyPage() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp),
    ) {
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(R.string.empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun HistoryList(
    store: HistoryStore,
    entries: List<ClipEntry>,
    cardColor: Color,
    onCopy: (ClipEntry) -> Unit,
    onRemove: (Long) -> Unit,
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.heightIn(max = 560.dp).padding(top = 4.dp),
    ) {
        items(entries, key = { it.id }) { entry ->
            EntryCard(store, entry, cardColor, onCopy = { onCopy(entry) }, onRemove = { onRemove(entry.id) })
        }
    }
}

@Composable
private fun EntryCard(
    store: HistoryStore,
    entry: ClipEntry,
    color: Color,
    onCopy: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = color,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onCopy),
    ) {
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
            Column(modifier = Modifier.weight(1f).padding(top = 4.dp)) {
                ENTRY_CONTENT.getValue(entry.kind)(store, entry)
                Text(
                    text = DateUtils.getRelativeTimeSpanString(entry.copiedAt).toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.remove))
            }
        }
    }
}

private val ENTRY_CONTENT: Map<ClipKind, @Composable (HistoryStore, ClipEntry) -> Unit> =
    mapOf(
        ClipKind.TEXT to { _, entry -> TextContent(entry) },
        ClipKind.IMAGE to { store, entry -> ImageContent(store, entry) },
    )

@Composable
private fun TextContent(entry: ClipEntry) {
    Text(
        text = entry.text.trim(),
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ImageContent(store: HistoryStore, entry: ClipEntry) {
    val bitmap by produceState<Bitmap?>(initialValue = null, entry.imageFile) {
        value = withContext(Dispatchers.IO) { decodeThumbnail(File(store.imagesDir, entry.imageFile!!)) }
    }
    val image = bitmap
    if (image == null) {
        Text(stringResource(R.string.image), style = MaterialTheme.typography.bodyMedium)
        return
    }
    Box(modifier = Modifier.clip(RoundedCornerShape(8.dp))) {
        Image(
            bitmap = image.asImageBitmap(),
            contentDescription = stringResource(R.string.image),
            contentScale = ContentScale.Fit,
            modifier = Modifier.heightIn(max = 160.dp),
        )
    }
}

private fun decodeThumbnail(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= THUMBNAIL_WIDTH) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

@Composable
private fun SettingsPage(limit: Int, onLimitChange: (Int) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.history_size), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(R.string.history_size_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HistoryStore.LIMITS.forEach { option ->
                FilterChip(
                    selected = option == limit,
                    onClick = { onLimitChange(option) },
                    label = { Text(stringResource(R.string.history_size_items, option)) },
                )
            }
        }
    }
}
