# Embr

A Tumblr client for Android that shows you posts and nothing else: no ads, no
trackers, no analytics, no suggested content.

Embr is a native Kotlin app built with Jetpack Compose. It talks to the public
Tumblr v2 API over OAuth 1.0a, stores nothing on a server, and ships with
`INTERNET` as its only permission.

## What it does

- **Dashboard** with infinite scroll, per-blog colours and a pull to refresh.
- **Any blog**, opened from a post, a tag or an activity row.
- **My blog**, with a menu of the blogs on your account.
- **Likes** and **Following**, so your own history is one tap from your blog.
- **Activity**, which is the real notification feed: likes, replies, reblogs,
  follows, mentions, asks, poll results and milestones.
- **Like and reblog** from any card. A double tap likes, the way the official
  app does. The reblog box takes a comment, which becomes your caption.
- **Post detail** with the whole reblog chain, the notes list and every author
  named and tappable.
- **Appearance**: per-blog accents on or off, Material You, or a six-role colour
  palette you can edit with a picker or a hex code.

## What it deliberately does not do

- No direct messages. The public API has no messaging endpoint, and reaching the
  web client's internal one would mean shipping your Tumblr session cookie.
- No ads, promoted posts or "recommended for you" rows.
- No crash reporting. If it breaks, it breaks quietly on your phone.

## Install

Grab the APK from [Releases](../../releases) and install it. Android will warn
about installing from outside the Play Store; that is expected, the app is not
published there.

The app is signed with its own key, so a future release installs straight over
this one. You will need to authorize your Tumblr account once, inside the app.

## Build

Requires JDK 21, the Android SDK with platform 36, and Gradle 8.14.

```sh
cp secret.properties.example secret.properties   # fill in your Tumblr app
./gradlew :app:assembleDebug
```

`secret.properties` holds the OAuth consumer key and secret for the registered
Tumblr application and is gitignored. Nothing else needs configuring: the
application id, callback and blog are read from it at build time.

## Privacy

Nothing leaves the phone except requests to `api.tumblr.com`. There is no
analytics SDK, no crash reporter, and no third-party network code beyond OkHttp
and Coil. The OAuth token is stored in the app's private preferences.

## License

MIT.
