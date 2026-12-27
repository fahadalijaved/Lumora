#!/bin/bash
# The Androids the unit tests run on (@Config sdk 36, 34, 32), 150 MB each from Maven Central, with patience: fetched by the
# tests themselves, one refused download failed a whole run. A new sdk in a @Config: add it here and to the cache's key.
set -e
for V in 16-robolectric-13921718-i7 14-robolectric-10818077-i7 12.1-robolectric-8229987-i7; do
  D="$HOME/.m2/repository/org/robolectric/android-all-instrumented/$V"
  F="android-all-instrumented-$V.jar"
  [ -f "$D/$F" ] && continue
  mkdir -p "$D"
  curl -fsSL --retry 10 --retry-all-errors --retry-delay 15 -o "$D/$F.part" \
    "https://repo1.maven.org/maven2/org/robolectric/android-all-instrumented/$V/$F"
  mv "$D/$F.part" "$D/$F"
done
