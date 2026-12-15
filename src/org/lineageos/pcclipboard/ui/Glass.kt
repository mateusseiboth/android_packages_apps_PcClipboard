package org.lineageos.pcclipboard.ui

import android.app.ActivityManager
import android.content.Context
import android.database.ContentObserver
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemProperties
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import java.util.function.Consumer
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The panel's frosted glass, the same as the PC's shade panels in SystemUI (frameworks/base
 * desktop/PcBarColors.kt: pcGlassColor with PcGlassSurface.PANEL, pcGlass, PcGlassBlurRadius; and
 * PcBarSettings.glass). Change both together.
 */

/** Settings > System > Taskbar > Transparency and blur, on when unset (SystemUI's PcBarSettings.UI_BLUR). */
private const val UI_BLUR = "pc_ui_blur"

private val BLUR_RADIUS = 48.dp

/** The palette's secondary tone and how see through it is, light and dark. */
private val GLASS_TONES: Map<Boolean, Pair<Int, Float>> =
    mapOf(
        false to (android.R.color.system_accent2_50 to 0.70f),
        true to (android.R.color.system_accent2_900 to 0.65f),
    )

/** The frosted panel's color: translucent, over the blurred screen behind it. */
fun glassColor(context: Context, isDarkTheme: Boolean): Color {
    val (tone, alpha) = GLASS_TONES.getValue(isDarkTheme)
    return Color(context.getColor(tone)).copy(alpha = alpha)
}

/**
 * Whether the panel is frosted now: Transparency and blur on, and the system renders window blurs
 * (Reduce blur effects, battery saver and the thermal state pause them). Follows both live.
 */
@Composable
fun rememberGlass(): State<Boolean> {
    val context = LocalContext.current
    val glass = remember(context) { mutableStateOf(isGlass(context)) }
    DisposableEffect(context) {
        val windowManager = context.getSystemService(WindowManager::class.java)
        val blurListener = Consumer<Boolean> { glass.value = isGlass(context) }
        val settingObserver =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    glass.value = isGlass(context)
                }
            }
        windowManager.addCrossWindowBlurEnabledListener(context.mainExecutor, blurListener)
        context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(UI_BLUR), false, settingObserver)
        onDispose {
            windowManager.removeCrossWindowBlurEnabledListener(blurListener)
            context.contentResolver.unregisterContentObserver(settingObserver)
        }
    }
    return glass
}

// As SystemUI's PcBarSettings.glass: not on low end graphics, nor with SystemUI's blurs turned off.
private fun isGlass(context: Context): Boolean =
    Settings.Secure.getInt(context.contentResolver, UI_BLUR, 1) != 0 &&
        context.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled &&
        ActivityManager.isHighEndGfx() &&
        !SystemProperties.getBoolean("persist.sysui.disableBlur", false)

/**
 * Draws [color] behind the element in a rounded rectangle of [cornerRadius], with only the screen
 * behind that rectangle blurred: a background blur region of the window (BackgroundBlurDrawable).
 * The blur is as opaque as [alpha]: it follows the panel's fade, which the window's blur region
 * does not get from the layer the panel is drawn in.
 */
@Composable
fun Modifier.glass(color: Color, cornerRadius: Dp, alpha: () -> Float = { 1f }): Modifier {
    val view = LocalView.current
    val blur = remember(view) { GlassBlur(view) }
    DisposableEffect(blur) { onDispose { blur.release() } }
    val blurPx = with(LocalDensity.current) { BLUR_RADIUS.roundToPx() }
    return drawBehind {
        val radius = min(cornerRadius.toPx(), size.minDimension / 2f)
        val canvas = drawContext.canvas.nativeCanvas
        blur.draw(canvas, size.width.roundToInt(), size.height.roundToInt(), radius, blurPx, alpha())
        drawRoundRect(color = color, cornerRadius = CornerRadius(radius))
    }
}

/**
 * The blur region of the panel. It is made as soon as the window has a view root, before the
 * panel's first frame: a blur region reaches the screen only from the frame after the one that
 * made it, so one made while drawing left the panel's first frame unblurred (a flat flash).
 */
private class GlassBlur(private val view: View) {
    private var drawable: BackgroundBlurDrawable? = view.viewRootImpl?.createBackgroundBlurDrawable()

    fun draw(canvas: Canvas, width: Int, height: Int, cornerRadius: Float, blurPx: Int, alpha: Float) {
        val blur = drawable ?: view.viewRootImpl?.createBackgroundBlurDrawable()?.also { drawable = it }
        blur ?: return
        blur.setVisible(true, false)
        blur.setBlurRadius(blurPx)
        blur.setCornerRadius(cornerRadius)
        blur.alpha = (alpha.coerceIn(0f, 1f) * OPAQUE).roundToInt()
        blur.setBounds(0, 0, width, height)
        blur.draw(canvas)
    }

    fun release() {
        drawable?.setVisible(false, false)
        drawable = null
    }

    private companion object {
        const val OPAQUE = 255
    }
}
