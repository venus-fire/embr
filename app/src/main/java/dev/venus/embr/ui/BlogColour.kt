package dev.venus.embr.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import dev.venus.embr.data.BlogTheme
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The two colours a card takes from the blog that posted it. */
data class BlogColours(
    val accent: Color,
    val container: Color,
)

/**
 * Blog themes are only published on /blog/<name>/info, never on timeline or
 * dashboard posts, so the app asks once per blog and remembers the answer for
 * the life of the process.
 */
class BlogColourCache(private val api: TumblrApi) {
    private val themes = mutableStateMapOf<String, BlogTheme?>()

    fun themeOf(blog: String): BlogTheme? = themes[blog]

    suspend fun load(blogs: Collection<String>, session: Session? = null) {
        for (blog in blogs) {
            if (blog.isBlank() || themes.containsKey(blog)) continue
            themes[blog] = runCatching { api.blogInfo(blog, session).theme }.getOrNull()
        }
    }
}

/**
 * Turns a blog's own theme into something legible on Ember's dark surface.
 *
 * The blog's link colour is the accent, because that is the colour its author
 * picked to stand out against their own background, and the title colour is the
 * fallback. Both are then pushed to a luminance that reads on near-black, and
 * the card body is a solid mix of the accent into the card base rather than a
 * translucent tint, since Ember uses no transparency anywhere.
 */
@Composable
fun cardColours(blog: String, theme: BlogTheme?, base: Color): BlogColours? =
    if (LocalPerBlogColors.current) coloursFor(blog, theme, base) else null

/** The accent used for a single icon or dot, with the same toggle applied. */
@Composable
fun accentFor(blog: String, theme: BlogTheme?, base: Color): Color =
    if (LocalPerBlogColors.current) {
        coloursFor(blog, theme, base).accent
    } else {
        MaterialTheme.colorScheme.primary
    }

fun coloursFor(blog: String, theme: BlogTheme?, base: Color): BlogColours {
    val chosen = theme?.linkColor?.let(::parseBlogHex)
        ?: theme?.titleColor?.let(::parseBlogHex)
        ?: colourFromName(blog)
    val accent = legible(chosen)
    return BlogColours(accent = accent, container = mix(base, accent, 0.16f))
}

private fun parseBlogHex(value: String): Color? {
    val hex = value.trim().removePrefix("#")
    val expanded = when (hex.length) {
        3 -> hex.map { "$it$it" }.joinToString("")
        6 -> hex
        else -> return null
    }
    val number = expanded.toLongOrNull(16) ?: return null
    return Color(
        red = ((number shr 16) and 0xFF) / 255f,
        green = ((number shr 8) and 0xFF) / 255f,
        blue = (number and 0xFF) / 255f,
    )
}

/** Saturate, then lift, until the colour reads against a dark background. */
private fun legible(colour: Color): Color {
    val highest = max(colour.red, max(colour.green, colour.blue))
    val lowest = min(colour.red, min(colour.green, colour.blue))
    // A near-grey is somebody's "white" or "black" theme text, not a hue.
    if (highest - lowest < 0.10f) return Color(0.78f, 0.78f, 0.82f)

    val scale = if (highest > 0f) 1f / highest else 1f
    var red = (colour.red * scale).coerceIn(0f, 1f)
    var green = (colour.green * scale).coerceIn(0f, 1f)
    var blue = (colour.blue * scale).coerceIn(0f, 1f)

    var luminance = 0.2126f * red + 0.7152f * green + 0.0722f * blue
    if (luminance < 0.45f) {
        val lift = (0.45f - luminance) / (1f - luminance).coerceAtLeast(0.01f)
        red += (1f - red) * lift
        green += (1f - green) * lift
        blue += (1f - blue) * lift
        luminance = 0.2126f * red + 0.7152f * green + 0.0722f * blue
    }
    // Very light accents lose their hue on a dark card; pull them back down.
    if (luminance > 0.85f) {
        val drop = (luminance - 0.85f) / luminance
        red -= red * drop
        green -= green * drop
        blue -= blue * drop
    }
    return Color(red.coerceIn(0f, 1f), green.coerceIn(0f, 1f), blue.coerceIn(0f, 1f))
}

/** Stable colour for a blog with no theme set, so the same blog always matches. */
private fun colourFromName(name: String): Color {
    val hash = abs(name.hashCode())
    val hue = ((hash % 360).toFloat()) / 360f
    return hsl(hue, saturation = 0.55f, light = 0.62f)
}

private fun hsl(h: Float, saturation: Float, light: Float): Color {
    val c = (1f - abs(2f * light - 1f)) * saturation
    val x = c * (1f - abs((h * 6f) % 2f - 1f))
    val m = light - c / 2f
    val (r, g, b) = when {
        h < 1f / 6f -> Triple(c, x, 0f)
        h < 2f / 6f -> Triple(x, c, 0f)
        h < 3f / 6f -> Triple(0f, c, x)
        h < 4f / 6f -> Triple(0f, x, c)
        h < 5f / 6f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(r + m, g + m, b + m)
}

private fun mix(base: Color, accent: Color, weight: Float): Color = Color(
    red = base.red + (accent.red - base.red) * weight,
    green = base.green + (accent.green - base.green) * weight,
    blue = base.blue + (accent.blue - base.blue) * weight,
)
