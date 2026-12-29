#!/usr/bin/env python3
"""Print Banjen's App Store search ranks as a Markdown table.

Uses the public iTunes Search API: no key, no account, no dependencies.
Baseline: ios/store-listing/RANKS.md
"""
import json
import time
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor

APP_ID = 6788381631
WORKERS = 3
ATTEMPTS = 3
SEARCHES = {
    "us": ["banjo tuner", "banjo", "5 string banjo tuner", "tenor banjo tuner", "irish banjo", "cavaquinho tuner",
           "tuner by ear", "mandolin tuner", "banjo tuning", "pitch pipe"],
    "gb": ["banjo tuner", "tenor banjo tuner", "irish tenor banjo"],
    "br": ["afinador de cavaquinho", "afinador cavaquinho", "afinador de banjo", "afinador", "cavaquinho",
           "afinador de bandolim", "banjo"],
    "mx": ["afinador de banjo", "afinador banjo", "banjo", "afinador de mandolina", "afinador"],
    "es": ["afinador de banjo", "banjo", "afinador de oido"],
    "it": ["accordatore banjo", "banjo", "accordatore mandolino"],
    "de": ["banjo stimmgerät", "banjo", "mandoline stimmgerät", "stimmgerät"],
    "fr": ["accordeur banjo", "banjo", "accordeur mandoline"],
    "pt": ["afinador de cavaquinho", "cavaquinho", "afinador banjo"],
}


def rank(job):
    country, term = job
    query = urllib.parse.urlencode({"term": term, "country": country, "entity": "software", "limit": 100})
    for attempt in range(ATTEMPTS):
        try:
            with urllib.request.urlopen(f"https://itunes.apple.com/search?{query}", timeout=15) as response:
                apps = json.load(response)["results"]
            break
        except OSError as error:
            if attempt == ATTEMPTS - 1:
                return country, term, f"error: {error}", "-"
            time.sleep(2)
    place = next((i for i, app in enumerate(apps, 1) if app["trackId"] == APP_ID), None)
    return country, term, f"#{place}" if place else "not found", len(apps)


if __name__ == "__main__":
    jobs = [(country, term) for country, terms in SEARCHES.items() for term in terms]
    print("| Store | Search | Banjen | Apps returned |\n|---|---|---|---|")
    with ThreadPoolExecutor(WORKERS) as pool:
        for row in pool.map(rank, jobs):
            print("| " + " | ".join(map(str, row)) + " |")
