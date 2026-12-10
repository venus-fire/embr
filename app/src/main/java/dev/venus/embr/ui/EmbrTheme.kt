package dev.venus.embr.ui

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import dev.venus.embr.data.AppSettings

val LocalSettings = compositionLocalOf<AppSettings?> { null }

/**
 * Whether cards take their accent from the blog that posted them. The setting
 * lives in [AppSettings]; this local is how a card deep in the tree reads it
 * without threading a parameter through every screen.
 */
val LocalPerBlogColors = compositionLocalOf { true }

/**
 * The app theme. Material You wins when it is switched on and the phone has it;
 * otherwise the theme is the palette from settings, which starts as the original
 * Embr colors.
 */
@Composable
fun EmbrTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val materialYouAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val scheme = if (settings.materialYou && materialYouAvailable) {
        dynamicDarkColorScheme(context)
    } else {
        settings.scheme()
    }

    // Type size is a density multiplier, so every text style scales with the
    // setting without any screen knowing about it.
    val base = LocalDensity.current
    val scaled = androidx.compose.ui.unit.Density(
        density = base.density,
        fontScale = base.fontScale * settings.fontScale,
    )

    CompositionLocalProvider(
        LocalSettings provides settings,
        LocalPerBlogColors provides settings.perBlogColors,
        LocalDensity provides scaled,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
