package dev.venus.embr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ArrowDownward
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.UpdateState
import dev.venus.embr.data.InteractionIndex
import dev.venus.embr.data.postKeyOf
import dev.venus.embr.data.Session
import dev.venus.embr.data.TumblrApi
import kotlinx.coroutines.launch

/**
 * Where you are in the app. The three bottom-bar entries are roots; a blog
 * opened from anywhere, and the settings screen, are pushed on top of them so
 * back returns to whatever you were reading.
 */
sealed interface EmbrDestination {
    val key: String

    data object Dashboard : EmbrDestination {
        override val key = "dashboard"
    }

    data object MyBlog : EmbrDestination {
        override val key = "my-blog"
    }

    data object Activity : EmbrDestination {
        override val key = "activity"
    }

    data object Settings : EmbrDestination {
        override val key = "settings"
    }

    data object Theme : EmbrDestination {
        override val key = "theme"
    }

    data object Messages : EmbrDestination {
        override val key = "messages"
    }

    data object Likes : EmbrDestination {
        override val key = "likes"
    }

    data object Following : EmbrDestination {
        override val key = "following"
    }

    data class Blog(val name: String) : EmbrDestination {
        override val key = "blog:$name"
    }
}

/**
 * The app shell: one stack, a bottom bar for the three roots, and providers so
 * any blog name anywhere can push a blog view and the dashboard gear can open
 * settings.
 *
 * Each destination keeps its own scroll state. Tapping the bar entry you are
 * already on scrolls that list to the top, and tapping it again once it is at
 * the top puts you back where you were.
 */
