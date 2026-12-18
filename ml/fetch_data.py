"""Download meter snapshots (value + cutout image) from Firebase, read-only.

Auth: the refresh token of the app's own signed-in user, pulled from the phone
(debuggable build) into ml/secrets/auth-store.xml:

    adb exec-out run-as ds.meterscanner cat "shared_prefs/<firebase.auth.api.Store...xml>" > ml/secrets/auth-store.xml

Access is whatever the database/storage rules give that user (own data only).
Output: ml/data/snapshots.json and ml/data/images/<timestamp>.jpg
"""
import html
import json
import re
import sys
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ML = Path(__file__).resolve().parent
ROOT = ML.parent
DATA = ML / "data"
IMAGES = DATA / "images"


def http_json(url, data=None):
    body = urllib.parse.urlencode(data).encode() if data else None
    with urllib.request.urlopen(urllib.request.Request(url, body), timeout=60) as r:
        return json.load(r)


def firebase_config():
    cfg = json.loads((ROOT / "app" / "google-services.json").read_text(encoding="utf-8"))
    return {
        "api_key": cfg["client"][0]["api_key"][0]["current_key"],
        "db_url": cfg["project_info"]["firebase_url"],
        "bucket": cfg["project_info"]["storage_bucket"],
    }


def id_token(api_key):
    store = html.unescape((ML / "secrets" / "auth-store.xml").read_text(encoding="utf-8"))
    refresh = re.search(r'"refresh_token"\s*:\s*"([^"]+)"', store).group(1)
    r = http_json(f"https://securetoken.googleapis.com/v1/token?key={api_key}",
                  {"grant_type": "refresh_token", "refresh_token": refresh})
    return r["id_token"], r["user_id"]


def main():
    cfg = firebase_config()
    token, uid = id_token(cfg["api_key"])
    print("signed in, uid:", uid)

    snaps = http_json(f"{cfg['db_url']}/users/{uid}/snapshots.json?auth={token}") or {}
    DATA.mkdir(exist_ok=True)
    (DATA / "snapshots.json").write_text(json.dumps(snaps, indent=1), encoding="utf-8")
    print("snapshots:", len(snaps))

    IMAGES.mkdir(exist_ok=True)
    stats = {"ok": 0, "cached": 0, "missing": 0, "failed": 0, "no_image": 0}
    errors = []

    def fetch(item):
        sid, s = item
        name = str(s.get("timestamp", ""))
        if not s.get("image"):
            return "no_image"
        out = IMAGES / f"{name}.jpg"
        if out.exists():
            return "cached"
        obj = urllib.parse.quote(f"images/{uid}/{name}", safe="")
        by_path = f"https://firebasestorage.googleapis.com/v0/b/{cfg['bucket']}/o/{obj}?alt=media"
        auth = {"Authorization": f"Firebase {token}"}
        # stored download URL carries its own token; fall back to the rules-checked path
        codes = []
        for url, headers in ((s["image"], {}), (by_path, auth)):
            try:
                with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=60) as r:
                    out.write_bytes(r.read())
                return "ok"
            except urllib.error.HTTPError as e:
                codes.append(e.code)
        errors.append((name, codes))
        return "missing" if 404 in codes else "failed"

    with ThreadPoolExecutor(8) as pool:
        for res in pool.map(fetch, snaps.items()):
            stats[res] += 1
    print("images:", stats)
    if errors:
        (DATA / "fetch_errors.json").write_text(json.dumps(sorted(errors), indent=1), encoding="utf-8")
        print("errors (name, http codes) -> data/fetch_errors.json, e.g.:", sorted(errors)[:5])


if __name__ == "__main__":
    sys.exit(main())
