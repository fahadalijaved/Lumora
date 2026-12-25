<p align="center">
  <img src="docs/screenshots/header.jpg" alt="Lumora" width="100%">
</p>

<p align="center">
  <b>IPTV and Stremio for Android phones and Folds.</b><br>
  Material 3 Expressive, made for the Fold too, in 20 languages.<br>
  Lumora ships with <b>no content</b>: you bring your own playlists and addons.
</p>

<p align="center">
  <a href="https://github.com/fahadalijaved/Lumora/releases/latest"><img src="https://img.shields.io/github/v/release/fahadalijaved/Lumora?include_prereleases&label=download&color=FFA64A" alt="Download"></a>
  <a href="https://github.com/fahadalijaved/Lumora/actions/workflows/debug.yml"><img src="https://img.shields.io/github/actions/workflow/status/fahadalijaved/Lumora/debug.yml?branch=main&label=build" alt="Build"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-F0506E" alt="Android 8.0+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-C8407A" alt="GPL-3.0"></a>
</p>

<p align="center">
  <img src="docs/screenshots/phone-home.jpg" width="24%" alt="Home">
  <img src="docs/screenshots/phone-movie.jpg" width="24%" alt="Movie page">
  <img src="docs/screenshots/phone-series.jpg" width="24%" alt="Series page">
  <img src="docs/screenshots/phone-movies.jpg" width="24%" alt="Movies">
</p>
<p align="center">
  <img src="docs/screenshots/phone-more-like-this.jpg" width="24%" alt="More like this">
  <img src="docs/screenshots/phone-library.jpg" width="24%" alt="Library and downloads">
  <img src="docs/screenshots/phone-addons.jpg" width="24%" alt="Stremio addons">
</p>

## Features

**The title is the theme**
- Every title's artwork sets the colours of the page, the buttons and a slowly breathing backdrop
- Trailers play right inside a card or a window grown out of the poster (Wi-Fi only, never in power saver)
- Moods (Tense, Cosy, Mind-bending...), Top 10 rows, "Pick up where you left off" with the time it ends
- Dark, Light or Pure black (true black for OLED screens)

**What to watch**
- **For you**: a row picked from what you watch, worked out on your phone and never sent anywhere
- **Pick for me**: one title and a Play button, for the nights you can't decide
- Rows with what's popular on Netflix, Prime Video, Apple TV+, Disney+ and others, played from your own sources

**IPTV**
- M3U / M3U8 playlists (URL or file, gzip, headers, DRM) and Xtream Codes logins: live, movies and series
- XMLTV TV guide, catch-up, favourites, "Events now", multiview and an "On now" home-screen widget
- Huge playlists stream in a little at a time, and refreshes never lose a rename or password

**Stremio**
- Sign in with Stremio to bring your addons, or install any addon by link
- Torrents play right away; debrid services in your addons make them start faster
- Plugins: scraper repositories in Nuvio's format, each run in a sandbox that never sees your accounts or files

**Watching**
- Media3 player: HLS, DASH, MPEG-TS, Widevine / ClearKey, FFmpeg audio decoding
- Skip intro and recap (IntroDB, AniSkip), up next, sleep timer, picture-in-picture
- Subtitles from OpenSubtitles that remember your choice; Chromecast to hand the stream to the TV
- Gestures: brightness, volume, seek, change channel; downloads for offline viewing

**Yours**
- 20 languages: English, العربية, বাংলা, Deutsch, Español, Français, हिन्दी, Bahasa Indonesia, Italiano, 한국어,
  Bahasa Melayu, Nederlands, Polski, Português (Brasil), Română, Русский, Svenska, Türkçe, اردو, 简体中文
- Profiles with a PIN lock and parental controls
- Trakt and Simkl sync for watch history

**Made for the Fold**
- The cover screen gets the phone layout; unfolded, a navigation rail and wide pages

<p align="center">
  <img src="docs/screenshots/fold-home.jpg" width="49%" alt="Home on the unfolded Fold">
  <img src="docs/screenshots/fold-series.jpg" width="49%" alt="Series page on the unfolded Fold">
</p>

## Download

