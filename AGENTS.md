# Embr

What this is: an open-source Tumblr client for Android, no ads and no trackers,
with a themable interface. Kotlin 2.1.20, Jetpack Compose, AGP 8.11.1,
compileSdk 36, minSdk 26. Started 2026-12-09. It signs in with OAuth 1.0a and is
a complete client: dashboard, any blog, my blog, likes, following, activity,
search, messages, writing and editing posts, media playback and downloads, a
theme editor, background checks and a self-updater.

This file has two halves. Everything above the version notes is the operating
contract and has to match the code. Below that is a dated log of how the app got
here, kept because each entry explains a decision or a trap that the code alone
does not.

The release and documentation loop lives in the `embr-maintenance` skill: build,
test, bump, publish through the GitHub API, then bring this file and `README.md`
up to the code in the same change. Read it before cutting a release.

The application id is `dev.venus.embr`. It was `dev.venus.ember` until the name
was corrected, so an install of the old package has to be removed rather than
upgraded, and its saved token does not carry across.

## Build

```bash
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew --no-daemon --console=plain :app:assembleDebug
```

The Gradle wrapper is committed and pins 8.14.3, so the wrapper is the way in.
The system Gradle at `~/.local/opt/gradle/gradle-8.14.3/bin/gradle` still works
and is what generated the wrapper; the first `./gradlew` run downloads its own
distribution into `~/.gradle/wrapper/dists`.

Artifact: `app/build/outputs/apk/debug/app-debug.apk`, about 18 MB debug.

Gradle is not on PATH; it lives at `~/.local/opt/gradle/gradle-8.14.3`. The SDK
is at `~/Android/Sdk`: platform android-36, build-tools 36.0.0, platform-tools,
cmdline-tools/latest. `local.properties` points `sdk.dir` at it.

**The JDK is pinned in `gradle.properties`** to
`/home/linuxbrew/.linuxbrew/opt/openjdk@21`. Do not remove that line. AGP 8.11.1
rejects OpenJDK 27 and the entire failure message is the bare string `27.0.1.1`,
which reads like corruption rather than a version conflict. Homebrew's default
`openjdk` formula is 27, so a shell without the pin fails every build.

## Memory and disk

This box has about 2 GiB available with Firefox, the Hermes gateway and the
dashboard running, and the home filesystem sits around 97 percent full.

A cold build holds a Gradle JVM at 1.5 GiB plus a Kotlin daemon at 1 GiB. The
first build on 2026-12-09 exceeded a 420 s timeout and the gateway died with it.
A warm incremental build is about 20 s. Close Firefox before a cold build or a
clean, and keep `org.gradle.daemon=false` so a daemon does not sit resident
between builds.

Space held by the toolchain: `~/.gradle` 1.3 GB, `~/Android/Sdk` 764 MB,
`app/build` 63 MB.

## Where the state lives

- `app/src/main/java/dev/venus/embr/` holds the Kotlin sources: `MainActivity`
  plus `ui/` for screens and `data/` for the API, cache, notifications and update
  machinery. `ui/HomeScaffold.kt` owns the tab stack and every `LazyListState`.
- `app/src/main/AndroidManifest.xml` declares seven permissions, all used by code:
  INTERNET, REQUEST_INSTALL_PACKAGES, POST_NOTIFICATIONS, FOREGROUND_SERVICE,
  FOREGROUND_SERVICE_DATA_SYNC, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, plus
  RECEIVE_BOOT_COMPLETED for the start-at-boot switch. There is no analytics, no
  location and no ad SDK. Keep the list short; the point of the app is that it
  stays short.
- `res/xml/data_extraction_rules.xml` excludes the credential and settings
  shared-prefs from cloud backup and device transfer.
- Theme colors live in Compose, not in `res/values/themes.xml`; the platform
  theme exists only to keep the splash dark.

## Authentication

Solved on 2026-12-09. The "Embr" app is registered on Tumblr, app id 669803,
with consumer key and secret in `secret.properties` at the repo root. That file
is gitignored and must never be committed, pasted into a chat, or mailed.
`app/build.gradle.kts` reads it into `BuildConfig.TUMBLR_CONSUMER_KEY`,
`TUMBLR_CONSUMER_SECRET`, `TUMBLR_CALLBACK` and `TUMBLR_BLOG`, so a checkout
without that file still configures, with empty strings.

The earlier plan of lifting the official client's key is dead. `oauth/signpost`
is present in `~/Projects/rea-work/downloads/tumblr_xapk/com.tumblr.apk`, its
constant names appear in the dex, but the consumer key is passed by an
R8-renamed caller and appears in no dex string, resource table, asset or native
library.

`TUMBLR_CALLBACK` is an https URL on the ngrok host, not a custom scheme:
the registration form rejects anything whose domain it cannot parse. Embr
therefore intercepts that URL in its WebView before navigation, so nothing has
to be served there.

Uninstalling or rotating: the key can be seen again at
tumblr.com/oauth/apps, and the secret behind "Show secret key" on that page.

## What exists

- `MainActivity` sets Embr's color scheme and hands off to `EmbrRoot`, which
  builds a `TumblrApi` from `BuildConfig` and shows the timeline. With no
  credentials it falls back to a placeholder screen instead of a blank window.
- `ui/TimelineScreen.kt` is a `LazyColumn` of post cards: date, title, first
  photo, HTML body reduced to text, note count and up to four tags. Body text is
  cut at 700 characters; full rendering needs a real HTML pass, which does not
  exist yet.
- `data/TumblrApi.kt` is the read-only public client. These endpoints need only
  the consumer key, so the timeline works before any user authenticates. It
  sends `limit` and `offset`; nothing drives `offset` yet, so there is no
  infinite scroll.
- `data/OAuth1.kt` and `data/TumblrAuth.kt` cover all three legs: request token,
  authorize, access token. `ui/AuthScreen.kt` runs the authorize page in a
  WebView and intercepts the redirect to `BuildConfig.TUMBLR_CALLBACK` before it
  is fetched, so the verifier never leaves the process and nothing has to be
  served at that address. A Custom Tab would keep the password out of the app's
  own process but cannot be intercepted without a server hop; that trade is
  documented in the file.
- `data/CredentialStore.kt` keeps the user token in `embr_credentials`
  SharedPreferences, the same file `res/xml/data_extraction_rules.xml` excludes
  from backup and transfer. It is not encrypted, deliberately, and the file says
  so.
- After sign-in the timeline reads the primary blog from `/v2/user/info` rather
  than trusting `tumblr.blog` in `secret.properties`.

- `ui/DashboardScreen.kt` is the signed-in dashboard from `/v2/user/dashboard`,
  twenty posts at a time with a Load more button rather than infinite scroll.
  It de-duplicates by post id, so a re-fetch cannot double a card.
- `ui/PostCard.kt` is shared by both feeds. On a reblog the flattened `body` is
  the whole chain with bare usernames between the parts, which reads as a column
  of names, so the card uses the `trail` array instead: the root entry and the
  newest entry, separated by a rule. Identical adjacent lines are collapsed,
  because Tumblr often sends the same sentence as both a heading and a link.
- `MainActivity` shows a Dashboard or Blog chip once signed in. The blog feed
  works with the consumer key alone, so it survives a revoked token.

- `ui/BlogColor.kt` gives each card its colors from the blog that posted it.
  Blog themes are published only on `/blog/<name>/info`, never on timeline or
  dashboard posts, so `BlogColorCache` asks once per blog and remembers the
  answer for the process. The accent is the blog's link color, then its title
  color, then a stable color derived from the blog name. Accents are pushed to
  a legible luminance and the card body is a solid mix of accent into the base,
  never a translucent tint, because Ember uses no transparency.
- `ui/PostDetailScreen.kt` opens on any card tap and shows the whole reblog
  chain with each author named, plus Open on Tumblr, then its notes from
  `/v2/blog/<blog>/notes`. Notes are read-only: twenty at a time, with Load more
  driven by the `before_timestamp` in the response's `_links.next`. They need
  the user token, unlike the public feeds.
- Transitions: the detail screen slides in over the feed with `AnimatedVisibility`
  while the list stays composed underneath, so back slides it away rather than
  swapping abruptly, and the Dashboard/Blog chips cross-slide through
  `AnimatedContent`.
- Note rows carry an icon for what happened (heart, reblog arrows, bubble, plus)
  rather than a word, so a long list is readable at a glance.
