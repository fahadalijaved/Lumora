#!/usr/bin/env python3
"""Fetches what the screen renders are drawn with (src/test/.../screens, -Pscreens).

The renders run without a network: FixtureInterceptor answers every request from
<out>/http/<host>_<path with / and = as _>. This fills that folder from the same two public hosts
the app itself asks (Cinemeta for the lists, MetaHub for the art), so a render shows real pages.
Nothing here is committed: the art belongs to its owners. A file already there is kept.

Usage: fetch_fixtures.py [out]   (default ~/lumora-design-refs/fixtures, where the build looks)
"""
import concurrent.futures as futures
import json
import pathlib
import sys
import time
import urllib.parse
import urllib.request

CINEMETA = "https://v3-cinemeta.strem.io"
METAHUB = "https://images.metahub.space"
MOVIE_GENRES = ["Adventure", "Sci-Fi", "Thriller"]
SERIES_GENRES = ["Action", "Animation", "Comedy", "Crime", "Drama"]
# The titles the renders open by id.
METAS = ["movie/tt0133093", "movie/tt1375666", "series/tt0121955", "series/tt1839578"]
ALWAYS = ["tt0133093", "tt1375666", "tt0121955", "tt1839578", "tt0903747", "tt0096697",
          # What the test profile's For you and Pick for me come to.
          "tt1877832", "tt6723592", "tt0371746", "tt0107290", "tt0111161", "tt0110912", "tt0816692", "tt0482571"]
# A render shows the head of each list: the rest would only be downloaded.
PER_LIST = 24


def name_of(url: str) -> str:
    u = urllib.parse.urlsplit(url)
    return urllib.parse.unquote((u.netloc + u.path).replace("/", "_").replace("=", "_"))


def fetch(url: str) -> bytes | None:
    for attempt in range(3):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "Lumora-screens"})
            with urllib.request.urlopen(req, timeout=30) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if e.code in (403, 404):
                return None
        except Exception:
            pass
        time.sleep(1 + attempt)
    return None


def main() -> int:
    out = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else pathlib.Path.home() / "lumora-design-refs/fixtures") / "http"
    out.mkdir(parents=True, exist_ok=True)

    lists = [f"{CINEMETA}/manifest.json"] + [f"{CINEMETA}/meta/{m}.json" for m in METAS]
    for kind, genres in (("movie", MOVIE_GENRES), ("series", SERIES_GENRES)):
        for cat in ("top", "imdbRating"):
            lists.append(f"{CINEMETA}/catalog/{kind}/{cat}.json")
            lists += [f"{CINEMETA}/catalog/{kind}/{cat}/genre={g}.json" for g in genres]

    ids = dict.fromkeys(ALWAYS)
    missing = []
    for url in lists:
        f = out / name_of(url)
        data = f.read_bytes() if f.is_file() else fetch(url)
        if data is None:
            missing.append(url)
            continue
        if not f.is_file():
            f.write_bytes(data)
        for m in (json.loads(data).get("metas") or [])[:PER_LIST]:
            if str(m.get("id", "")).startswith("tt"):
                ids[m["id"]] = None

    art = [f"{METAHUB}/{kind}/medium/{i}/img" for i in ids for kind in ("poster", "background", "logo")]
    todo = [u for u in art if not (out / name_of(u)).is_file()]

    def save(url: str) -> bool:
        data = fetch(url)
        if data:
            (out / name_of(url)).write_bytes(data)
        return bool(data)

    # MetaHub speaks HTTP/1.1: a dozen connections, as the app itself opens.
    with futures.ThreadPoolExecutor(12) as pool:
        got = sum(pool.map(save, todo))
    print(f"{len(lists) - len(missing)}/{len(lists)} lists, {len(ids)} titles, {got}/{len(todo)} new pictures")
    for url in missing:
        print("missing", url)
    return 1 if len(missing) > len(lists) // 2 else 0


if __name__ == "__main__":
    sys.exit(main())
