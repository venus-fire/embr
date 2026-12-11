package dev.venus.embr.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * A long-press hint. Icons that are not obvious say what they do when held, which
 * keeps the bars free of permanent labels and still explains the odd ones.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Hint(tip: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip {
                Text(tip, style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
            }
        },
        state = rememberTooltipState(),
        content = content,
    )
}
