#!/bin/sh
# Rebuilds the libraries Lumora's plugin sandbox lends to scrapers that ask for them with
# require(): cheerio (HTML) and crypto-js. Each becomes one self-contained file in
# app/src/main/assets/plugins/lib, evaluated before a scraper only when its code names it.
#
# Versions are pinned in package-lock.json. Node's own util and stream are replaced by two tiny
# stand-ins (shims/): cheerio.load() never streams, its parsers only need the classes to exist.
# Licences: every bundled package is credited in app/src/main/res/raw/third_party_notices.txt.
set -e
cd "$(dirname "$0")"
npm ci --ignore-scripts --no-audit --no-fund
ESB=./node_modules/@esbuild/linux-x64/bin/esbuild
OUT=../../app/src/main/assets/plugins/lib
COMMON="--bundle --minify --format=iife --platform=browser --target=es2020 --legal-comments=eof"
$ESB src/cheerio-entry.js $COMMON --alias:util=./shims/util.js --alias:stream=./shims/stream.js --outfile=$OUT/cheerio.js
$ESB src/cryptojs-entry.js $COMMON --outfile=$OUT/crypto-js.js