@Composable
fun HomeScaffold(
    api: TumblrApi,
    session: Session,
    fallbackBlog: String,
    onSignOut: () -> Unit,
    sharedImages: List<android.net.Uri> = emptyList(),
    onSharedImagesTaken: () -> Unit = {},
) {
    val stack = remember { mutableStateListOf<EmbrDestination>(EmbrDestination.Dashboard) }
    val current = stack.last()
    val ownBlog = session.blogName.ifBlank { fallbackBlog }

    // Images shared in from another app open the composer with them attached,
    // whatever tab the app was left on.
    if (sharedImages.isNotEmpty()) {
        NewPostDialog(
            api = api,
            session = session,
            initialMedia = sharedImages,
            onDismiss = onSharedImagesTaken,
            onPosted = {
                onSharedImagesTaken()
                AppCache.putTimeline(ownBlog, emptyList())
                AppCache.bump(ownBlog)
            },
        )
    }
    var myBlog by remember(session.token) { mutableStateOf(ownBlog) }
    val detailHost = remember { DetailHost() }
    var barHidden by remember { mutableStateOf(false) }

    // With the keyboard up the bar would keep reserving its own height below the
    // content, which shows as a dead band between a page's own input row and the
    // keyboard. Take it out of the layout entirely while the keyboard is open.
    val density = LocalDensity.current
    val keyboardUp = WindowInsets.ime.getBottom(density) > 0

    // The bar is hidden by feed scrolling. A tab that does not scroll (Messages,
    // Settings) would inherit that state and never bring it back, so changing
    // destination always restores it.
    LaunchedEffect(current) { barHidden = false }

    // Closing a post detail restores the bar as well: the feed underneath may have
    // been scrolled down when the detail opened, and the bar would stay away.
    LaunchedEffect(detailHost.isOpen) { if (!detailHost.isOpen) barHidden = false }
    val scrollStates = remember { mutableStateMapOf<String, LazyListState>() }
    val savedOffsets = remember { mutableStateMapOf<String, Pair<Int, Int>>() }
    val scope = rememberCoroutineScope()

    // One read of /user/info per launch, so My blog can offer every blog on the
    // account and Likes knows which blog a like belongs to.
    // One update check per launch. The result is a card on the dashboard, never
    // a dialog.
    val appSettings = LocalSettings.current
    LaunchedEffect(session.token, appSettings) {
        appSettings?.let { UpdateState.check(it, dev.venus.embr.BuildConfig.VERSION_NAME) }
    }

    // Seed what this account already liked and reblogged, so the hearts and the
    // attribution are right without opening the Likes tab first.
    LaunchedEffect(session.token) {
        runCatching {
            if (AppCache.likes.value.isNotEmpty()) {
                AppCache.likes.value.forEach { InteractionIndex.markLiked(postKeyOf(it), true) }
            } else {
                var seeded = 0
                for (page in 0 until 5) {
                    val result = api.likes(session, offset = page * 20)
                    if (result.posts.isEmpty()) break
                    result.posts.forEach { InteractionIndex.markLiked(postKeyOf(it), true) }
                    seeded += result.posts.size
                    android.util.Log.i("Embr", "seeded $seeded likes")
                    if (result.posts.size < 20) break
                    kotlinx.coroutines.delay(250)
                }
            }
            InteractionIndex.recordReblogs(AppCache.timeline(ownBlog))
        }
    }

    LaunchedEffect(session.token) {
        if (AppCache.myBlogs.value.isEmpty()) {
            runCatching { api.userInfo(session) }
                .onSuccess { user ->
                    AppCache.myBlogs.value = user.blogs
                    android.util.Log.i("Embr", "user/info blogs: " + user.blogs.joinToString { it.name })
                }
                .onFailure {
                    android.util.Log.e("Embr", "user/info failed: ${it.message}")
                }
        }
    }

    fun stateFor(key: String): LazyListState = scrollStates.getOrPut(key) {
        // A feed restored from disk comes back at the row it was left on.
        val saved = AppCache.positions[key]
        if (saved != null && saved.first > 0) {
            LazyListState(saved.first, saved.second)
        } else {
            LazyListState()
        }
    }

    fun onRootPressed(destination: EmbrDestination) {
        if (current.key != destination.key) {
            stack.clear()
            stack.add(destination)
            return
        }
        // A tap during a jump would capture a half-finished frame and remember the
        // wrong row, which is what made repeated taps land somewhere new each time.
        if (FeedScroll.navigating) return
        val listState = stateFor(destination.key)
        val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 48
        scope.launch {
            FeedScroll.navigating = true
            try {
                // A fling still in progress would be captured mid-motion.
                var waited = 0
                while (listState.isScrollInProgress && waited < 600) {
                    kotlinx.coroutines.delay(50)
                    waited += 50
                }
                if (atTop) {
                    // Come back to the row and the exact offset into it, found by
                    // post id so a refresh or an update cannot shift the target.
                    val wanted = AppCache.navReturn[destination.key]
                    val savedIndex = AppCache.navReturnPos[destination.key]?.first
                    val index = wanted?.let { AppCache.resolvers[destination.key]?.invoke(it) }
                        ?: savedIndex
                    if (index != null && index > 0) {
                        val offset = AppCache.navReturnPos[destination.key]?.second ?: 0
                        crossFadeTo(listState, index, offset)
                        android.util.Log.i("Embr", "jump back to row $index offset $offset")
                    }
                } else {
                    currentAnchor(listState)?.let { (index, offset, id) ->
                        if (id != null) AppCache.navReturn[destination.key] = id
                        AppCache.navReturnPos[destination.key] = index to offset
                    }
                    crossFadeTo(listState, 0)
                }
            } finally {
                // A short tail so a second tap in the same gesture is ignored
                // rather than measuring a list that is still settling.
                kotlinx.coroutines.delay(220)
                FeedScroll.navigating = false
            }
        }
    }

    // Back closes whatever is open; on a tab that is not the first one it
    // returns to the dashboard instead of leaving the app.
    // A notification tap arrives here as a route and is turned into a place.
    LaunchedEffect(Unit) {
        snapshotFlow { dev.venus.embr.data.Notify.Route.pending }
            .collect { route ->
                val value = route ?: return@collect
                dev.venus.embr.data.Notify.Route.clear()
                when {
                    value.startsWith("post:") -> {
                        val parts = value.removePrefix("post:").split(":")
                        if (parts.size == 2) {
                            stack.clear()
                            stack.add(EmbrDestination.Dashboard)
                            PostOpener.request = parts[0] to parts[1]
                        } else {
                            stack.clear()
                            stack.add(EmbrDestination.Activity)
                        }
                    }

                    value == "messages" -> {
                        stack.clear()
                        stack.add(EmbrDestination.Messages)
                    }

                    value == "activity" -> {
                        stack.clear()
                        stack.add(EmbrDestination.Activity)
                    }

                    else -> {
                        stack.clear()
                        stack.add(EmbrDestination.Dashboard)
                    }
                }
            }
    }

    BackHandler(enabled = stack.size > 1 || stack.last() != EmbrDestination.Dashboard) {
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
        } else {
            stack.clear()
            stack.add(EmbrDestination.Dashboard)
        }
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
        LocalHideNavBar provides { hidden -> barHidden = hidden },
        LocalOpenSettings provides {
            if (stack.last() !is EmbrDestination.Settings) stack.add(EmbrDestination.Settings)
        },
    ) {
        Box(Modifier.fillMaxSize()) {
        // The window now runs under the system bars, so the chrome claims the
        // insets it needs.
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            AnimatedContent(
                targetState = current,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    val forward = targetState !is EmbrDestination.Dashboard ||
                        initialState is EmbrDestination.Dashboard
                    val direction = if (forward) 1 else -1
                    (slideInHorizontally { width -> direction * width / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { width -> -direction * width / 4 } + fadeOut())
                },
                label = "destination",
            ) { destination ->
                when (destination) {
                    EmbrDestination.Dashboard -> DashboardScreen(
                        api = api,
                        session = session,
                        listState = stateFor(destination.key),
                        positionKey = destination.key,
                    )

                    EmbrDestination.MyBlog -> TimelineScreen(
                        api = api,
                        session = session,
                        blog = myBlog,
                        signedInAs = session.userName,
                        listState = stateFor(destination.key),
                        positionKey = destination.key,
                        titleFallback = myBlog,
                        onOpenLikes = {
                            if (stack.last() !is EmbrDestination.Likes) {
                                stack.add(EmbrDestination.Likes)
                            }
                        },
                        onOpenFollowing = {
                            if (stack.last() !is EmbrDestination.Following) {
                                stack.add(EmbrDestination.Following)
                            }
                        },
                        blogChoices = AppCache.myBlogs.value.map { it.name }
                            .ifEmpty { listOf(myBlog) },
                        onChooseBlog = { chosen -> myBlog = chosen },
                        allowPosting = true,
                    )

                    EmbrDestination.Activity -> ActivityScreen(
                        api = api,
                        session = session,
                        listState = stateFor(destination.key),
                        positionKey = destination.key,
                    )

                    EmbrDestination.Settings -> SettingsScreen(
                        session = session,
                        onSignOut = onSignOut,
                        onBack = { stack.removeAt(stack.lastIndex) },
                        onOpenTheme = {
                            if (stack.last() !is EmbrDestination.Theme) stack.add(EmbrDestination.Theme)
                        },
                    )

                    EmbrDestination.Theme -> ThemeScreen(
                        onBack = { stack.removeAt(stack.lastIndex) },
                    )

                    EmbrDestination.Messages -> MessagesScreen()

                    EmbrDestination.Likes -> LikesScreen(
                        api = api,
                        session = session,
                        listState = stateFor(destination.key),
                        positionKey = destination.key,
                        onBack = { stack.removeAt(stack.lastIndex) },
                    )

                    EmbrDestination.Following -> FollowingScreen(
                        api = api,
                        session = session,
                        listState = stateFor(destination.key),
                        positionKey = destination.key,
                        onBack = { stack.removeAt(stack.lastIndex) },
                    )

                    is EmbrDestination.Blog -> TimelineScreen(
                        api = api,
                        session = session,
                        blog = destination.name,
                        signedInAs = session.userName,
                        listState = stateFor(destination.key),
                        positionKey = destination.key,
                        titleFallback = destination.name,
                        onMessageBlog = { target ->
                            // Ask the messenger for this conversation, then show the
                            // tab. The page is the same one the Messages tab keeps
                            // alive, so this is a navigation inside it.
                            dev.venus.embr.data.MessengerSession.openConversation(target)
                            stack.clear()
                            stack.add(EmbrDestination.Messages)
                        },
                    )
                }
            }

            if (!detailHost.isOpen && !keyboardUp) {
                MiniAudioCard()

                AnimatedVisibility(
                    visible = !barHidden,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                ) {
                // Tapping the tab you are already on jumps to the top, and tapping
                // again returns you. The icon says which of the two it will do.
                val currentState = scrollStates[current.key]
                val atTopNow by remember(current.key, currentState) {
                    derivedStateOf {
                        val state = currentState ?: return@derivedStateOf false
                        state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset < 48
                    }
                }
                val canReturn = atTopNow && (
                    AppCache.navReturn[current.key] != null ||
                        savedOffsets[current.key]?.first?.let { it > 0 } == true
                    )

                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    windowInsets = WindowInsets.navigationBars,
                ) {
                    val jumpHint = when {
                        current !is EmbrDestination.Dashboard -> "Dashboard"
                        canReturn -> "Back to where you were reading"
                        else -> "Jump to the top"
                    }
                    BottomItem(
                        icon = if (current is EmbrDestination.Dashboard && canReturn) {
                            Icons.Filled.ArrowDownward
                        } else {
                            Icons.Filled.Home
                        },
                        label = "Dashboard",
                        selected = current is EmbrDestination.Dashboard,
                        hint = jumpHint,
                        onClick = { onRootPressed(EmbrDestination.Dashboard) },
                    )
                    BottomItem(
                        icon = Icons.Filled.Person,
                        label = "My blog",
                        selected = current is EmbrDestination.MyBlog,
                        onClick = { onRootPressed(EmbrDestination.MyBlog) },
                    )
                    BottomItem(
                        icon = Icons.Filled.Notifications,
                        label = "Activity",
                        selected = current is EmbrDestination.Activity,
                        onClick = { onRootPressed(EmbrDestination.Activity) },
                    )
                    BottomItem(
                        icon = Icons.Filled.Email,
                        label = "Messages",
                        selected = current is EmbrDestination.Messages,
                        onClick = {
                            // Tapping Messages while a blog page is showing goes
                            // back to the conversations, not deeper into the web.
                            if (current is EmbrDestination.Messages) {
                                dev.venus.embr.data.MessengerSession.returnToMessaging()
                            }
                            onRootPressed(EmbrDestination.Messages)
                        },
                    )
                }
                }
            }
        }

        // Drawn in the app's own window, above everything: the picker and the
        // confirmation both sit next to the card that owns them.
        ReblogPickerOverlay()
        if (dev.venus.embr.data.Notices.message != null) {
            Box(Modifier.fillMaxSize()) { TransientNotice() }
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
    hint: String? = null,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        // The hint wraps the icon, never the item. A tooltip box around a
        // NavigationBarItem takes the whole width of the bar, which on a small
        // screen left one tab filling it and the others squeezed out.
        icon = {
            if (hint == null) {
                Icon(icon, contentDescription = label)
            } else {
                Hint(hint) { Icon(icon, contentDescription = label) }
            }
        },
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