- Every blog name on screen is a link: card attribution, reblog generation
  authors, note rows, and the detail bar. `LocalOpenBlog` in `ui/Navigation.kt`
  carries that action down the tree, and the home screen answers it by switching
  to the Blog chip on that blog. There is no back stack yet, so the Dashboard
  chip is the way back.
- The detail screen's navigation is a bar pinned to the bottom that disappears
  as the list scrolls down and returns as it scrolls up, driven by
  `snapshotFlow` over the list state with a dead zone so finger noise cannot
  flicker it.

- `ui/HomeScaffold.kt` is the shell: a bottom bar with Dashboard, My blog and
  Notes, and a small stack of `EmbrDestination` values. Opening a blog pushes
  onto that stack so system back returns to whatever you were reading, and the
  three roots replace the stack rather than growing it.
- `ui/ActivityScreen.kt` is the Activity tab, and it reads the real endpoint:
  `GET /v2/blog/{blog}/notifications` with OAuth, documented under
  "Retrieve Blog's Activity Feed". It returns likes, reblogs, replies, follows,
  mentions, asks, poll results and milestones, rolled up by default, with
  `before` for pagination and `from_tumblog_name` / `target_post_summary` on each
  item. An earlier attempt to fake this by aggregating notes across her posts was
  wrong and has been deleted.
- `data/AppCache.kt` holds the dashboard, each blog timeline, and the activity
  feed in memory. It is what stops a tab switch from refetching everything; the
  screens read it first and only hit the network on an empty cache or an explicit
  retry. Nothing expires; a pull to refresh refetches on demand and merges the
  new page onto what is already loaded.
- Blog and blog-info requests are signed with the user token whenever there is a
  session. Tumblr hides some blogs from anonymous API access entirely:
  `shadowbignaturals` answers 404 with only the consumer key and returns normally
  when signed. Card colors come from blog info, so those fail silently on such
  blogs without this.
- Emoji arrive as image spans and stringify to U+FFFC, which draws as an empty
  box; `htmlToText` strips that character.
- Reblogged posts on a blog's own timeline show "reblogged from <blog>" under
  the attribution, because the card otherwise credits her for someone else's
  post. That line is a link like every other blog name.
- **There is no direct-message endpoint in the v2 API.** Everything the docs
  expose is listed in the API reference, and messaging is not in it. The web
  client's internal endpoints are not reachable with the OAuth token; they need a
  logged-in browser session, and shipping that cookie would hand the app full
  account control and break the moment she logs out. The Messages tab therefore
  runs the web messenger in a WebView that shares the sign-in session, and the
  unread count is read out of that page.

**Blog names are exact.** Tumblr treats `a--b` and `a-b` as different accounts,
and a single-hyphen typo points the app at a stranger's blog. Read the name from
`user/info` rather than typing it, and keep `tumblr.blog` in `secret.properties`
authoritative.

Body text goes through `Html.fromHtml`, which flattens formatting and drops
images embedded in a text post. Photos attached to a post render through Coil.


## Tests

```bash
export JAVA_HOME=/home/linuxbrew/.linuxbrew/opt/openjdk@21 ANDROID_HOME=$HOME/Android/Sdk
~/.local/opt/gradle/gradle-8.14.3/bin/gradle --no-daemon --console=plain :app:testDebugUnitTest
```

`OAuth1Test` covers RFC 3986 encoding, URL normalisation, and base-string
composition, then makes a live call to `POST /oauth/request_token`. That last
test skips itself when `secret.properties` is absent, so a clean checkout stays
green offline. It passing means Tumblr accepted the signature.

## Branding

`branding/` holds the Tumblr app-record icons. Two SVG sources, both rendered
with ImageMagick, which has librsvg here:

- `icon-source.svg` draws the full mark, a rounded tile on `#17131F` with a
  three-tone flame and two sparks. It produces 128, 64 and 44.
- `icon-source-small.svg` is the same flame without the border or sparks and
  scaled up about ten percent, because the detailed version turns to noise at 32
  and below. It produces 32 and 16.

```bash
cd ~/Projects/embr/branding
magick icon-source.svg -resize 1024x1024 m.png
for s in 128 64 44; do magick m.png -resize ${s}x${s} -background '#17131F' -alpha remove -alpha off -strip icon-${s}.png; done
magick icon-source-small.svg -resize 1024x1024 s.png
for s in 32 16; do magick s.png -resize ${s}x${s} -background '#17131F' -alpha remove -alpha off -strip icon-${s}.png; done
rm -f m.png s.png
```

Every output is a fully opaque square with no alpha channel, which the 64px
Application Page Icon demands. The palette is solid throughout, no tints, so the
same colors are the app's own theme values.

## Verification

