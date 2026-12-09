package dev.venus.embr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi

/**
 * Where you are in the app. The three bottom-bar entries are roots; a blog
 * opened from anywhere is pushed on top of them so back returns to whatever you
 * were reading.
 */
sealed interface EmbrDestination {
    data object Dashboard : EmbrDestination
    data object MyBlog : EmbrDestination
    data object Activity : EmbrDestination
    data class Blog(val name: String) : EmbrDestination
}

/**
 * The app shell: one stack, a bottom bar for the three roots, and a provider so
 * any blog name anywhere can push a blog view.
 */
@Composable
fun HomeScaffold(api: TumblrApi, session: Session, fallbackBlog: String) {
    val stack = remember { mutableStateListOf<EmbrDestination>(EmbrDestination.Dashboard) }
    val current = stack.last()
    val ownBlog = session.blogName.ifBlank { fallbackBlog }
    val detailHost = remember { DetailHost() }

    BackHandler(enabled = stack.size > 1) {
        stack.removeAt(stack.lastIndex)
    }

    CompositionLocalProvider(
        LocalOpenBlog provides { name: String ->
            if (name.isNotBlank()) {
                val top = stack.last()
                if (top !is EmbrDestination.Blog || top.name != name) {
                    stack.add(EmbrDestination.Blog(name))
                }
            }
        },
        LocalDetailHost provides detailHost,
    ) {
        Column(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = current,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    val forward = targetState !is EmbrDestination.Dashboard || initialState is EmbrDestination.Dashboard
                    val direction = if (forward) 1 else -1
                    (slideInHorizontally { width -> direction * width / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { width -> -direction * width / 4 } + fadeOut())
                },
                label = "destination",
            ) { destination ->
                when (destination) {
                    EmbrDestination.Dashboard -> DashboardScreen(api = api, session = session)
                    EmbrDestination.MyBlog -> TimelineScreen(
                        api = api,
                        session = session,
                        blog = ownBlog,
                        signedInAs = session.userName,
                    )
                    EmbrDestination.Activity -> ActivityScreen(api = api, session = session)
                    is EmbrDestination.Blog -> TimelineScreen(
                        api = api,
                        session = session,
                        blog = destination.name,
                        signedInAs = session.userName,
                    )
                }
            }

            if (!detailHost.isOpen) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    BottomItem(
                        icon = Icons.Filled.Home,
                        label = "Dashboard",
                        selected = current is EmbrDestination.Dashboard,
                        onClick = {
                            stack.clear()
                            stack.add(EmbrDestination.Dashboard)
                        },
                    )
                    BottomItem(
                        icon = Icons.Filled.Person,
                        label = "My blog",
                        selected = current is EmbrDestination.MyBlog,
                        onClick = {
                            stack.clear()
                            stack.add(EmbrDestination.MyBlog)
                        },
                    )
                    BottomItem(
                        icon = Icons.Filled.Notifications,
                        label = "Activity",
                        selected = current is EmbrDestination.Activity,
                        onClick = {
                            stack.clear()
                            stack.add(EmbrDestination.Activity)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BottomItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(icon, contentDescription = label) },
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}
