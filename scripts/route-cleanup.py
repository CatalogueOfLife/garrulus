#!/usr/bin/env python3
"""Route cleanup on a Garrulus installation (docs/superpowers/plans/2026-12-20-route-cleanup.md).

Deletes the dead routes of origin ADMIN and pauses the dead routes that seeding or discovery would add again (a PAUSED
row keeps them out). Dry run by default: prints every action and a summary; --apply acts. Every run reads all routes
afresh, so a route that recovered since the plan's snapshot is left alone.

  ADMIN_TOKEN=... scripts/route-cleanup.py                 # dry run
  ADMIN_TOKEN=... scripts/route-cleanup.py --apply --b1    # act, Wiley 403 feeds (B1) included

Standard library only. One request every 0.2 s; --apply writes a TSV log of every action and its answer.
"""
import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request
from collections import Counter, defaultdict
from urllib.parse import urlparse

USABLE = {"PENDING", "VERIFIED", "ACTIVE"}
AUTOMATIC = {"SEED", "DISCOVERED", "REGISTERED"}
WILEY = "onlinelibrary.wiley.com"


def call(base, token, method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(base + path, data=data, method=method,
                                 headers={"X-Admin-Token": token, "Accept": "application/json",
                                          **({"Content-Type": "application/json"} if data else {})})
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            raw = r.read()
            return r.status, (json.loads(raw) if raw else None)
    except urllib.error.HTTPError as e:
        return e.code, None


def routes(base, token):
    out, offset = [], 0
    while True:
        status, page = call(base, token, "GET", f"/api/admin/routes?limit=500&offset={offset}")
        if status != 200 or page is None:
            sys.exit(f"GET /api/admin/routes answered {status}")
        out += page["items"]
        offset += 500
        if offset >= page["total"]:
            return out


def host(route):
    cfg = route.get("config") or {}
    return urlparse(cfg.get("url") or cfg.get("base") or cfg.get("site") or "").hostname or ""


def group(route, b1):
    """(group, action) for a route the plan acts on, else None."""
    if route["status"] != "BROKEN":
        return None
    error = route.get("lastError") or ""
    layer, origin, wiley = route["layer"], route["origin"], host(route) == WILEY
    if origin in AUTOMATIC:  # the row keeps seeding and discovery from adding the route again
        if layer == "OAI":
            return "B6", "pause"
        if layer == "FEED" and any(f"HTTP {c}" in error for c in (403, 404, 410)):
            return "B7a", "pause"
        return None
    if origin != "ADMIN" or layer != "FEED":
        return None
    if "robots.txt of" in error:
        return ("B2" if wiley else "B3"), "delete"
    if "items do not belong to this journal" in error:
        return "B4", "delete"
    if "Not an RSS feed" in error:
        return "B5", "delete"
    if wiley and "HTTP 403" in error and "/feed/" in route["config"].get("url", ""):
        return ("B1", "delete") if b1 else None
    if not wiley and any(f"HTTP {c}" in error for c in (403, 404, 410)):
        return "B7b", "delete"
    return None


def onboarding_count(base, token, all_routes, deletes):
    """Journals a delete leaves without a usable route that the endpoint sends back to onboarding."""
    gone = {r["id"] for r in deletes}
    by_source = defaultdict(list)
    for r in all_routes:
        if r.get("sourceId") is not None:
            by_source[r["sourceId"]].append(r)
    left_bare = [s for s in {r["sourceId"] for r in deletes if r.get("sourceId") is not None}
                 if not any(x["status"] in USABLE for x in by_source[s] if x["id"] not in gone)]
    hits = []
    for s in left_bare:
        time.sleep(0.2)
        status, detail = call(base, token, "GET", f"/api/admin/sources/{s}")
        src = (detail or {}).get("source")  # the journal's fields sit under "source"
        if status != 200 or not src:
            continue
        if (src.get("tier") == "FOLLOWED" and src.get("active") and not src.get("onboardedAt")
                and src.get("publicationStatus") != "CEASED" and not (src.get("openalexId") or "").strip()):
            hits.append((s, src.get("title")))
    return left_bare, hits


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--apply", action="store_true", help="act; without it only print")
    ap.add_argument("--b1", action="store_true", help="include B1, the Wiley /feed/ routes answering HTTP 403")
    ap.add_argument("--base", default="https://garrulus.app")
    ap.add_argument("--log", default="route-cleanup.tsv", help="TSV log of --apply")
    args = ap.parse_args()
    token = os.environ.get("ADMIN_TOKEN") or sys.exit("ADMIN_TOKEN is not set")

    all_routes = routes(args.base, token)
    plan = []
    for r in all_routes:
        hit = group(r, args.b1)
        if hit:
            plan.append((hit[0], hit[1], r))
    plan.sort(key=lambda p: (p[0], p[2]["id"]))
    for g, a, r in plan:
        cfg = r.get("config") or {}
        where = str(cfg.get("url") or cfg.get("base") or json.dumps(cfg))
        print("\t".join([g, a, str(r["id"]), str(r["layer"]), str(r["origin"]), str(r.get("sourceId") or "-"),
                         str(r.get("sourceTitle") or "-")[:50], where, str(r.get("lastError") or "")[-90:]]))
    counts = Counter((g, a) for g, a, _ in plan)
    print(f"\n{len(all_routes)} routes read; acting on {len(plan)}:")
    for (g, a), n in sorted(counts.items()):
        print(f"  {g} {a}: {n}")
    deletes = [r for _, a, r in plan if a == "delete"]
    bare, onboard = onboarding_count(args.base, token, all_routes, deletes)
    print(f"journals left without a usable route by the deletes: {len(bare)}; sent back to onboarding "
          f"(ONBOARD_SOURCE, BACKGROUND): {len(onboard)}")
    for s, t in onboard:
        print(f"  onboarding {s} {t}")
    if not args.apply:
        print("\ndry run: nothing changed (--apply to act)")
        return

    with open(args.log, "a") as log:
        for g, a, r in plan:
            time.sleep(0.2)
            if a == "delete":
                status, _ = call(args.base, token, "DELETE", f"/api/admin/routes/{r['id']}")
                ok = status == 204
            else:
                status, _ = call(args.base, token, "PATCH", f"/api/admin/routes/{r['id']}", {"status": "PAUSED"})
                ok = status == 200
            log.write("\t".join([time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), g, a, str(r["id"]),
                                 str(r.get("sourceId") or "-"), str(status), "ok" if ok else "FAILED"]) + "\n")
            if not ok:
                print(f"{g} {a} route {r['id']}: HTTP {status}", file=sys.stderr)
    print(f"applied; log in {args.log}")


if __name__ == "__main__":
    main()
