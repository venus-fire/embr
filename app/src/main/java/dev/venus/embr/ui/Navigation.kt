package dev.venus.embr.ui

import androidx.compose.runtime.compositionLocalOf

/**
 * Opens a blog's timeline from anywhere it appears: a card's attribution, a
 * reblog generation, a note row, a header. Provided once at the home screen so
 * every nested component can call it without threading a callback through five
 * layers.
 */
val LocalOpenBlog = compositionLocalOf<(String) -> Unit> { {} }
