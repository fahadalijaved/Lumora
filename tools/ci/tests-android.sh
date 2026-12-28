#!/bin/bash
# The Androids the unit tests run on (@Config sdk 36, 34, 32), 150 MB each, with patience: fetched by the tests themselves,
# one refused download failed a whole run. Google's mirror of Maven Central first (it doesn't turn GitHub's machines away),
# then Central itself; a connection that stalls is dropped after 30 s, and each file is held against its checksum.
# A new sdk in a @Config: add it here and to the cache's key.
set -e
for V in 16-robolectric-13921718-i7 14-robolectric-10818077-i7 12.1-robolectric-8229987-i7; do
  P="org/robolectric/android-all-instrumented/$V"
  F="android-all-instrumented-$V.jar"
  D="$HOME/.m2/repository/$P"
  [ -f "$D/$F" ] && continue
  mkdir -p "$D"
  for TRY in 1 2 3 4; do
    for FROM in https://maven-central.storage-download.googleapis.com/maven2 https://repo1.maven.org/maven2; do
      GET="curl -fsSL --connect-timeout 20 --speed-limit 100000 --speed-time 30 --max-time 300"
      $GET -o "$D/$F.part" "$FROM/$P/$F" && SUM=$($GET "$FROM/$P/$F.sha1") || continue
      if [ "$(sha1sum "$D/$F.part" | cut -d' ' -f1)" = "${SUM:0:40}" ]; then mv "$D/$F.part" "$D/$F"; break 2; fi
    done
    sleep 15
  done
  [ -f "$D/$F" ] || echo "::warning::$V couldn't be fetched; the tests will try themselves"
done
