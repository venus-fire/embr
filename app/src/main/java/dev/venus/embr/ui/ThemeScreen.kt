package dev.venus.embr.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.venus.embr.data.ThemeRole

/**
 * Appearance. Three independent controls, in the order they take effect: Material
 * You overrides everything, the palette is used when it is off, and per-blog
 * colours only decide whether a card borrows its accent from its author.
 */
@Composable
fun ThemeScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val settings = LocalSettings.current
    if (settings == null) {
        onBack()
        return
    }

    val materialYouAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var editing by remember { mutableStateOf<ThemeRole?>(null) }

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = "Appearance",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            Label("Colour")
            ToggleRow(
                title = "Per-blog colours",
                detail = "Cards take their accent from the blog that posted them. " +
                    "Off means every card uses your accent colour.",
                checked = settings.perBlogColors,
                onChange = { settings.perBlogColors = it },
            )
            ToggleRow(
                title = "Material You",
                detail = if (materialYouAvailable) {
                    "Uses the palette Android generates from your wallpaper. Overrides the " +
                        "colours below."
                } else {
                    "Needs Android 12 or newer; this phone is on Android " +
                        Build.VERSION.RELEASE + "."
                },
                checked = settings.materialYou && materialYouAvailable,
                enabled = materialYouAvailable,
                onChange = { settings.materialYou = it },
            )

            Spacer(Modifier.height(16.dp))
            Label("Custom palette")
            Text(
                text = if (settings.materialYou) {
                    "Material You is on, so these are not in use. Turn it off to use them."
                } else {
                    "Every colour the app draws comes from this list. Tap one to open the " +
                        "picker or type a hex code."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))

            for (role in ThemeRole.entries) {
                PaletteRow(
                    label = role.label,
                    hex = settings.hex(role),
                    colour = settings.color(role),
                    onClick = { editing = role },
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = { settings.customPalette = true }) {
                    Text(if (settings.customPalette) "Custom palette on" else "Use this palette")
                }
                TextButton(onClick = { settings.resetPalette() }) { Text("Reset to defaults") }
            }

            Spacer(Modifier.height(24.dp))
            Label("Preview")
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(settings.color(ThemeRole.SurfaceVariant))
                    .padding(14.dp),
            ) {
                Column {
                    Text(
                        text = "A card on this surface",
                        style = MaterialTheme.typography.bodyMedium,
                        color = settings.color(ThemeRole.OnBackground),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "#tag and muted text",
                        style = MaterialTheme.typography.labelSmall,
                        color = settings.color(ThemeRole.OnSurfaceVariant),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "accent",
                        style = MaterialTheme.typography.labelSmall,
                        color = settings.color(ThemeRole.Primary),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    val role = editing
    if (role != null) {
        ColorPickerDialog(
            title = role.label,
            initial = settings.color(role),
            onDismiss = { editing = null },
            onConfirm = { chosen ->
                settings.setColor(role, chosen)
                editing = null
            },
        )
    }
}

@Composable
private fun Label(text: String) {
    Column {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun ToggleRow(
    title: String,
    detail: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun PaletteRow(label: String, hex: String, colour: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(colour)
                .border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
        )
        Spacer(Modifier.size(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = hex,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
