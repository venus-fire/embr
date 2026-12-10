# Embr

A Tumblr client for Android that shows you posts and nothing else: no ads, no
trackers, no analytics, no suggested content.

Embr is a native Kotlin app built with Jetpack Compose. It talks to the public
Tumblr v2 API over OAuth 1.0a and keeps everything on the phone. It asks for two
permissions: `INTERNET`, and `REQUEST_INSTALL_PACKAGES` so it can hand a
downloaded update to the system installer.

## What it does

- **Dashboard** with infinite scroll, per-blog colors and pull to refresh. The
  navigation bar hides while you scroll down and returns when you scroll up.
- **Any blog**, opened from a post, a reblog author, an activity row or the
  following list.
- **My blog**, with a menu of the blogs on your account.
- **Likes** and **Following**, so your own history is one tap from your blog.
- **Activity**, which is the real notification feed: likes, replies, reblogs,
  follows, mentions, asks, poll results and milestones.
- **Like and reblog** from any card. Double tapping a post or its image likes it.
  Holding the reblog button offers a list of your blogs: slide onto one and let
  go to send it there. A comment in the reblog box becomes your caption.
- **Post detail** with the whole reblog chain, every author named and tappable,
  and the notes list.
- **Media in the feed**: photos, mp4 video that plays in place, and audio that
  keeps playing from a thin card above the navigation bar once you scroll away.
  Hold any of it to save, or use Save all in the viewer to pull every image, the
  video and the audio from that post. Files land in `Downloads/Embr` and no
  storage permission is needed.
- **Image viewer**: tap any picture for full screen, pinch or double tap to zoom,
  pan to the edges, swipe sideways through the rest of the post, swipe down to
  close.
- **Your history is remembered**: posts you liked, here or anywhere else, show a
  filled heart, and posts you reblogged say which blog they went to.
- **Offline and instant**: feeds and blog colors are cached to disk, so opening
  the app paints the last thing you were reading before any request is made.
- **Updates itself**: on launch it checks GitHub for a newer release and offers
  it as a card at the top of the dashboard. Install, skip that version, or stop
  the checks. Nothing is installed without the system's own confirmation.
- **Appearance**: per-blog accents on or off, Material You, or a six-role color
  palette you can edit with a picker or a hex code.

## What it deliberately does not do

- No ads, promoted posts or "recommended for you" rows.
- No crash reporting. If it breaks, it breaks quietly on your phone.
- No push notifications.
- **No messaging API exists.** The Messages tab loads Tumblr's own web messenger
  in a WebView, and it does need a sign-in of its own: Tumblr's web session is
  separate from the OAuth token the rest of the app uses, and the page shows its
  login form the first time. Once signed in there, the page stays alive for the
  whole app session, so the conversation you were reading survives a tab switch.

## Install

Grab the APK from [Releases](../../releases) and install it. Android will warn
about installing from outside the Play Store; that is expected, the app is not
published there.

The app is signed with its own key, so a future release installs straight over
this one. You authorize your Tumblr account once, inside the app.

## Build

Requires JDK 21 and the Android SDK with platform 36. The Gradle wrapper is in the
repo, so the rest is one command.

```sh
cp secret.properties.example secret.properties   # fill in your Tumblr app
./gradlew :app:assembleDebug
```

The APK lands at `app/build/outputs/apk/debug/app-debug.apk`. For a release
build, `./gradlew :app:assembleRelease` needs a signing key configured in
`keystore.properties`; `AGENTS.md` describes that setup.

`secret.properties` holds the OAuth consumer key and secret for your registered
Tumblr application, plus the callback URL and the default blog, and is
gitignored. Nothing else needs configuring.

## Privacy

Nothing leaves the phone except requests to `api.tumblr.com`. There is no
analytics SDK, no crash reporter, and no third-party network code beyond OkHttp
and Coil.

What it keeps on the phone: the OAuth token in app-private preferences, your
appearance settings, a cache file of the feeds, blog colors and which posts you
liked or reblogged, and whatever you choose to save under `Downloads/Embr`.
Uninstalling removes all of it except the downloads.

## License

MIT.
