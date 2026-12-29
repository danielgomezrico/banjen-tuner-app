#!/usr/bin/env python3
"""Snapshot Banjen's Google Play search ranks and live listing text.

Reads public Play web pages: no key, no account, no dependencies.
Usage: play_rank.py [--out DIR] [--compare SNAPSHOT.json]
"""
import argparse
import datetime
import html
import json
import pathlib
import re
import sys
import time
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor

HERE = pathlib.Path(__file__).resolve().parent
PLAY = "https://play.google.com/store/"
WORKERS = 4
ATTEMPTS = 3


def fetch(path, **params):
    url = f"{PLAY}{path}?{urllib.parse.urlencode(params)}"
    request = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
    for attempt in range(ATTEMPTS):
        try:
            with urllib.request.urlopen(request, timeout=25) as response:
                return response.read().decode("utf-8")
        except OSError:
            if attempt == ATTEMPTS - 1:
                raise
            time.sleep(2 * (attempt + 1))


def parse_ids(page):
    return list(dict.fromkeys(re.findall(r"/store/apps/details\?id=([\w.]+)", page)))


def parse_listing(page):
    def first(pattern):
        match = re.search(pattern, page, re.S)
        return match[1] if match else None

    def text(raw):
        if raw is None:
            return None
        raw = re.sub(r"<br\s*/?>", "\n", raw)
        return html.unescape(re.sub(r"<[^>]+>", "", raw)).strip()

    return {
        "title": text(first(r'<h1[^>]*>(.*?)</h1>')),
        "short": text(first(r'property="og:description" content="([^"]*)"')
                      or first(r'content="([^"]*)"[^>]*property="og:description"')),
        "full": text(first(r'data-g-id="description"[^>]*>(.*?)</div>')),
        "rating": first(r'"ratingValue":"([\d.]+)"'),
        "ratings": first(r'"ratingCount":"(\d+)"'),
    }


def rank(package, query, lang, country):
    row = {"query": query, "lang": lang, "country": country}
    try:
        ids = parse_ids(fetch("search", q=query, c="apps", hl=lang, gl=country))
    except OSError as error:
        return {**row, "error": str(error)}
    return {**row, "rank": ids.index(package) + 1 if package in ids else None,
            "results": len(ids), "top": ids[:10]}


def listing(package, lang, country):
    try:
        return parse_listing(fetch("apps/details", id=package, hl=lang, gl=country))
    except OSError as error:
        return {"error": str(error)}


def snapshot(config):
    package = config["package"]
    queries = [(q, m["lang"], m["country"]) for m in config["markets"] for q in m["queries"]]
    locales = [(m["lang"], m["country"]) for m in config["listings"]]
    with ThreadPoolExecutor(WORKERS) as pool:
        ranks = pool.map(lambda job: rank(package, *job), queries)
        own = pool.map(lambda job: listing(package, *job), locales)
        rivals = pool.map(lambda app: listing(app, "en", "US"), config["competitors"])
        return {
            "taken": datetime.datetime.now().astimezone().isoformat(timespec="seconds"),
            "package": package,
            "ranks": list(ranks),
            "listings": {lang: data for (lang, _), data in zip(locales, own)},
            "competitors": dict(zip(config["competitors"], rivals)),
        }


def show(row):
    if "error" in row:
        return "error"
    return str(row["rank"]) if row["rank"] else f">{row['results']}"


def report(now, before):
    old = {(r["query"], r["lang"], r["country"]): show(r) for r in before["ranks"]} if before else {}
    for row in now["ranks"]:
        key = (row["query"], row["lang"], row["country"])
        change = f"  was {old[key]}" if key in old else ""
        print(f"{row['country']} {row['lang']:<7} {row['query']:<30} {show(row):>6}{change}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=pathlib.Path, default=HERE / "snapshots")
    parser.add_argument("--compare", type=pathlib.Path)
    args = parser.parse_args()
    config = json.loads((HERE / "keywords.json").read_text("utf-8"))
    before = json.loads(args.compare.read_text("utf-8")) if args.compare else None
    now = snapshot(config)
    args.out.mkdir(parents=True, exist_ok=True)
    target = args.out / f"{now['taken'][:16].replace(':', '')}.json"
    target.write_text(json.dumps(now, ensure_ascii=False, indent=1) + "\n", "utf-8")
    report(now, before)
    print(f"saved {target}")
    failed = [r for r in now["ranks"] if "error" in r]
    failed += [x for x in (*now["listings"].values(), *now["competitors"].values()) if not x.get("title")]
    if failed:
        print(f"{len(failed)} pages failed or changed layout", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
