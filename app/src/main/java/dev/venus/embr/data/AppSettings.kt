package dev.venus.embr.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme

/**
 * The color roles the app actually uses. Every one of them is editable, and the
 * defaults reproduce the original palette so a fresh install looks the same as it
 * always did.
 */
enum class ThemeRole(val key: String, val label: String, val default: Long) {
    Background("background", "Background", 0xFF14141A),
    Surface("surface", "Top and bottom bars", 0xFF14141A),
    SurfaceVariant("surfaceVariant", "Cards and dividers", 0xFF1F1C28),
    Primary("primary", "Accent and links", 0xFFFF5E1F),
    OnBackground("onBackground", "Text", 0xFFF2EBFF),
    OnSurfaceVariant("onSurfaceVariant", "Muted text", 0xFFB9AECB),
}

/**
 * Settings that survive a restart. Held as Compose state so a toggle redraws the
 * app immediately rather than on the next launch.
 */
class AppSettings(context: Context) {

    private val prefs = context.getSharedPreferences("embr_settings", Context.MODE_PRIVATE)

    var perBlogColors: Boolean
        get() = perBlogColorsState.value
        set(value) {
            perBlogColorsState.value = value
            prefs.edit().putBoolean(KEY_PER_BLOG, value).apply()
        }

    var materialYou: Boolean
        get() = materialYouState.value
        set(value) {
            materialYouState.value = value
            prefs.edit().putBoolean(KEY_MATERIAL_YOU, value).apply()
        }

    var customPalette: Boolean
        get() = customPaletteState.value
        set(value) {
            customPaletteState.value = value
            prefs.edit().putBoolean(KEY_CUSTOM, value).apply()
        }

    /** Whether the dashboard hides posts this phone has already shown. */
    var hideSeenPosts: Boolean
        get() = hideSeenPostsState.value
        set(value) {
            hideSeenPostsState.value = value
            prefs.edit().putBoolean(KEY_HIDE_SEEN, value).apply()
        }

    /**
     * Largest the picture cache may grow, in megabytes. Zero means no limit. The
     * cache evicts its least recently used files once it passes this, which is the
     * oldest content going first.
     */
    var cacheLimitMb: Int
        get() = cacheLimitState.value
        set(value) {
            cacheLimitState.value = value
            prefs.edit().putInt(KEY_CACHE_LIMIT, value).apply()
        }

    /**
     * Whether the checks start again after the phone reboots. WorkManager jobs and
     * a foreground service both end with a restart, and without this the app has
     * to be opened before anything is checked again.
     */
    var startAtBoot: Boolean
        get() = startAtBootState.value
        set(value) {
            startAtBootState.value = value
            prefs.edit().putBoolean(KEY_START_AT_BOOT, value).apply()
        }

    /**
     * Tags hidden from every feed. Compared without case; a post carrying any of
     * them is dropped before it reaches the list.
     */
    val blockedTags: Set<String>
        get() = blockedTagsState.value

    fun addBlockedTag(tag: String) {
        val clean = tag.trim().trimStart('#').lowercase()
        if (clean.isEmpty()) return
        blockedTagsState.value = blockedTagsState.value + clean
        prefs.edit().putStringSet(KEY_BLOCKED_TAGS, blockedTagsState.value).apply()
    }

    fun removeBlockedTag(tag: String) {
        blockedTagsState.value = blockedTagsState.value - tag
        prefs.edit().putStringSet(KEY_BLOCKED_TAGS, blockedTagsState.value).apply()
    }

    /** Whether the app looks for a newer release. */
    var updatesEnabled: Boolean
        get() = updatesEnabledState.value
        set(value) {
            updatesEnabledState.value = value
            prefs.edit().putBoolean(KEY_UPDATES, value).apply()
        }

    /** Whether the worker checks the activity feed and posts notifications. */
    var backgroundChecks: Boolean
        get() = backgroundChecksState.value
        set(value) {
            backgroundChecksState.value = value
            prefs.edit().putBoolean(KEY_BACKGROUND, value).apply()
        }

