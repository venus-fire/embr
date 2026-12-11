# Embr

<p align="center">
  <a href="https://github.com/venus-fire/embr/releases/latest/download/app-release.apk">
    <img src="https://img.shields.io/badge/%E2%AC%87%EF%B8%8F%20download-latest%20APK-ff5e1f?style=for-the-badge" alt="Download the latest APK" height="44">
  </a>
</p>

A Tumblr client for Android that shows you posts and nothing else. No ads, no
trackers, no analytics, no suggested content.

Embr is a native Kotlin app built with Jetpack Compose. It talks to the public
Tumblr v2 API over OAuth 1.0a and keeps what it fetches on the phone. Everything
it asks Android for is listed under [Permissions](#permissions), and that list is
short on purpose.

The button above downloads the newest release APK directly. Every release installs
over the last one, because the app is signed with its own key.

## What it does

- **Dashboard** with infinite scroll, per-blog colors and pull to refresh. The
  title counts the posts loaded so far. The navigation bar hides while you scroll
  down and returns when you scroll up.
- **Any blog**, opened from a post, a reblog author, an activity row, the
  following list, or the messenger. Each one carries a Follow button that knows
  whether you already follow it.
- **My blog**, with a menu of the blogs on your account and a plus to write a new
  post.
- **Likes** and **Following**, so your own history is one tap from your blog.
- **Activity**, which is the real notification feed: likes, replies, reblogs,
  follows, mentions, asks, poll results and milestones. New items carry a dot,
  opening one clears it, and Clear new in the header clears the rest.
- **Search** in two modes. This feed filters the posts already loaded by blog,
  title, text and tags without a request. All of Tumblr asks for the newest posts
  carrying a tag.
- **Filtered tags** in Settings hide any post carrying a tag you name, across the
  dashboard, your blog and search results.
- **Hide seen posts**: the eye button beside the search button leaves out what the
  dashboard had already scrolled past when you switched it on, so a feed can be
  scrolled again without re-reading it. A post counts as seen once you have gone
  past it, not when it appears, and the app keeps recording while the button is on,
  with the newer views taking effect the next time you switch it on. Settings >
  Data can forget that history.
- **Like and reblog** from any card. Double tapping a post likes it, with the
  double-tap window adjustable in Settings. Holding the reblog button offers a
  list of your blogs: the first sits under your finger, slide onto another and
  let go to send it there. A comment in the reblog box becomes your caption.
- **Write posts**: text, quote or link, with tags. Pictures come from Android's
  own photo picker, up to ten per post, and you can hold one and drag sideways to
  choose the order. The composer and the reblog box take the whole screen, so a
  stray tap cannot throw away what you have written.
- **Edit and delete** your own posts from the post detail.
- **Messages** opens as a native inbox: conversations, unread counts and the blog
  names come from Tumblr's own web API, read with the session the built-in browser
  already holds. Opening a conversation hands it to that browser, because Tumblr
  does not serve the message list to anything but its own page.
- **Send a post in a message** from the feed or from its detail. The picker lists
  every blog you follow; Tumblr refuses the send itself from a third-party app, and
  the picker says so and points at the conversation.
- **Open a post on Tumblr** from its detail. The button opens the real post page
  inside Embr, signed in with the same session, so anything the web post can do is
  there without leaving the app and without involving the official application.
  The icon buttons explain themselves on a long press.
- **Post detail** with the whole reblog chain, every author named and tappable,
  the date of the post, and its notes, which are cached, load as you scroll and
  refresh with a pull.
- **Media in the feed**: photos, mp4 video that plays in place, and audio that
  keeps playing from a thin card above the navigation bar once you scroll away.
  Hold any of it to save, or use Save all in the viewer to pull every image, the
  video and the audio from that post. Files land in `Downloads/Embr`, the phone
  gives a short buzz, and no storage permission is needed.
- **Image viewer**: tap any picture for full screen, pinch or double tap to zoom,
  pan to the edges, swipe sideways through the rest of the post, swipe down to
  close. A profile photo opens the same way.
- **Your place is kept**: each feed remembers the post you were reading and how
  far into it you were, restores it on a cold start, and the tab button jumps to
  the top and back again. Loading more posts, refreshing and updating the app do
  not lose it.
- **Your history is remembered**: posts you liked, here or anywhere else, show a
  filled heart, and posts you reblogged say which blog they went to.
- **Offline and instant**: feeds, notes and blog colors are cached to disk, so
  opening the app paints the last thing you were reading before any request is
  made. Pictures are cached too, and you can cap the space they use.
- **Notifications** for your activity feed and for unread messages, with a tap
  that opens the thing it was about. See [Background checks](#background-checks).
- **Updates itself**: on launch, and whenever you pull the dashboard, it checks
  GitHub for a newer release and offers it as a card with a progress bar while it
  downloads. Install it, skip that version, or stop the checks. A download is
  refused unless it is signed by the same key as the installed app, and every
  install goes through the system's own confirmation.
- **Appearance**: per-blog accents on or off, Material You, a six-role color
  palette you can edit with a picker or a hex code, and a text size setting that
  scales the whole app.
- **Messages** in a WebView running Tumblr's own messenger, kept alive for the
  whole session so switching tabs does not reload it. A blog's header carries a
  message button that opens the conversation with that blog.

## Background checks

Activity and messages are checked on a timer. Anything below fifteen minutes
needs a foreground service, and Android requires a service to show an ongoing
notification, so there are two modes:

- **Background checks** alone: a job every 15, 30, 60 or 120 minutes. Android
  picks the moment and may delay it to save power.
- **Continuous checks** as well: a notification stays in the shade and the
  interval can go as low as one minute. That notification names the interval in
  force and changes the moment you pick a different one.

Frequent checks cost battery, and continuous checks cost more, because the phone
wakes to reach Tumblr and a service stays running. Settings says this where the
controls are.

A reboot ends both the timer and the service. The Start checks after a reboot
switch brings them back without opening the app first.

Messages are read by asking the messenger page in the WebView the app already
keeps open, because Tumblr has no messaging endpoint the app can call. Activity
notifications do not depend on that page.

Granting the battery exemption from Settings is worth doing. Without it Android
is free to skip or delay the checks.

## What it does not do

- No ads, promoted posts, or "recommended for you" rows.
- No crash reporting. If it breaks, it breaks quietly on your phone.
- No feed reordering. The dashboard endpoint takes no sort parameter, so the
  order is Tumblr's ranking. Sorting the twenty posts of one page inside the app
  would make each page look chronological while the pages stayed ranked, which
  reads as broken.
- No messaging API. The Messages tab loads Tumblr's own web messenger in a
  WebView. It shares the session the sign-in left behind, so it opens signed in
  and does not ask again.

## Limits

- **The dashboard runs out.** Tumblr hands out twenty posts at a time by offset
  and stops serving once you are far enough down, either by repeating posts or by
  returning nothing. The app stops when a page brings nothing new. A blog's own
  timeline is chronological and keeps going as far back as the blog goes.
- **A reblog has no timestamp of its own.** The chain behind a post carries the
  blog, the text and whether it is the root, but no time for each generation. Only
  the post's own date appears, at the top of its detail view.
- **Unread messages come from the page, not from an API.** Tumblr exposes no
  messaging endpoint: requests for conversation data answer `401` to the app's
  OAuth token and to its web cookies alike. The count is read by asking the
  messenger page, which is why it depends on that page keeping its session.
- **Activity read state is local.** Tumblr keeps calling an item unread until it
  is read on the web, so Embr tracks which ones you have opened.

## Cache and storage

Feeds, notes, themes and read state live in one small file inside the app's
private storage. Pictures live in a directory beside it, and Settings > Data takes
a limit of 100 MB, 250 MB, 500 MB or 1 GB for them, with no limit as the default.
Past the limit the pictures used least recently are deleted, at launch and as soon
as you change the setting. Clear cache empties the feeds and themes. Uninstalling
removes everything.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Talking to Tumblr, GitHub and the messenger |
| `REQUEST_INSTALL_PACKAGES` | Handing a downloaded update to the system installer |
| `POST_NOTIFICATIONS` | Activity and message notifications |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | Continuous checks |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Asking you to exempt the background check from power saving |
| `RECEIVE_BOOT_COMPLETED` | Restarting the checks after a reboot, only when you turn that on |

No storage, location, contacts, camera or microphone.

## Install

Download the APK from [Releases](../../releases) and open it. Android warns about
installing from outside the Play Store, which is expected because the app is not
published there. Authorize your Tumblr account once, inside the app.

## Bugs and feature requests

Bugs and feature requests go to the
[issue tracker](https://github.com/venus-fire/embr/issues). One issue per thing
keeps them findable and keeps a fix attached to a single report.

For a bug, say what you did, what you expected and what happened instead, and add
the Embr version from Settings > About, the Android version and the phone model.
Tumblr's own limits are worth reading in [Limits](#limits) first, because a feed
that stops loading and an activity dot that will not clear are both Tumblr's
behaviour, not a fault in the app.

Feature requests are read and often built. Say which post or screen you mean and
what you would do with the feature, which is more useful than a name for it.

## Build

Requires JDK 21 and the Android SDK with platform 36. The Gradle wrapper is in the
repo, so the rest is one command.

```sh
cp secret.properties.example secret.properties   # fill in your Tumblr app
./gradlew :app:assembleDebug
```

The APK lands at `app/build/outputs/apk/debug/app-debug.apk`. A release build,
`./gradlew :app:assembleRelease`, needs a signing key configured in
`keystore.properties`. `AGENTS.md` describes that setup.

`secret.properties` holds the OAuth consumer key and secret for your registered
Tumblr application, plus the callback URL and the default blog. It is gitignored,
and nothing else needs configuring.

## Privacy

Nothing leaves the phone except requests to `api.tumblr.com`, `github.com` for the
update check, and `tumblr.com` for the messenger page you opened. There is no
analytics SDK, no crash reporter, and no third-party network code beyond OkHttp
and Coil.

On the phone it keeps the OAuth token in app-private preferences, the tumblr.com
session that sign-in leaves behind so the messenger works, your appearance and
filter settings, a cache file of the feeds, notes, blog colors, read activity and
which posts you liked or reblogged, cached pictures, the downloaded update, and
whatever you choose to save under `Downloads/Embr`. Signing out clears the token,
the web session and the cache. Uninstalling removes all of it except the
downloads.

## License

MIT.
