<p align="center">
  <img src="docs/screenshots/header.jpg" alt="Lumora" width="100%">
</p>

<p align="center">
  <b>IPTV and Stremio for Android phones, Folds and TVs.</b><br>
  Material 3 Expressive, always dark, and every title paints the app in its own colours.<br>
  Lumora ships with <b>no content</b>: you bring your own playlists and addons.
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

**IPTV**
- M3U / M3U8 playlists (URL or file, gzip, headers, DRM) and Xtream Codes logins: live, movies and series
- XMLTV TV guide, catch-up, favourites, "Events now", multiview and an "On now" home-screen widget
- Huge playlists stream in a little at a time, and refreshes never lose a rename or password

**Stremio**
- Sign in with Stremio to bring your addons, or install any addon by link
- Torrents play right away; debrid services in your addons make them start faster

**Watching**
- Media3 player: HLS, DASH, MPEG-TS, Widevine / ClearKey, FFmpeg audio decoding
- Skip intro and recap (IntroDB, AniSkip), up next, sleep timer, picture-in-picture
- Subtitles from OpenSubtitles that remember your choice; Chromecast to hand the stream to the TV
- Gestures: brightness, volume, seek, change channel; downloads for offline viewing

**Yours**
- Profiles with a PIN lock and parental controls
- Trakt and Simkl sync for watch history

**Made for the Fold**
- The cover screen gets the phone layout; unfolded, a navigation rail and wide pages

<p align="center">
  <img src="docs/screenshots/fold-home.jpg" width="49%" alt="Home on the unfolded Fold">
  <img src="docs/screenshots/fold-series.jpg" width="49%" alt="Series page on the unfolded Fold">
</p>

**Android TV app**
- Its own remote-first app (not the phone app stretched): artwork-first rows, its own player
- Tonight (what fits before bed), Instant peek (hold OK for info, quality and play), Ambient room light
- Add playlists and addons from your phone by scanning a QR code

## Download

GitHub Actions builds Lumora:

- **Debug build**: every push to `main` builds the phone and TV debug APKs (signed with the team's
  debug key, so they install over earlier debug builds). Open the latest run under Actions and
  download `lumora-debug-<run>`.
- **Release build**: push a tag like `v0.2.0` and the signed release APKs (`Lumora-0.2.0-phone.apk`,
  `Lumora-0.2.0-tv.apk`) are published as a GitHub Release. "Run workflow" builds them without a Release.

Licensed under GPL-3.0 (see `LICENSE`).

## Build

Needs JDK 21+ and Android SDK platform 37.1 (Compose 1.13.0-beta02 asks for it). Every dependency comes from Google's Maven and Maven
Central: no GitHub Packages credentials (old `gpr.user` / `gpr.token` lines in `local.properties`
are no longer read and can be dropped).

```
./gradlew :app:assemblePhoneDebug :app:assembleTvDebug
./gradlew :app:testPhoneDebugUnitTest :app:testTvDebugUnitTest
```

## Next

- The TV app at NuvioTV's level: a screen-by-screen redesign
- An optional libmpv playback engine

## Layout

```
data/m3u        M3U parser
data/db         Room entities + DAOs (playlists, channels, favorites)
data/           PlaylistRepository (download → temp file → transactional import)
ui/             phone screens (Compose, Material 3 Expressive; the kit is ui/m3e/components)
src/tv          the Android TV app (its own screens, player and theme)
player/         PlayerActivity, GestureLayer, StreamSourceFactory (headers + DRM)
```
