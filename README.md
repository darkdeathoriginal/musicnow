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

## How it works

| Part | Where |
| --- | --- |
| Engine (youtubei.js + googlevideo) | `engine/src`, bundled to `app/src/main/assets/engine/engine.js` |
| Hidden WebView that runs it, with network and file access through Kotlin | `app/.../engine` |
| Joining tracks and writing tags, in place of ffmpeg | `app/.../media` |
| Queue, history and foreground service | `app/.../download` |
| Compose UI | `app/.../ui` |

## Building

Needs JDK 21 and Android SDK 37. Android 10 or newer on the phone.

```
gradlew :app:assembleRelease        # app/build/outputs/apk/release/app-release.apk
gradlew :app:testDebugUnitTest
```

After changing `engine/src`, run `npm install` once and `npm run build` in `engine`. `npm test` covers format
selection and `npm run smoke -- <folder>` checks the engine against live YouTube.

The release build is signed with the local debug key so it can be installed by hand. Use your own key before
giving it to anyone else.

## Licence

GPL-3.0-or-later with the additional terms in [NOTICE](NOTICE); see [LICENSE](LICENSE). Download only what you
have the right to; YouTube's terms restrict downloading.