    /** The newest activity id already seen, so a check only reports new items. */
    var lastActivityId: String
        get() = prefs.getString(KEY_LAST_ACTIVITY, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_LAST_ACTIVITY, value).apply()
        }

    /** Text size multiplier, 1.0 being the system default. */
    var fontScale: Float
        get() = fontScaleState.value
        set(value) {
            val clamped = value.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
            fontScaleState.value = clamped
            prefs.edit().putFloat(KEY_FONT_SCALE, clamped).apply()
        }

    /**
     * Whether the checks run from a foreground service, which is the only way to
     * check more often than every fifteen minutes. The cost is an ongoing
     * notification.
     */
    var continuousChecks: Boolean
        get() = continuousState.value
        set(value) {
            continuousState.value = value
            prefs.edit().putBoolean(KEY_CONTINUOUS, value).apply()
        }

    /**
     * Minutes between background checks. Android will not run periodic work more
     * often than fifteen, so that is the smallest offer.
     */
    var checkIntervalMinutes: Int
        get() = intervalState.value
        set(value) {
            val clamped = value.coerceIn(MIN_INTERVAL, MAX_INTERVAL)
            intervalState.value = clamped
            prefs.edit().putInt(KEY_INTERVAL, clamped).apply()
        }

    /** Unread conversations at the last check, so only new ones notify. */
    var lastUnreadMessages: Int
        get() = prefs.getInt(KEY_UNREAD, -1)
        set(value) {
            prefs.edit().putInt(KEY_UNREAD, value).apply()
        }

    /**
     * How long two taps may be apart and still count as a double tap, in
     * milliseconds. The platform's own value is fixed at 300 ms, which is too
     * quick for some hands.
     */
    var doubleTapWindowMs: Int
        get() = doubleTapWindowState.value
        set(value) {
            val clamped = value.coerceIn(MIN_DOUBLE_TAP_MS, MAX_DOUBLE_TAP_MS)
            doubleTapWindowState.value = clamped
            prefs.edit().putInt(KEY_DOUBLE_TAP, clamped).apply()
        }

    /** The version the user chose to skip, if any. */
    var skippedVersion: String
        get() = prefs.getString(KEY_SKIPPED, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_SKIPPED, value).apply()
            skippedVersionState.value = value
        }

    private val blockedTagsState = mutableStateOf(
        prefs.getStringSet(KEY_BLOCKED_TAGS, emptySet()).orEmpty().toSet(),
    )

    private val startAtBootState = mutableStateOf(prefs.getBoolean(KEY_START_AT_BOOT, false))

    private val cacheLimitState = mutableStateOf(prefs.getInt(KEY_CACHE_LIMIT, 0))

    private val hideSeenPostsState = mutableStateOf(prefs.getBoolean(KEY_HIDE_SEEN, false))

    private val backgroundChecksState = mutableStateOf(prefs.getBoolean(KEY_BACKGROUND, false))
    // Compose only re-runs a composable when state it read changes, so these two
    // need to be state, not a prefs read on every get.
    private val fontScaleState = mutableStateOf(
        prefs.getFloat(KEY_FONT_SCALE, 1f).coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE),
    )
    private val continuousState = mutableStateOf(prefs.getBoolean(KEY_CONTINUOUS, false))
    private val intervalState = mutableStateOf(
        prefs.getInt(KEY_INTERVAL, DEFAULT_INTERVAL).coerceIn(MIN_INTERVAL, MAX_INTERVAL),
    )
    private val doubleTapWindowState = mutableStateOf(
        prefs.getInt(KEY_DOUBLE_TAP, DEFAULT_DOUBLE_TAP_MS)
            .coerceIn(MIN_DOUBLE_TAP_MS, MAX_DOUBLE_TAP_MS),
    )
    private val updatesEnabledState = mutableStateOf(prefs.getBoolean(KEY_UPDATES, true))
    private val skippedVersionState = mutableStateOf(prefs.getString(KEY_SKIPPED, "").orEmpty())

    private val perBlogColorsState = mutableStateOf(prefs.getBoolean(KEY_PER_BLOG, true))
    private val materialYouState = mutableStateOf(prefs.getBoolean(KEY_MATERIAL_YOU, false))
    private val customPaletteState = mutableStateOf(prefs.getBoolean(KEY_CUSTOM, false))

    /** ARGB longs, one per role, so the picker can read them back as colors. */
    private val colors = mutableStateMapOf<String, Long>()

    init {
        // 0.1.0 stored the same settings under British spelling. Carry those
        // values over once, so an upgrade does not silently reset the palette.
        migrateLegacyKeys()
        for (role in ThemeRole.entries) {
            colors[role.key] = prefs.getLong(prefix(role), role.default)
        }
    }

    private fun migrateLegacyKeys() {
        val editor = prefs.edit()
        val legacyPerBlog = "per_blog_colours"
        if (prefs.contains(legacyPerBlog) && !prefs.contains(KEY_PER_BLOG)) {
            editor.putBoolean(KEY_PER_BLOG, prefs.getBoolean(legacyPerBlog, true))
        }
        for (role in ThemeRole.entries) {
            val legacy = "colour_${role.key}"
            if (prefs.contains(legacy) && !prefs.contains(prefix(role))) {
                editor.putLong(prefix(role), prefs.getLong(legacy, role.default))
            }
        }
        editor.apply()
    }

    fun color(role: ThemeRole): Color = Color(colors[role.key] ?: role.default)

    fun hex(role: ThemeRole): String = String.format("#%06X", (colors[role.key] ?: role.default) and 0xFFFFFF)

    fun setColor(role: ThemeRole, color: Color) {
        val argb = argbOf(color)
        colors[role.key] = argb
        prefs.edit().putLong(prefix(role), argb).apply()
    }

    fun resetPalette() {
        val editor = prefs.edit()
        for (role in ThemeRole.entries) {
            colors[role.key] = role.default
            editor.putLong(prefix(role), role.default)
        }
        editor.apply()
        customPalette = false
    }

    /** The Material color scheme built from the palette. */
    fun scheme(): ColorScheme {
        val background = color(ThemeRole.Background)
        val text = color(ThemeRole.OnBackground)
        val accent = color(ThemeRole.Primary)
        return darkColorScheme(
            primary = accent,
            onPrimary = if (luminance(accent) > 0.55f) Color(0xFF14141A) else Color(0xFFFFFFFF),
            background = background,
            onBackground = text,
            surface = color(ThemeRole.Surface),
            onSurface = text,
            surfaceVariant = color(ThemeRole.SurfaceVariant),
            onSurfaceVariant = color(ThemeRole.OnSurfaceVariant),
        )
    }

    private fun prefix(role: ThemeRole) = "color_${role.key}"

    companion object {
        const val MIN_DOUBLE_TAP_MS = 150
        const val MAX_DOUBLE_TAP_MS = 900
        const val DEFAULT_DOUBLE_TAP_MS = 300

        /** One minute is the foreground service's floor; WorkManager needs fifteen. */
        const val MIN_FONT_SCALE = 0.8f
        const val MAX_FONT_SCALE = 1.4f

        const val MIN_INTERVAL = 1
        const val MAX_INTERVAL = 720
        const val DEFAULT_INTERVAL = 15

        private const val KEY_BACKGROUND = "background_checks"
        private const val KEY_LAST_ACTIVITY = "last_activity_id"
        private const val KEY_UNREAD = "last_unread_messages"
        private const val KEY_INTERVAL = "check_interval_minutes"
        private const val KEY_CONTINUOUS = "continuous_checks"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_DOUBLE_TAP = "double_tap_window_ms"
private const val KEY_BLOCKED_TAGS = "blocked_tags"
private const val KEY_START_AT_BOOT = "start_at_boot"
private const val KEY_CACHE_LIMIT = "cache_limit_mb"
private const val KEY_HIDE_SEEN = "hide_seen_posts"
        const val KEY_PER_BLOG = "per_blog_colors"
        const val KEY_MATERIAL_YOU = "material_you"
        const val KEY_CUSTOM = "custom_palette"
        const val KEY_UPDATES = "updates_enabled"
        const val KEY_SKIPPED = "skipped_version"
    }
}

internal fun argbOf(color: Color): Long =
    (color.alpha * 255f).toLong().shl(24) or
        (color.red * 255f).toLong().shl(16) or
        (color.green * 255f).toLong().shl(8) or
        (color.blue * 255f).toLong()

internal fun luminance(color: Color): Float =
    0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue

/** The color of the dot or spine a card uses when per-blog colors are off. */
val themeRoleDefaults: Map<ThemeRole, Color>
    get() = ThemeRole.entries.associateWith { Color(it.default) }
