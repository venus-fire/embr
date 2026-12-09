package dev.venus.ember

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Ember's palette, solid colours only. Text and background come from here so
 * nothing draws at the platform default, which is a dark grey that vanishes on
 * a near-black surface.
 */
private val EmberColors = darkColorScheme(
    primary = Color(0xFFFF5E1F),
    onPrimary = Color(0xFF1A0F08),
    background = Color(0xFF14141A),
    onBackground = Color(0xFFF2EBFF),
    surface = Color(0xFF14141A),
    onSurface = Color(0xFFF2EBFF),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = EmberColors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Placeholder()
                }
            }
        }
    }
}

/** Stand-in until the timeline exists: names the app on the screen it opens to. */
@Composable
private fun Placeholder() {
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Ember",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
    }
}