A build counts as good when `assembleDebug` exits 0 and
`aapt2 dump badging app-debug.apk` shows only INTERNET plus AGP's injected
`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.

### Screens, shell and refresh (2026-12-09)

- `HomeScaffold` owns a stack of `EmbrDestination` (Dashboard, MyBlog, Activity,
  Settings, Blog(name)) and one `LazyListState` per destination key, held in a
  map so each tab keeps its scroll position.
- Tapping the bottom-bar entry you are already on behaves like the big apps:
  scrolled away → animate to the top and remember the offset; already at the top
  → jump back to the remembered offset.
- All three feeds are wrapped in `PullToRefreshBox` (material3 1.3, experimental).
  Refresh works by incrementing `attempt`; the cache check only applies when
  `attempt == 0`, so a pull always refetches.
- `TimelineScreen` takes `titleFallback`, used when the cached page arrives
  without `BlogInfo` (a cached timeline has a null blog). Without the fallback
  the header is blank on a cached load.
- `SettingsScreen` is real: account, cache size, clear cache, version, sign out.
  Sign out clears `CredentialStore` and drops the session in `MainActivity`; it
  does not revoke the token at Tumblr, and the screen says so.
- Activity rows put the blog name and relative time on line one and the verb on
  line two. Sharing one line let a long blog name wrap the verb into a stranded
  two-word column.

### Theming (2026-12-09)

- `data/AppSettings.kt` holds the three appearance controls and the six-color
  palette, persisted in `embr_settings` as ARGB longs. `ThemeRole` is the single
  list of editable roles; a new role added there appears in the picker for free.
- `ui/EmbrTheme.kt` builds the `ColorScheme` and provides `LocalSettings` and
  `LocalPerBlogColors`. Precedence is Material You (API 31+) > palette > built-in
  defaults, and the Appearance screen says so when Material You is hiding the
  palette.
- `ui/ColorPicker.kt` is a saturation/brightness square plus hue, brightness and
  saturation sliders plus a hex field. The square is two gradient layers, not a
  bitmap, and the marker is drawn on a `Canvas` over them.
- `ui/ThemeScreen.kt` is pushed as `EmbrDestination.Theme` from Settings >
  Appearance. Every color change repaints the app immediately because the
  settings object is Compose state, not a re-read of SharedPreferences.
- Per-blog accents are read through `cardColors` / `accentFor` in
  `BlogColor.kt`, which return the theme's own accent when the toggle is off.

### Writes, infinite scroll (2026-12-09)

- Likes and reblogs live in `ui/PostActions.kt`; `rememberPostActions` also
  renders the reblog dialog. Likes are tracked locally because no read response
  says whether a post is already liked, and a failed call puts the heart back.
- **POST parameters must be a form body.** Sending them on the query string is
  answered `400` with "Internet strangeness. Try again."; that cost a debugging
  round trip.
- There is no comment endpoint. The reblog dialog's comment is the caption of the
  reblog, which is the only public way to comment.
- All three feeds load the next page automatically when the second-to-last item
  comes into view (`snapshotFlow` on `listState.layoutInfo`), with the button
  still there as a fallback. The dashboard dedupes by post id, because Tumblr's
  offset paging can repeat an item across a page boundary.

### Releases (2026-12-09)

- The repo is public at github.com/venus-fire/embr, default branch `master`.
- `:app:assembleRelease` signs with `embr-release.jks` using credentials in
  `keystore.properties`; both are gitignored and mode 600. **Losing the keystore
  means the next APK will not install over the old one** and the app has to be
  uninstalled first, so it is the one file here to back up.
- Debug builds use the machine's debug key, which does not match the release
  key. Moving a phone from a debug install to a release build needs one
  uninstall, and that wipes the OAuth token.
- Minifying is off. R8 renaming `@Serializable` models fails at runtime rather
  than at build time, so it stays off until keep-rules are tested on a release
  APK.
- Release steps: bump `versionName`/`versionCode`, `assembleRelease`, tag
  `vX.Y.Z`, `gh release create <tag> app/build/outputs/apk/release/app-release.apk`.

### Media, spelling and messages (2026-12-09)

- `ui/InlineMedia.kt` renders a photo or a video in a card and saves it on long
  press. Save goes through MediaStore on Android 10+, so **no storage permission
  is declared**; below 10 it falls back to the app's external downloads folder.
- Images inside a reblog live in the trail's HTML, not in `photos`. `imagesInHtml`
  extracts them and drops anything under 64 px wide or tagged as emoji, because
  Tumblr serves custom emoji as small images.
- Video playback is a plain `VideoView` swapped in on tap. No Media3 dependency,
  and no background or autoplay behaviour.
- American spelling throughout: `Color`, `BlogColors`, `colorsFor`, prefs keys
  `color_*` and `per_blog_colors`. `AppSettings.migrateLegacyKeys` copies 0.1.0's
  British-spelled keys once so an upgrade keeps the palette.
- The Messages tab is a WebView on tumblr.com/messaging. There is still no
  messaging API. It does not ask for a second sign-in: the OAuth consent WebView
  leaves the tumblr.com session cookie in the same jar, so the messenger opens
  already signed in.

### Persistence, media viewer, audio and the blog picker (2026-12-09)

- `data/Persistence.kt` writes the feeds, blog themes and the reader's own state
  to `filesDir/embr-cache.json`, debounced 1.5 s after a change and written
  through a temp file then renamed. The per-person state in that file is
  `liked`/`rebloggedTo`, `positions`/`topKeys`/`navReturn` for scroll, `readActivity`
  for cleared activity dots and `seenPosts` for the hide-seen toggle. A cold start
  paints the last snapshot before any request goes out. Themes live in
  `ThemeCache`, shared by every screen, instead of inside one `BlogColorCache`
  instance.
- Tapping an image opens `ImageViewer`: full screen, pinch and drag, double tap
  for 2.5x, hold to save. It no longer opens the post. A card tap still does.
- Images size themselves from the post's own width and height, so a tall photo
  is tall rather than cropped into a 240 dp band. `imagesInHtml` parses the same
  dimensions out of reblog HTML.
- `data/AudioPlayer.kt` is one `MediaPlayer` for the whole app. Starting a track
  stops the previous one. `InlineMedia.kt` renders the audio card and
  `MiniAudioCard`, which appears above the navigation bar only when the playing
  post has scrolled out of view; the feeds report visible post keys through
  `TrackTopLevelScroll`.
- Holding the reblog button opens `ReblogPickerOverlay`: a small "Reblog to" list
  positioned above the finger. Dragging selects a row, lifting sends the reblog
  to that blog, releasing outside cancels. The destination blog is passed to
  `sendReblog`, which used to hardcode the session's blog.
- The navigation bar hides while scrolling down and returns on the way up,
  driven by `LocalHideNavBar` from `TrackTopLevelScroll`.

### Media pipeline rewrite (2026-12-09, 0.4.0)

- `ui/PostMedia.kt` is now the only place media is extracted. `postImages` reads
  `photos` first, then images from `trail` (or from `body` only when there is no
  trail, because body is the trail flattened) and dedupes by file name. Reading
  all three sources is what made every image appear twice.
- `postVideo` returns an mp4 when the post has `video_url`, and otherwise a
  thumbnail-only `VideoRef` for embedded players (YouTube, Instagram). An embed
  has no file behind it, so tapping opens the post.
- Inline images size from the picture's own dimensions against the screen width,
  are capped at 62 percent of the screen height, and when capped show a gradient
  with "Tap to see the whole image".
- `ImageViewer` is a `HorizontalPager` over every image in the post: swipe
  sideways between them, swipe down past 180 px to close, double tap to zoom,
  drag to pan, hold to save.
- `Modifier.revealNavBarOnPull` is a `NestedScrollConnection`: a downward drag
  reveals the bar before `PullToRefreshBox` takes the gesture over.
- Settings > Clear cache now deletes `filesDir/embr-cache.json` and the theme
  map as well as the in-memory feeds.
- `PostMediaTest` covers the four shapes that cost time here: mp4 video, embed
  video, the same image arriving twice, and a photo set keeping both pictures.

### Highest quality, 90 percent cap, save all (2026-12-09, 0.5.0)

- `MediaRef` carries `downloadUrl`, always the `original_size` URL, separate from
  the display URL. Downloads use it, so saving never hands back a 1280 variant
  when Tumblr has the original.
- Inline images cap at 90 percent of the screen height and show the
  "Tap to see the whole image" prompt when capped. An image with no reported
  dimensions sets its own height until Coil reports the real proportions in
  `onSuccess`, which is what stopped short wide images from sitting in tall empty
  bands and tall images from being silently cropped.
- The viewer's Save all button downloads every image at original size plus the
  mp4 and the audio for that post, and reports how many of them landed.

### Liked and reblogged state, viewer panning (2026-12-09, 0.6.0)

- Tumblr sends neither a liked flag nor a "did I reblog this" flag.
  `data/InteractionIndex.kt` derives both and persists them with the rest of the
  cache: every page of `/v2/user/likes` marks its posts liked, and her own blog's
  timeline is a list of reblogs whose trail root names the original post. The
  first five pages of likes are seeded on launch so recent likes show a filled
  heart without opening the Likes tab.
- `TrailEntry.post` carries the root post id. `recordReblogs` uses it, and a
  reblog sent from this app records its destination immediately.
- A card reads "reblogged to <blog>" when the index knows one.
- Notes count sits at the end of the action row, on the same line as the heart
  and the reblog button.
- Refresh no longer blanks a feed: `loading` is only set when there is nothing
  cached, and the timeline keeps its Ready state during a refetch.
- The viewer disables pager swipes while zoomed and clamps panning to the screen
  edges, so a drag at 2.5x moves the picture instead of changing pages.
- Inline video thumbnails size from the same measured proportions as images;
  neither is cropped into a fixed band any more.

### Two fixes worth remembering (0.6.2)

- Viewer zoom runs on an `Animatable` with a 220 ms tween, and both offsets
  animate alongside it, so a double tap eases in and zooms toward the point that
  was tapped. Plain float state made it snap.
- `MessagesScreen` raised its load warning from `onReceivedError`, which fires for
  every failed subresource, so a blocked font or tracker warned over a messenger
  that had loaded. Only `isForMainFrame` failures count now, and a new page load
  clears the previous failure.

### Refresh spinner and the hold gesture (0.7.0)

- `refreshing` is cleared at the end of the fetch in every feed. Watching
  `loading` worked only while a refresh blanked the screen; once a refresh kept
  the cards visible, `loading` never changed and the spinner never stopped.
- The reblog picker's gesture is owned by the button, not the popup. A Dialog
  created mid-gesture never receives that gesture's release, which is why sliding
  never selected anything. `detectDragGesturesAfterLongPress` on the button
  reports the down, the drags and the lift, in window coordinates, and the card
  is positioned from the same numbers, so the row under the finger and the row
  drawn under the finger agree. Rows are also tappable.

## Deferred ideas

Asked about and set aside, with the note that produced them:

- **Per-post like check.** The Likes tab tracks which posts it has loaded, and a
  post outside that set could ask `/v2/user/likes` about itself before drawing a
  hollow heart. Set aside on 2026-12-10 as too many requests for the gain. The
  current behaviour is the trailer: likes are seeded from the first five pages at
  launch and from every page the Likes tab loads. Venus said to save it as a
  maybe for later, so it sits here rather than in the code.

### 0.9.1

- The picker's first row is centred on the point that was touched inside the
  button, not on the button's top edge. Pressing low in the 48 dp icon used to
  put the finger below row zero and the release cancelled.
- The picker fades and scales in over 150 ms.
- Own posts can be edited and deleted from the detail bar, which appears only
  when the card's blog is the signed-in blog. Edit sends `post/edit` with the
  fields that type has; delete sends `post/delete`.
- A photo reblog can arrive with no trail and no `reblogged_*` fields; the source
  blog is read from `parent_post_url` instead, which is the only record of it.

### 0.10.0

- New post from the plus in the My blog header: text, quote and link, with tags.
  `POST /v2/blog/{blog}/post` with the type's own fields, form body, signed.
- The picker puts row zero's top edge at the touch point, so the header is clear
  of the finger.
- Deleting a post removes it from the feed and the cache immediately through
  `PostDetailScreen`'s `onDeleted`, instead of waiting for the next refresh.
- Creating a post clears that blog's cached timeline so the new post is fetched.

### 0.11.0

- Pictures in the composer come from the system photo picker
  (`PickMultipleVisualMedia`), so no storage permission is involved. Up to ten.
  Selected pictures can be dragged sideways to reorder and each can be removed;
  the number badge is the order Tumblr will show.
- Uploads are multipart form posts: one `data` file part for a single picture and
  numbered `data[0]`, `data[1]` parts for several. A repeated *text* `data`
  field collapses to the last value, and `data64` only accepts one image, so the
  multipart route is the only one that carries a set.
- Pictures are decoded, capped at 2048 px on the long side, and re-encoded as JPEG
  85 before upload.
- Reblogs cannot carry media: `post/reblog` takes only `comment` and `tags`. The
  official app has the same limit.
- Picker geometry: row zero is centred on the touch point, the header sits above
  it, and the card's 4 dp inner padding is subtracted.

### 0.11.1

- `data/MessengerSession.kt` holds one `WebView` for the life of the process.
  `MessagesScreen` used to own it, so leaving the tab disposed it and coming back
  rebuilt the page, losing the conversation, the scroll position and the web
  sign-in. The screen now re-attaches the same instance; `obtain` clears the old
  parent first, because a view cannot have two, and `failed`/`loading` live in
  the holder so a return does not flash a spinner. Nothing calls `destroy`.
- Do not call `MessengerSession.obtain` from two places at once. `AnimatedContent`
  composes one destination at a time, so only one `MessagesScreen` exists during
  a transition; a second host would race for the same view.

### 0.12.0

- Writing a post and commenting a reblog are full-screen dialogs now:
  `DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside =
  false, dismissOnBackPress = false)`, a `Scaffold` with a real top bar, and an
  explicit X. Both install a `BackHandler` that runs the same close path, so the
  system back gesture asks to discard instead of dropping half-written work.
  Discarding only happens when something has actually been typed or picked.
- The composer is scrollable with `imePadding`, because a full-screen form sits
  under the keyboard otherwise.
- Do not turn either back into an `AlertDialog`. An outside tap or a back gesture
  discards the text, and there is no draft saved anywhere.

### 0.13.0

- The update card's controls are in a `FlowRow`. A `Row` with a `weight` spacer
  gave the two text buttons whatever was left, which on a narrow phone was a few
  characters, so "Stop updates" stacked one letter per line.
- Link posts show their address. `url`, `description` and `link_author` were
  never in the model, and `textBlocks` did not fall back to `description`, so a
  link post rendered as a title with nothing under it. The address is now an
  underlined, tappable line under the text, in the card and in the detail view.

### 0.13.1

- Settings > Updates grows an Install button once a check finds a newer release,
  labelled with the version, plus the failure line if the download fails. Before
  this the check could only tell you a version existed and you had to go back to
  the dashboard card to do anything about it. `UpdateState.release` is null when
  the version is current or skipped, so the button only appears when there is
  something to install.

### 0.14.0

- **`coerceInputValues = true` on every `Json` block.** Tumblr sends explicit
  nulls for the fields a type does not use (`link_author: null` on a link post,
  `photos: null` on a text post), and one null failed the entire page with
  `Unexpected 'null' value instead of string literal at path:
  $.response.posts[4].link_author`. `TumblrPostDecodeTest` covers the link post
  and the null list shapes.
- Back on any tab that is not the dashboard returns to the dashboard instead of
  leaving the app. A pushed screen still pops first.
- Feed failures show a sentence a person can act on; the raw parser message goes
  to logcat from `readableFailure`.

### 0.15.0

- Settings > Accessibility has a slider for the double-tap window, 150 to 900 ms
  in 50 ms steps, default 300 (`AppSettings.doubleTapWindowMs`, prefs key
  `double_tap_window_ms`).
- `PostCard` no longer uses `combinedClickable` for double tap to like; its
  timeout is the platform's fixed 300 ms. The card runs `detectTapGestures` and
  decides with `SystemClock.uptimeMillis()` against the setting. A first tap
  starts a delayed single-tap open of `window + 16` ms, cancelled if a second tap
  lands inside the window. **So single tap to open is now delayed by the window,
  by design**; that is the cost of a configurable double tap and it matches the
  platform's own behaviour at 300 ms.
- Two companion objects cannot coexist on one class; the new constants were
  merged into the existing `companion object` on `AppSettings`.

### 0.16.0

- **The picker and the notice were drawn in the wrong place because of nested
  coordinates.** Both take window coordinates from `localToWindow`, but both are
  composed inside padded containers (status bar, nav bar). Each now records its
  own `localToWindow(Offset.Zero)` with `onGloballyPositioned` and subtracts it
  before offsetting. This is why the header kept landing under the finger no
  matter how `topPx` was tuned.
- The dashboard header carries the account's avatar at
  `https://api.tumblr.com/v2/blog/{blog}/avatar/128`, 34 dp, circular.