Grab the latest APK from **[Releases](https://github.com/fahadalijaved/Lumora/releases/latest)**:

`Lumora-<version>.apk` runs on phones, tablets and Folds with Android 8.0 or newer.

Lumora is a personal project, early and moving fast: expect rough edges, and please
[open an issue](https://github.com/fahadalijaved/Lumora/issues) when something breaks.
Fresh debug builds of every commit are attached to the runs under
[Actions](https://github.com/fahadalijaved/Lumora/actions/workflows/debug.yml) (needs a GitHub login).

## Getting started

1. Open Lumora and add a source: an M3U link or file, an Xtream Codes login, or
   *Sign in with Stremio* to bring over your addons (or install any addon by its link).
2. Optional: connect Trakt or Simkl in Settings to sync what you watch.

## Build it yourself

Needs JDK 21+ and Android SDK platform 37.1 (Compose 1.13 asks for it). Every dependency comes
from Google's Maven and Maven Central.

```
./gradlew :app:assemblePhoneDebug
./gradlew :app:testPhoneDebugUnitTest
```

- Release builds (`assemblePhoneRelease`) are signed when a
  `keystore.properties` next to `settings.gradle.kts` names your key (`storeFile`, `storePassword`,
  `keyAlias`, `keyPassword`).
- Trakt and Simkl need your own app keys in `local.properties`: `trakt.clientId`,
  `trakt.clientSecret`, `simkl.clientId`. Without them those rows say "Not set up in this build".
- CI: `.github/workflows/debug.yml` builds the debug APK on every push; pushing a `v*` tag runs
  `release.yml`, which publishes the signed APK as a GitHub Release.

## Project layout

```
app/src/main          the phone app and everything shared
  data/               playlists, Room database, M3U parser, Xtream, XMLTV guide, Stremio,
                      torrents, downloads, Trakt / Simkl, subtitles, skip segments
  player/             the phone player (Media3, gestures, headers + DRM, Chromecast)
  multiview/          several channels at once
  ui/                 phone screens in Compose; the shared kit is ui/m3e/components
app/src/tv            an Android TV app (not released yet)
app/src/test*         unit and screenshot tests (Robolectric)
```

## Contributing

Issues and pull requests are welcome; [CONTRIBUTING.md](CONTRIBUTING.md) has the short version of how things
are done here. Look at a change in dark first, then in light, and add a test for what you fix.

**Your language reads wrong, or is missing?** Each one is a single file,
`app/src/main/res/values-<language>/strings.xml`. Fix the line and send it, or see
[tools/i18n/strings.py](tools/i18n/strings.py) to add a new language.

## Disclaimer

Lumora is a player. It doesn't provide, host or link to any channels, movies or shows, and it
comes with no playlists or addons. You are responsible for the sources you add and for having the
right to watch what they offer. Lumora isn't affiliated with Stremio, Trakt, Simkl or any IPTV
provider.

## Credits

Built with [Jetpack Compose](https://developer.android.com/compose) and Material 3 Expressive,
[Media3 / ExoPlayer](https://github.com/androidx/media) with
[Jellyfin's FFmpeg decoder](https://github.com/jellyfin/jellyfin-androidx-media),
[libass](https://github.com/libass/libass) through [libass-android](https://github.com/peerless2012/libass-android),
[libtorrent4j](https://github.com/aldenml/libtorrent4j), [Coil](https://github.com/coil-kt/coil),
[QuickJS](https://bellard.org/quickjs/) through [quickjs-kt](https://github.com/dokar3/quickjs-kt)
(with [cheerio](https://github.com/cheeriojs/cheerio) and [crypto-js](https://github.com/brix/crypto-js)
lent to plugins that need them),
[OkHttp](https://github.com/square/okhttp) and Room. Metadata from the
[Stremio addon protocol](https://github.com/Stremio/stremio-addon-sdk) (Cinemeta), skip times from
IntroDB and [AniSkip](https://aniskip.com), subtitles from [OpenSubtitles](https://www.opensubtitles.com).
Streaming-service rows come from the [Streaming Catalogs](https://github.com/rleroi/Stremio-Streaming-Catalogs-Addon)
addon by rleroi, with JustWatch's data. Plugins use the scraper format of [Nuvio](https://github.com/NuvioMedia)'s community repositories,
so those repositories work in Lumora as they are.
Fonts: Google Sans Flex, Roboto Flex and Bricolage Grotesque (SIL Open Font License).

## License

[GPL-3.0](LICENSE) © fahadalijaved
