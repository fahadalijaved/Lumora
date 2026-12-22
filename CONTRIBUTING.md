# Contributing to Lumora

Pull requests are welcome, and small ones are welcome too. A typo fix is a real contribution; so is
a colour you think is wrong.

This file is the short version of everything that is easy to get wrong here. None of it is meant to
slow you down — it exists so your PR doesn't bounce for a reason you had no way to guess.

## Building

```
./gradlew :app:assemblePhoneDebug
```

JDK 21 or newer, `compileSdk 37.1` (Compose 1.13 beta), `minSdk 26`. No credentials needed: clone
it and it builds.

There are two flavours. `phone` is the app. `tv` is an Android TV build that is **parked** — CI
builds and releases only the phone APK, and public text does not advertise it. Its source lives in
`src/tv` and keeps its own screens, its own player and its own look. Please don't make phone screens
"work on TV", and don't put TV changes in `main/player`.

## Running the tests

```
./gradlew :app:testPhoneDebugUnitTest
```

Please run these before opening a PR. They run on every push and every pull request, and a few of
them are contracts rather than ordinary tests:

- **`SettingsKeysTest` is a frozen table.** It records the key, kind and default of every stored
  preference, so that updating the app never silently changes a setting for someone who already has
  it. If a build fails here, the test has done its job: it has caught a default changing. Changing
  the table to make the build pass is almost never the right fix. If the default genuinely should
  change, say so in the PR and add a dated comment next to the entry explaining why.
- **`ArtPaletteTest`** holds the palette's contrast contract (4.5:1 for text, 7:1 for ink on the
  page) across 5,000 generated colour pairs. A new palette role needs its own check and fallback.
- **`NoSeslLeftTest`** keeps Samsung's SESL / One UI library, its icons and its fonts out of the
  build. They were removed deliberately.
- **Screen tests** render pages at cover-screen and unfolded widths:
  `./gradlew :app:testPhoneDebugUnitTest -Pscreens --tests '*<Screen>ScreenTest*'`, with the
  pictures in `app/build/screens`.

Android Lint also runs on every PR (`./gradlew :app:lintPhoneDebug`). Its report is uploaded as an
artifact. It does not fail the build yet.

## The design, in four lines

Lumora is **Material 3 Expressive in Compose**, dark by default, and its colours come from the artwork
you are looking at — "the title is the theme". Some consequences worth knowing before you write UI:

- **Use the kit** in `ui/m3e/components` (`LumoraTopAppBar`, `LumoraTiles`, `LumoraChoice`,
  `LumoraIcons`, and the rest). A missing piece is added to the kit, not copied into a page.
- **No Samsung One UI anything**, no iOS-style glass.
- **Dark, light and Pure black all have to work.** Look at dark first: it is what the design is tuned for.
- **Colours come from roles**, never from a raw artwork colour: `art`, `page(dark)`, `onAccent`.
  Every role is contrast-checked before it reaches the screen.
- **A title always opens its own full page.** Side-by-side is for a page's own two halves
  (Settings, Downloads, Explore addons) from 800dp, never a list of titles beside a title.

## Performance rules that were learned the hard way

- Nothing may run behind the loading curtain or an overlay the user can't see through: no tab
  preloading, no trailer warm-ups, no shimmer clocks.
- No per-frame allocation, `saveLayer`, blur or gradient in a draw pass.
- Never bulk-prefetch backdrops. A backdrop is ~200 KB; warming one per row card starves the
  connection and the hero turns up blank.
- Artwork has its own HTTP client with its own connection pool. Don't move image loads onto the
  shared one.
- A download in progress is written to **internal storage**, never `Android/data`. That path is
  served by MediaProvider over FUSE, and a large torrent reopening its file there made MediaProvider
  abort repeatedly and the phone reboot.

## Opening a pull request

- One subject per PR. Four small PRs are easier to review and land than one big one.
- Say **what you ran it on**. "Unit tests pass" and "I tried it on a phone" are different claims,
  and both are useful — just be clear which one you are making.
- Say if you changed anything **stored**: a preference default, a database column, a file layout.
  Those affect people who already have the app installed.
- Tests for behaviour you changed, where there is something to assert.
- CI must be green. The unit tests block merging; lint does not, yet.

## Reporting a bug

A `adb logcat` capture gets a bug fixed fastest. If the app crashed on a release build, the stack
trace will be obfuscated — `adb shell dumpsys dropbox --print` has the crash, and the mapping file
for each release is attached to its GitHub Release as an artifact, so it can be retraced.

Say which phone, which Android version, and whether it was folded or unfolded if that matters.

## Licence

Lumora is GPL-3.0. By contributing you agree your work is licensed the same way.