- Installing an update closes the app behind the system installer:
  `Updates.closeBehindInstaller` finishes the task and ends the process after
  1.2 s. Returning to a stale window that no longer matches the code was worse.
- The Messages tab needs no second sign-in, and the README, the screen's comment
  and the notes say so now. The OAuth consent WebView leaves the tumblr.com
  cookie in the same jar.

### 0.17.0

- Settings > Feeds has "Newest first". **`GET /v2/user/dashboard` has no sort
  parameter**, so the switch reorders each page client-side (`orderedPosts` in
  `DashboardScreen.kt`), it does not ask Tumblr for a different order. Flipping it
  re-sorts what is already on screen. `FeedOrderTest` pins both branches.
- The install handoff fades out: `finish()` with
  `overridePendingTransition(0, android.R.anim.fade_out)` and a 350 ms process
  kill, instead of `finishAndRemoveTask` and a 1.2 s wait.

### 0.18.0

- **Notifications.** `data/Notify.kt` owns the one channel (`activity`,
  IMPORTANCE_DEFAULT), the text (Tumblr's own verbs: "X liked your post"), and the
  tap route. `data/ActivityWorker.kt` is a WorkManager `CoroutineWorker` on
  `PeriodicWorkRequestBuilder(15, MINUTES)` with a connected-network constraint,
  unique work named `activity-check`. First run records a baseline in
  `AppSettings.lastActivityId` and stays silent; later runs notify about items
  newer than that id. Rescheduled from `MainActivity.onCreate` and from the
  setting.
- **Direct messages are not polled.** Tumblr has no messaging endpoint, and the
  messenger is a WebView with a browser session a worker cannot use. The setting
  says so in its own words.
- Notification tap routes through `MainActivity.EXTRA_ROUTE` into
  `Notify.Route.pending`, which `HomeScaffold` observes with `snapshotFlow`:
  `post:<blog>:<id>` opens that post through `PostOpener`, `activity` opens the
  Activity tab.
- `POST_NOTIFICATIONS` is declared and requested at runtime when the switch is
  turned on (API 33+).
- Feed order: the in-app reordering is gone. Settings > Feed order explains why
  there is no switch: the dashboard endpoint has no sort parameter, and sorting a
  page client-side leaves the pages themselves ranked.
- The dashboard avatar keeps a letter tile underneath the picture, so a failed
  load still shows something.

### Notes caching and infinite scroll (0.18.0)

- `AppCache.notes` holds `NotesMemory(notes, total, nextBefore)` per
  `noteKey(blog, postId)`, memory only for the session. Reopening a post paints
  the cached notes and does not refetch page one.
- The detail list loads further notes when the visible index is within three of
  `totalItemsCount`, not of `notes.size`: the header rows are items in the same
  `LazyColumn`, so counting notes alone fired late. The Load more button stays as
  the fallback.

### 0.19.0

- The avatar moved out of the dashboard header and into each card: `BlogAvatar`
  in `PostCard.kt`, 26 dp circle next to the posting blog's name, loading
  `https://api.tumblr.com/v2/blog/<blog>/avatar/64` with the blog's initial
  underneath as the fallback.

### 0.19.1

- `MainActivity` declares `android:windowSoftInputMode="adjustResize"` and the
  Messages screen applies `imePadding()`, so the keyboard resizes the WebView
  instead of panning the whole app.
- The My-blog header shows the selected blog's picture next to its title, and a
  card that hides the leading blog name (`showBlog = false`) carries its source
  blog's picture on the "reblogged from" line instead.

### 0.20.0

- `UpdateState.progress` (0..1, -1 for none) is fed from `Updates.download`,
  which now reads the body in 64 KiB chunks and reports `written` against
  `body.contentLength()`. A server that sends no length gives -1 and the bars
  stay hidden rather than sitting at a fake zero.
- Both the dashboard card and Settings draw a `LinearProgressIndicator` plus a
  percentage while installing.

### 0.21.0

- Settings draws a download bar whenever `UpdateState.installing`, determinate
  when the server sends a length and indeterminate when it does not.
- `Updates.install` returns false when Android refuses a background activity
  start (API 29+ after the download finishes with another app in front). The app
  then posts an `updates` notification with the installer as its intent instead
  of surfacing the exception, and does not close itself.
- Post detail bars carry `BlogAvatar`.
- `MainActivity.onCreate` calls `MessengerSession.obtain` when a session exists,
  so the messenger page starts loading at launch.
- **Direct message notifications were investigated and are not implemented.**
  `https://www.tumblr.com/svc/conversations` answers 401 to a request carrying
  the WebView's cookies, and 401 again with `Authorization: Bearer` from
  `sessionStorage.krakenSession` (52 chars). The web client authenticates with
  something not reachable from a background worker, so no DM notification ships.

### 0.21.1

- `FollowButton` (`ui/FollowButton.kt`) reads and writes `AppCache.following`,
  which is fetched once per session from `/v2/user/following`. `TumblrApi.follow`
  and `.unfollow` post to `/v2/user/follow` and `/v2/user/unfollow` with a `url`
  field built by `buildBlogUrl`, which appends `.tumblr.com`. The button hides
  itself on her own blog.
- It appears in the post detail bar and in the blog profile header.

### 0.22.0

- The Messages tab does need its own sign-in after all. Tumblr's web session is
  not the OAuth token, and the page showed its login form on the device even
  though the tab had been described as already signed in. README, the screen
  comment and this file are corrected.
- Direct message notifications, second attempt: `data/HeadlessMessenger.kt`
  opens `https://www.tumblr.com/messaging` in a WebView built with the
  application context, waits for `onPageFinished` plus four seconds, and reads
  the badge back with `evaluateJavascript`. Counts come from a leading `(N)` in
  the title or a `=> N` in an aria-label match. A page whose title says Login
  answers null, so a signed-out tab notifies nothing. `ActivityWorker` compares
  the count with `AppSettings.lastUnreadMessages`, which starts at -1 so the
  first run only records a baseline.
- The in-app page and the headless one share the cookie jar but not the JS state,
  so the headless read only produces a number once the messenger has been signed
  in and the session cookie is present.

### 0.23.0

- The badge scrape was the wrong idea. `HeadlessMessenger` now loads the
  messenger page offscreen and then runs `fetch('/svc/conversations?participant=
  <blog>.tumblr.com', {credentials: 'include'})` **from inside the page**, so the
  browser supplies whatever that endpoint wants. The reply is read back from
  `window.__embrReply` and `unread_messages_count` is summed per conversation.
  A status other than 200 answers null; a 200 with no conversations answers 0.
- On the Tank Mini the page loads signed in (cookies include `sid`), so the
  offscreen WebView does inherit the session. The earlier null was a scrape that
  found no `(N)` badge, plus a diagnostics string that forgot to unescape the
  evaluateJavascript payload.

### 0.23.2

- Verified on the Tank Mini: the page's own fetch answers 200 and the count parses,
  reporting 0 unread. The setting's text is corrected to say messages are
  included, and that they come from the signed-in Messages page.

### 0.24.0

- `AppSettings.checkIntervalMinutes` (15..720, default 15, prefs key
  `check_interval_minutes`) drives the `PeriodicWorkRequestBuilder`; the chips in
  Settings reschedule through `ActivityWorker.sync`. WorkManager itself refuses
  anything under fifteen minutes.
- Settings also offers the battery exemption:
  `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` in the manifest, a row that reports
  `PowerManager.isIgnoringBatteryOptimizations`, and the Allow button firing
  `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, falling back to
  `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` when a build refuses. The row
  re-checks on `ON_RESUME` through a `LifecycleEventObserver`.

### 0.25.0

- Fast checks are a foreground service. `data/Checker.kt` holds the activity and
  message checks so `ActivityWorker` and `data/CheckService.kt` behave the same.
  The service loops on `AppSettings.checkIntervalMinutes`, refreshes its ongoing
  notification with the last result, and stops itself when either switch goes off.
  Messages are checked at most every five minutes because each read builds a
  WebView.
- Manifest: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, and
  `android:foregroundServiceType="dataSync"` on the service.
- `continuousChecks` and `checkIntervalMinutes` are Compose state. They were plain
  prefs reads at first, so the switches changed the stored value while the UI kept
  showing the old one.
- WorkManager is cancelled while the service runs, so nothing double-checks.

### 0.25.1

- `MessengerSession.unreadCount(context, blog)` polls the page the app already
  keeps open: it runs `HeadlessMessenger.script` in that instance and reads
  `window.__embrReply`, retrying for up to twenty seconds. `Checker.checkMessages`
  tries that first and only builds a fresh WebView (`allowHeavyRead`) when the
  session page has nothing to say, which the service limits to once every five
  minutes. So message reads are one script call per check, not a page load.
- The session WebView is still created in `MainActivity.onCreate` when a session
  exists, so the page is warm before the first check.

### 0.25.2

- Pulling the dashboard to refresh also runs `UpdateState.check`, so a new release
  appears without waiting for the next launch. The check already does nothing
  when the updates switch is off.

### 0.26.0

- Settings > Text size scales every style through `LocalDensity` in `EmbrTheme`
  (`fontScale` in prefs, 0.8 to 1.4). No screen knows about it.
- Edge-to-edge: `enableEdgeToEdge()` in `MainActivity`, `statusBars` padding on
  the shell, `navigationBars` insets on the `NavigationBar`, and `imePadding` on
  the messenger's `AndroidView` alone. The window no longer resizes for the
  keyboard, so the page shrinks and the chrome stays put. Without this the whole
  window was pushed up and the bottom bar rode above the keyboard.
- `MessengerSession.currentBlog` is parsed from the page url on every history
  change; the Messages screen offers "Open <blog> in Embr" while it is set, and
  tapping the Messages tab while on a blog page returns to `/messaging` through
  `returnToMessaging()`.
- **Reblog timestamps do not exist.** `trail` entries carry `blog`, `content`,
  `content_raw`, `is_root_item` and `post` only; there is no time on any
  generation. Per-note `timestamp` exists in `notes_info`, but that is the notes
  list, not the chain.

### 0.26.3

- Copy pass on the newer strings. The update row said the check runs at launch
  only, which stopped being true when the pull started one. The background-check
  row hardcoded fifteen minutes, which is wrong once the interval is chosen. The
  feed-order paragraph used "rather than", which house style bans. The hex field
  hint was a fragment. The continuous-checks paragraph said "keeps the app awake
  enough", which names a feeling, and now names the mechanism.

### 0.26.4

- The dead band between the messenger's input row and the keyboard was the
  bottom bar's own layout slot, not a page problem. `HomeScaffold` measures
  `WindowInsets.ime` and stops composing the `NavigationBar` while the keyboard
  is up, so the content takes that height and the page's composer sits on the
  keyboard.

### 0.26.5

- Likes were never written to disk. The debounced save in `MainActivity` watched
  the feeds, the themes and the follows, but not `InteractionIndex`, so a like
  changed nothing the watcher could see and the snapshot kept its old copy of
  `liked`. After a restart the map was empty, and the heart was hollow until
  something else rewrote the cache. Both index maps are in the watcher now.
- The launch seed logs how many likes it marked, so a failure there is visible in
  `adb logcat -s Embr` instead of being silent.

### 0.26.6

- A reblog bumps `AppCache.revisions[blog]`, and `TimelineScreen` watches that map
  and refetches when its blog's counter changes, dropping the cached page first.
  Before this the reblog wrote a new post on Tumblr and My blog kept showing the
  list it had already fetched.

### 0.26.7

- The revision mark is now consumed by the timeline rather than pushed by the
  reblog. A reblog only sets `AppCache.revisions[blog]`; `TimelineScreen` clears
  the mark and refetches when it composes with the mark set, which covers opening
  the tab later and a reblog landing while the tab is already open. No fetch is
  made for a timeline nobody is looking at.

### 0.26.8

- A timeline refresh that fails while posts are on screen keeps those posts and
  logs the failure. It used to replace them with the failure screen, which is what
  flashed when a reblog's refresh raced the reblog request.
- Notes gained `Modifier.animateItem` on each row, so a newly loaded page fades in
  and the rows below settle into place. It must wrap the row in a `Box`; `NoteRow`
  returns Unit, not a `Modifier`.

### 0.26.9

- The timeline's scroll-to-top effect keyed only on the blog, so it also ran on
  the first composition after a tab switch and threw the reader back to the top.
  It now compares against the blog it last saw and only resets when the blog
  actually changes.

### 0.27.0

- Scroll position is persisted. `AppCache.positions` maps a destination key to
  `(index, offset)`; `TrackPosition(positionKey, listState)` in `ScrollNav.kt`
  writes it only when the row changes, and `HomeScaffold.stateFor` builds the
  `LazyListState` with those initial values so a cold start lands on the same
  row. Every feed takes a `positionKey`, defaulting to the old literal, and the
  shell passes `destination.key`, so My blog and a blog opened from a card keep
  separate places.
- The dashboard's `loadMore` now writes the merged list to `AppCache.dashboard`.
  It only wrote the first page before, so a restored row could point past the end
  of what was saved.
- `positions` is part of the persisted cache and of the save watcher, so the row
  is on disk about 1.5 seconds after scrolling stops.

### 0.27.1

- Positions never reached the disk. `PersistedCache` had the field and
  `applyPersisted` read it, but `snapshotCache()` did not fill it in, so the
  restore had nothing to restore. `PositionCacheTest` covers the round trip and
  failed before this fix.
- `TrackPosition`/`RestorePosition` are now one helper, `RememberPosition`.
  Restoring after rows exist is required because a `LazyListState`'s initial
  index only applies on the first layout; keeping them separate also let the
  first `(0, 0)` emission overwrite the saved row before the restore ran.
- Positions save on their own watcher with a 150 ms debounce, so a kill straight
  after scrolling keeps the place instead of waiting out the 1.5 s feed debounce.

### 0.27.2

- `HomeScaffold` was composed before the saved cache finished loading, so the
  feeds started empty, fetched a first page, and `RememberPosition` captured a
  null saved row. The shell now waits for `cacheLoaded`, which is what a cold
  start needed to land on the saved row with the pages that were saved.
- Images have a disk cache: `EmbrApp` implements `ImageLoaderFactory` with a
  256 MB `DiskCache` under `filesDir/image-cache`, so posts scrolled past keep
  their pictures across restarts and re-open offline.
- `CacheWriter.saveNow()` writes the cache off the main thread, serialised by a
  mutex, and is called when a feed appends a page and when a scroll row changes,
  so a kill right after scrolling keeps both the pages and the row.

### 0.28.0

- Search: `SearchScreen` has one field and two modes. "This feed" filters the
  loaded posts in memory by blog, title, summary and tags. "All of Tumblr" calls
  `api.tagged`, which is `GET /v2/tagged?tag=` and takes the consumer key alone
  (probed: 200, no user token, no signing). The search button sits beside the
  gear on the dashboard.
- Filtered tags: `AppSettings.blockedTags` is a `Set<String>` in prefs, edited in
  Settings. Dashboard and timeline drop a post carrying any blocked tag before
  it reaches the list, and results in the search screen are filtered the same
  way.
- Tapping any blog avatar opens it in the image viewer at 512 px.
- Scroll restore now uses the post id that was at the top (`AppCache.topKeys`)
  rather than an index and pixel offset, because rows change height as pictures
  arrive and a pixel offset lands half a post out.
- The dashboard tab button shows a down arrow when tapping it would return you to
  the row you left, and falls back to the row saved on disk when a refresh has
  replaced the feed.

### 0.28.1

- Position is taken from the row nearest the middle of the viewport and restored
  centred (`middleItem` + `centerOn`), because restoring the top row left the
  reader half a post out.
- `centerOn` jumps instantly past 40 rows and animates inside that, so the tab
  button no longer grinds through hundreds of rows on the way up.
- The tab button snapshots the middle post id into `AppCache.navReturn`, which is
  persisted, so the way back survives a refresh, an app update and a relaunch.
  `AppCache.resolvers` (registered by `RememberPosition`) turns the id back into
  a row, so the reader gets the post rather than an arithmetic guess.

### 0.28.2

- A refresh merges instead of replacing: the fresh page goes on top and the rows
  already loaded stay below it, so the post count no longer collapses to 20 and a
  return row beyond the first page still resolves. Same in the timeline.
- Long jumps are a crossfade, not a scroll: `crossFadeTo` fades the feed out,
  moves, centres the row and fades back in. `FeedFade.alpha` is applied to the
  feed's `graphicsLayer`, because animating hundreds of rows stays janky however
  the curve is set.

### 0.28.3

- The saved row was wrong by the header: the feed's list has an update card and a
  header in front of the posts, so list index N is post N-1 or N-2. Identity is
  now read from the row's own `key` (the post id), and `RememberPosition` takes
  `headerCount` to turn a post index back into a list row.
- The fade is real now: `animate(1f, 0f, tween(170)) { alpha = it }` drives
  `FeedFade.alpha` frame by frame. The first version animated a value nothing
  drew and snapped the alpha at the end, which is a jumpcut.

### 0.28.4

- A jump measured the row straight after `scrollToItem`, when the layout still
  held the previous rows, so the centring shift was arbitrary. It now waits for
  the list to lay out, and the jump logs and retries once if the middle row is
  not the post that was asked for.
- `FeedScroll.navigating` is set for the duration of a jump, so
  `TrackTopLevelScroll` does not read the move as a downward drag and the bar no
  longer hides itself after the button is pressed.
- The resolver carries `headerCount`, which it was missing: it returned a post
  index where the list wanted a row index.

### 0.28.5

- The updater killed its own process 350 ms after sending the install intent, which
  took the installer down with it. The activity finish is the handoff; the kill is
  gone.
- `install` checks `canRequestPackageInstalls()` first and opens the unknown-sources
  screen for the app when it is off, since Android refuses the installer silently
  otherwise. It grants the content URI to the installer package explicitly, keeps
  `FLAG_ACTIVITY_NEW_TASK` for non-activity callers only, and logs which package it
  handed the APK to.

### 0.28.6

- `holdAnchor` keeps the restored or jumped-to row centred for up to six seconds
  while images above it finish loading, correcting only when the reader is not
  touching the list. A post with a dozen pictures grows in stages, and each stage
  pushed the row off the mark.

### 0.28.7

- `holdAnchor` was correcting on the first measurement it took, which happens
  before the list has laid out the move it just made, so the feed bounced. It now
  needs two agreeing measurements, ignores differences under 16 px, waits 400 ms
  after a correction and stops after five.
- Short jumps use the same crossfade as long ones. The animated short scroll felt
  sticky beside it and the button should do one thing.

### 0.29.0

- Position is the first visible row plus the pixels scrolled into it, recorded
  straight from `firstVisibleItemIndex` / `firstVisibleItemScrollOffset` and its
  row key. The centring, the anchor hold and every post-restore correction are
  gone: they were correcting against stale layouts, which is what bounced.
- The tab button stores the row and offset it leaves, in `AppCache.navReturnPos`
  (persisted), and returns to that row and offset. Jumping to the top and then
  killing the app therefore reopens at the top, because that is where the reader
  left it, with the button able to take them back down.

### 0.29.1

- The update handoff called `finish()` on the activity, which leaves an empty task
  behind. The installer's Open button launches into that task and shows nothing
  until the launcher is used. It now calls `moveTaskToBack(true)`, so the screen is
  still given up but the task survives and Open resumes the app. MainActivity is
  `singleTop` so a relaunch reuses it rather than stacking a second copy.

### 0.29.2

- Restore retries while the feed fills in. If the saved post is not among the rows
  yet, the list lands on the saved row number provisionally and jumps to the post
  as soon as the resolver finds it. Recording is held back until the restore
  settles, so a provisional landing cannot overwrite the saved post.

### 0.30.0 — security pass

Findings from a read-only audit, all closed:

- **Update path.** `Updates.download` refuses a URL that is not https and stops at
  the size the release advertises (or 120 MB). `signedLikeInstalled` compares the
  archive's signer with the installed app's before anything is handed to the
  installer, and runs on the notification path too, because that path bypasses
  `install`. A mismatch deletes the file and says so. The `?: handlers.firstOrNull()`
  fallback is gone: no system installer, no install.
- **Sign out** clears the tumblr.com cookies, destroys `MessengerSession`, empties
  `AppCache` and deletes the cache file, so the web session that the Messages tab
  and the unread check use does not outlive the account.
- **Messenger view** refuses third-party cookies and opens any non-tumblr.com
  navigation in the system browser instead of in place.
- **Logging.** The consent WebView logs the host only, never the authorize URL
  (which carries the request token) and never the page title.
- **Inputs.** `readRoute` drops a route whose blog is not `[A-Za-z0-9-]+`, and blog
  names are percent-encoded into every API path by `blogSegment`.
- **JavaScript.** `HeadlessMessenger` quotes the blog name with `JSONObject.quote`
  instead of interpolating it inside a string literal.
- **Notifications.** Activity previews are `VISIBILITY_PRIVATE`, and the install
  notification is addressed to the system installer package.

### 0.30.1

- A refresh no longer moves the feed. The restore effect used to re-run whenever
  the item count changed and scroll to the saved row, which is what made a pull
  jump sometimes; it now stops for good once the restore has landed.
- The installer is resolved by package name, then by the system-app flag, and the
  resolved packages are logged. If `ACTION_VIEW` is refused, a second attempt uses
  `ACTION_INSTALL_PACKAGE`, which some installers still answer.

### 0.30.2

- The installer was never going to open from an APK intent on this phone. A device
  query showed the only handlers for `ACTION_VIEW` with the APK type are
  `com.apk.editor` and Termux; `com.google.android.packageinstaller` answers
  neither that action nor `ACTION_INSTALL_PACKAGE` to a query, so the old code was
  handing the file to an APK editor.
- `Updates.install` now uses a `PackageInstaller` session: create, stream the APK
  in, commit with a `PendingIntent` to `InstallReceiver`. The system shows its own
  confirmation, which is the only way a sideloaded app may install. A failure falls
  back to `ACTION_INSTALL_PACKAGE` addressed to the installer package by name.
- The install notification uses the same addressed intent.

### 0.30.3

- The saved anchor is the first row whose top is inside the viewport, not the row
  cut off at the top edge. A cut row changes height when a picture inside it
  decodes, so the pixel offset into it meant somewhere else afterwards, which is
  why only posts with media moved the position.
- The restore places the row first and applies the offset after the list has
  measured, because a row above that has not laid out yet clamps an offset asked
  for in the same call.
- The tab button records and returns to the same anchor.

### 0.30.4

- The updater no longer sends the app to the background after starting the install.
  That backgrounding was the reason the installer's Open button resumed nothing.
- A tab tap during a jump is ignored, and the busy flag is held for 220 ms after
  the fade. Taps in the middle of a jump captured a half-finished frame and saved
  the wrong anchor, which made repeated taps land somewhere new each time.

### 0.30.5

- `crossFadeTo` also places the row and then applies the offset in a second call.
  A single `scrollToItem(index, offset)` is clamped by un-measured rows, so every
  jump landed slightly off and the next capture remembered that error, which is
  why pressing the button repeatedly drifted.
- A tab press waits for an in-flight fling to stop before capturing the anchor.

### 0.30.6

- The install dialogue is opened by component:
  `com.google.android.packageinstaller/com.android.packageinstaller.PackageInstallerActivity`.
  A device query returns nothing for an APK type on current Android, but the
  component resolves and is exported, and launching an activity from our own
  foreground activity keeps the handoff on screen. The session and the older
  `ACTION_INSTALL_PACKAGE` remain as second and third attempts, each logged.
- The unused `closeBehindInstaller` helper is gone.

### 0.31.0

- Install order changed: the installer activity is tried with `ACTION_INSTALL_PACKAGE`
  and then `ACTION_VIEW`, both addressed to
  `com.google.android.packageinstaller/PackageInstallerActivity`. A session install
  applies the package without leaving its screen up, which is why the app dropped
  to the home screen instead of offering Open. Each refusal logs its exception.
- Settings gained hierarchy: section headers are a title with an accent bar and a
  rule, spacing comes from the header rather than loose `Spacer`s, the theme entry
  is a row with a chevron, and the sections now run Account, Appearance,
  Notifications, Filtered tags, Text size, Accessibility, Updates, Data, Feed
  order, About.

### 0.31.1, 0.31.2

Test builds. 0.31.1 was side-loaded so the next in-app update would run the new
installer path, and 0.31.2 was published as its target. Nothing else changed.

### 0.31.3

- The installer intent always carries `FLAG_ACTIVITY_NEW_TASK`. Launched into our
  own task, the installer activity is destroyed when this app is replaced, which is
  why its Done and Open screen closed itself. In its own task it survives.
- `AppCache.activityRevision` is bumped by `Checker.checkActivity` when it finds
  new items, and it merges them into `AppCache.activity`; the Activity tab takes
  the new list when it is at the top.
- A notification route that names a post which cannot be fetched (follows, asks, a
  deleted post) now lands on the Activity tab instead of doing nothing.

### 0.31.4

- The ongoing check notification now starts from the selected interval instead of a
  placeholder, and the loop sleeps in fifteen second slices, rebuilding the
  notification and restarting the schedule the moment the interval changes. It used
  to sit on the old number until the old interval expired.

### 0.31.5

- The installer package is resolved from a list rather than assumed:
  `com.google.android.packageinstaller`, `com.android.packageinstaller`,
  `com.samsung.android.packageinstaller`. A de-Googled phone has the AOSP one, so
  the hardcoded Google name made every direct attempt throw and the code fell
  through to a session install, which leaves no Open button.
- Each candidate is tried by component and then with a plain package-addressed
  intent, all in their own task, and every attempt is logged.
- `InstallReturnReceiver` posts "Embr is updated, tap to open" about forty seconds
  after the handoff, on both the direct and session paths, because Android does not
  reliably leave the installer's Open button for self-updates.

### 0.31.6

- Settings > Notifications has "Start checks after a reboot", backed by
  `AppSettings.startAtBoot`. `BootReceiver` answers `BOOT_COMPLETED` and
  `QUICKBOOT_POWERON`, reschedules `ActivityWorker` and, when continuous checks are
  on, asks for `CheckService`; a refusal from Android 14's boot restrictions is
  logged and the timer still runs. Adds the `RECEIVE_BOOT_COMPLETED` permission.

### 0.31.7

- The filtered-tags field is a compact filled row instead of an outlined text field
  with a floating label, which was taller than everything around it and read as a
  stray form on the page.
- The size chips share the row width with `weight(1f)` and draw one line each.
  Wrapped labels squeezed "Larger" into a single letter per line.
- The settings scroll keeps its proportional place when the font scale changes:
  every row re-measures, so the pixel offset pointed at different content and the
  page appeared to jump.

### 0.31.8

- Title bars read "N posts loaded". The blog header used to show the blog's own
  post count, which is not what the feed holds; it now counts what is on the phone.
- Settings says plainly that frequent background checks cost battery, and that
  continuous checks keep a service running.
- `AppCache.readActivity` (persisted) records activity the reader has opened.
  Tumblr keeps saying an item is unread until it is read on the web, which is why
  the dots never went away. Opening a row clears its dot, "Clear new" in the
  Activity header clears them all, and the header counts only what is still new.

### 0.31.9

- Settings > Data has a picture cache limit: No limit, 100, 250, 500 or 1000 MB.
  `AppSettings.cacheLimitMb` feeds `ImageCache.bytesFor`, and `ImageCache.apply`
  rebuilds Coil's loader at the new size so the change takes effect without a
  restart. Coil evicts least recently used files, and `ImageCache.trim` deletes the
  oldest by mtime on launch and on every change, down to ninety percent of the cap.
  The row under it reports how much is on disk.

### 0.32.0

- Reaching the top of a feed now clears `AppCache.topKeys[key]` instead of leaving
  the last post id there. The anchor at the top is the header row, which has no
  post id, so the old id survived and the next launch resolved it and jumped back
  down past the top the reader had chosen. A blank key is ignored on restore.

### 0.32.1

- The "Embr is updated" reminder is gone: `InstallReturnReceiver`, its manifest
  entry, `Notify.showUpdated` and `Updates.scheduleReturnReminder`. Venus does not
  want a notification posted behind an update. The installer activity in its own
  task is the whole handoff, and the app returns through the installer or the
  launcher.

### 0.32.2

- A filled heart in My blog was impossible for a reblog. `isLiked` asked only for
  the post's own id, while a like sits on the post the reblog came from, so the
  trail has to be consulted. `InteractionIndex.likedKeyOf` returns the id that
  carries the like, `likedKeyOf` falls back through the trail root and then every
  trail entry, and `toggleLike` acts on that id. A reblog key belongs to one post,
  so an unlike on a trail root goes by id alone.
- `InteractionIndexTest` covers the reblog case.

### 0.32.3

- A blog's header has a message button. `TimelineScreen` takes `onMessageBlog`,
  `HomeScaffold` turns it into `MessengerSession.openConversation(blog)` and a
  switch to the Messages tab, and `MessagesScreen` consumes the target and loads
  `https://www.tumblr.com/messaging/<blog>` in the page it already keeps alive.
  Tumblr sends every messaging URL to a login page when unauthenticated, so the
  route is the one its own router accepts; whether the conversation opens itself
  depends on that page's behaviour and has not been seen working on a device.

### 0.32.4

- Leaving a screen mid-load used to print a cancellation as a failure, because
  `runCatching` and `catch (Exception)` both catch `CancellationException`.
  `Throwable.rethrowIfCancelled()` in `ui/Navigation.kt` is called first in every
  catch that turns a throwable into screen state, in `PostDetailScreen`,
  `DashboardScreen`, `TimelineScreen`, `ActivityScreen`, `LikesScreen` and
  `FollowingScreen`. Both notes-loading paths in the detail screen were converted
  from `runCatching` to a try/catch for the same reason.

### 0.33.0

- The dashboard header has an eye button left of search, backed by
  `AppSettings.hideSeenPosts`. Posts that have been on screen are recorded in
  `AppCache.seenPosts`, persisted with the rest of the cache, and filtered out of
  `visiblePosts` while the toggle is on. Recording pauses while the toggle is on,
  because marking rows as they appear would delete them from the list under the
  reader's finger. `AppCache.seenVersion` keys the filter, and Settings > Data has
  "Forget posts I have seen".

### 0.33.1

- Recording does not pause while the hide-seen toggle is on. The filter uses
  `hiddenIds`, a snapshot of `AppCache.seenPosts` taken in `LaunchedEffect(hideSeen)`
  when the toggle went on, so rows seen during a session are recorded and only
  hidden the next time the toggle is switched on. The 0.33.0 pause was wrong: it
  stopped the history growing at all while the button was on.

### 0.33.2

- A post is recorded as seen once it has been scrolled entirely past. The recorder
  keeps an index to post id map for the rows it has seen and writes the ids whose
  index is below `firstVisibleItemIndex`, so a row on screen is never counted and a
  jump that skips rows does not mark them.

### 0.33.3

- The post detail has a share button that fires `ACTION_SEND` with the post URL
  through `Intent.createChooser`. A real send-as-DM is not possible: the messaging
  service answers 401 to the OAuth token and to the web cookies, so only the
  WebView messenger can reach it, and that page has no scriptable compose-with-
  attachment. The share sheet hands the link to any app that can send it, and the
  official Tumblr app is installed on the Samsung.

### 0.33.4

- The share button is gone. Nothing in the app hands work to the official Tumblr
  application, by instruction on 2026-12-10.
- `ui/PostWebView.kt` shows `post.postUrl` in an in-app WebView with the shared
  cookie jar, third-party cookies off, and non-Tumblr hosts sent to the browser.
  The detail screen opens it from a globe button. It is the compromise for sending
  a post as a message: the web page's own controls are there, and the app does not
  need an endpoint it cannot sign.

### 0.33.5

- `ui/Hints.kt` wraps Material 3 `TooltipBox` so an icon can carry a long-press
  hint. Applied to the hide-seen toggle, search, the post globe and browser
  buttons, the blog message button and the dashboard tab, where the arrow means
  "back to where you were".
- Sending a post as a message is not offered anywhere on Tumblr's web post page
  either, which Venus checked. The in-app web view stays as a feature on its own.

### 0.33.6

- A `TooltipBox` wrapped around a `NavigationBarItem` takes the whole row: on a
  small screen one tab filled the bar, the others were pushed out, and the bar grew
  tall. `BottomItem` now takes a `hint` and wraps only its icon. Do not wrap a
  bottom-bar item in `Hint`.

### 0.33.7

- A save taps the vibration motor for 20 ms: `ui/Haptics.kt`, called from
  `rememberSaver` on success and from Save all when at least one file landed. The
  manifest gains the VIBRATE permission, which is normal and prompts for nothing.

### 0.33.8

- Cleared activity dots came back after a restart because `applyPersisted` never
  restored `readActivity` or `seenPosts`: both were written to the cache file and
  never read back. `ActivityReadTest` covers the round trip and failed before this
  fix. This is the same class of bug as the scroll positions in 0.27.1, so check
  both directions whenever a persisted field is added.
- `data/ActivityRead.kt` keys an item by its id and by a signature built from type,
  from blog, target blog, target post id and timestamp. Tumblr changes an item's id
  when it rolls more of the same event into it, so an id alone was not enough.
- The post detail pulls to refresh: the cached notes for that post are dropped and
  the first page is fetched again.

### 0.34.0 — send a post as a message

- The endpoint exists after all. Decompiling the official APK's Retrofit service
  found `POST /v2/chats/bulkshare/post` on api.tumblr.com, which is OAuth-signable:
  without auth it answers 401 code 5004, not 404, so it is not part of the private
  web surface that defeated the earlier probes.
- The body, from `qzj.a(pzj, ...)`, is JSON: `post_id`, `post_blog`, `blog` (the
  sender's blog), `text_content`, and `dm_conversations` as a list of objects with a
  `participants` field. A JSON body is not part of an OAuth 1.0a signature, so the
  request is signed with no body parameters.
- `ui/SendPostDialog.kt` lists the blogs this account follows, filters by name, and
  sends. The participant value is the recipient's canonical hostname; the official
  client builds it by joining the recipient and the sender, and which join it uses
  is not readable in the decompiled code. If Tumblr rejects the shape, the dialog
  shows its message verbatim, which is the next thing to fix.
- The nav bar's reveal threshold went from 12 to 48 px so a small upward motion
  does not bring it back, and the post detail's avatar now sits to the right of the
  blog name, as it does on the cards.

### 0.35.0 — a real inbox, and what Tumblr will not let an app do

Probed on the device with `--es probe messenger` (`data/MessengerProbeScreen.kt`,
logcat tag `MessengerProbe`). Results, all from her account:

- `POST https://api.tumblr.com/v2/chats/bulkshare/post` (the official client's own
  send endpoint) answers `404 code 5003 You are not authorized` to a valid user
  token, and `401 code 5004` unauthenticated. It is closed to other consumers, so
  sending through it is not possible.
- The web client uses a different, open surface on
  `https://www.tumblr.com/api/v2/conversations`, authorised by a bearer token kept
  in `sessionStorage.krakenSession`. `GET /api/v2/conversations?participant=<blog>`
  returns the inbox and `GET /api/v2/conversations/messages?participant=<blog>&conversation_id=<id>`
  returns the conversation. Both need `X-Version: redpop/3/0//redpop/` and
  `Accept: application/json;format=camelcase`; without them Tumblr answers 404.
- The same conversation object comes back with `messages: []`: Tumblr does not give
  a third-party reader the message list. Threads therefore open the messenger page
  at the right conversation, which is what `MessagesTab` does on tap.
- `POST /api/v2/conversations/messages` answers `401 code 1022 Unable to authorize`
  even when called from inside the messenger page with its own cookies, with and
  without `X-CSRF-Token` / `X-Tumblr-Formkey` (the page exposes neither). Sending
  from the app is refused at the server, so the Messages tab stays the place to
  send, and `SendPostDialog` says that in plain words instead of showing a raw 401.

Other changes: the follow list in the send dialog pages 20 at a time up to 400
(Tumblr caps a page at 20, so the first version showed a fraction of the follows),
`PostCard` carries a send button, the nav bar needs 48 px of upward travel to
return, and the post detail shows the blog avatar to the right of the name.

`HeadlessMessenger.session` had to read the token off the main thread: blocking the
main thread to wait for a WebView callback deadlocked the page load and timed out
every time. `HeadlessMessenger` awaits on `Dispatchers.IO` and `MessagesTab` calls it
inside `withContext(Dispatchers.IO)`.
