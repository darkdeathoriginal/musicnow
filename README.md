# MusicNow

An Android app that searches YouTube and saves songs and videos to your phone.

**Based on [Raganork-MD](https://github.com/souravkl11/raganork-md) by Sourav K.** The YouTube engine is a
modified port of that project's `plugins/utils/yt-engine.js`, `yt-auth.js` and `yt.js`. MusicNow is a separate
app and is not an official Raganork-MD release.

## What it does

- Search by name, paste a link, or use Share in the YouTube app
- Audio as M4A (tags and cover art) or Opus (title and artist)
- Video at any quality YouTube offers: MP4 where H.264 exists, WebM above that
- Two downloads at a time, in the background, with progress notifications
- Files go to `Music/MusicNow` and `Movies/MusicNow`

## Signing in

Signed out, YouTube stops most downloads after about a minute of media. For full songs, tap the account icon and
sign in with the code shown. The sign-in is stored only on the phone and left out of backups. Google may restrict
accounts used with unofficial apps, so prefer a spare one.

The original bot also generates BotGuard tokens to pass YouTube's bot check. MusicNow deliberately does not.

## Updates

MusicNow asks GitHub for a newer release when you open it, at most twice a day, and offers to install it. You can
also check from the account icon. The first time, Android asks you to allow installs from MusicNow.

To publish one, set the version in `app/build.gradle.kts`, build, and tag the release with the same version:

```
gradlew :app:assembleRelease
gh release create v1.2.0 app/build/outputs/apk/release/app-release.apk --target main --title "MusicNow 1.2.0" --notes "What changed"
```

- The repository has to be public, because the app reads releases without signing in.
- Every release must be signed with the same key. Android refuses an update signed with another one. The key is read
  from `musicnow-signing` in your user folder; keep a backup of that folder and never commit it.
- Drafts and pre-releases are ignored.

## How it works

| Part | Where |
| --- | --- |
| Engine (youtubei.js + googlevideo) | `engine/src`, bundled to `app/src/main/assets/engine/engine.js` |
| Hidden WebView that runs it, with network and file access through Kotlin | `app/.../engine` |
| Joining tracks and writing tags, in place of ffmpeg | `app/.../media` |
| Queue, history and foreground service | `app/.../download` |
| Updates from GitHub Releases | `app/.../update` |
| Compose UI | `app/.../ui` |

## Building

Needs JDK 21 and Android SDK 37. Android 10 or newer on the phone.

```
gradlew :app:assembleRelease        # app/build/outputs/apk/release/app-release.apk
gradlew :app:testDebugUnitTest
```

After changing `engine/src`, run `npm install` once and `npm run build` in `engine`. `npm test` covers format
selection and `npm run smoke -- <folder>` checks the engine against live YouTube.

Without that signing folder, release builds fall back to your local debug key. They install fine, but can't update an
app signed with the published key.

## Licence

GPL-3.0-or-later with the additional terms in [NOTICE](NOTICE); see [LICENSE](LICENSE). Download only what you
have the right to; YouTube's terms restrict downloading.
