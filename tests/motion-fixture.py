"""Loopback-only benchmark data. Run from HE_manager_App with an authorized skin folder."""

import json
import mimetypes
import os
import re
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import unquote, urlsplit

base = Path(sys.argv[1]).resolve()
os.environ["HE_CROSSCORE_DIR"] = str(base)
sys.path.insert(0, str(Path("../HE_manager/backend").resolve()))
from app.routers import crosscore

web = Path("build/motion-audit/web").resolve()
allowed = set(sys.argv[2:])
if allowed == {"--all"}:
    allowed = {p.name for p in (base / "skins").iterdir() if p.is_dir() and not p.is_symlink()}
if not allowed or not all(re.fullmatch(r"[A-Za-z0-9_-]+", name) for name in allowed):
    raise SystemExit("Supply one or more installed skin IDs")
scenes = {}


class Fixture(BaseHTTPRequestHandler):
    def reply(self, data, content_type="application/json"):
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "private, max-age=3600")
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        if self.path == "/auth/login":
            # Disposable test identity, no production session or credentials.
            count = int(self.headers.get("Content-Length", "0"))
            if not 0 < count < 1024:
                return self.send_error(400)
            if json.loads(self.rfile.read(count)) != {
                "username": "qa",
                "password": "demo",
            }:
                return self.send_error(401)
            return self.reply(b'{"access_token":"local-fixture"}')
        if self.path == "/l2d/models/session":
            return self.reply(b"{}")
        self.send_error(404)

    def do_GET(self):
        path = unquote(urlsplit(self.path).path)
        if path == "/l2d/models/crosscore/catalog":
            if self.headers.get("Authorization") != "Bearer local-fixture":
                return self.send_error(401)
            catalog = crosscore.list_skins()
            rows = [r for r in catalog["skins"] if r["id"] in allowed]
            return self.reply(json.dumps({"skins": rows, "backgrounds": catalog.get("backgrounds", {}),
                                          "backgroundNames": catalog.get("backgroundNames", {})}).encode())
        if path.startswith("/l2d/models/crosscore/previews/"):
            if self.headers.get("Authorization") != "Bearer local-fixture":
                return self.send_error(401)
            group, _, key = path[len("/l2d/models/crosscore/previews/"):].partition("/")
            if group == "covers" and key not in allowed:
                return self.send_error(404)
            try:
                file = Path(crosscore.preview(group, key).path)
            except Exception:
                return self.send_error(404)
            return self.reply(file.read_bytes(), "image/jpeg")
        if path.startswith("/l2d/models/crosscore/"):
            key, _, target = path[len("/l2d/models/crosscore/") :].partition("/")
            if key not in allowed:
                return self.send_error(404)
            if target == "scene":
                try:
                    if key not in scenes:
                        scenes[key] = crosscore.scene(key)
                except Exception:
                    return self.send_error(422)
                return self.reply(json.dumps(scenes[key]).encode())
            if not target.startswith("files/"):
                return self.send_error(404)
            try:
                asset = Path(crosscore.asset(key, target[6:]).path)
            except Exception:
                return self.send_error(404)
        else:
            asset = (web / path[1:]).resolve()
            if not asset.is_relative_to(web) or not asset.is_file():
                return self.send_error(404)
        byte_range = re.fullmatch(r"bytes=(\d+)-(\d+)", self.headers.get("Range", ""))
        if byte_range and asset.parent.name == "voice":
            start, end = map(int, byte_range.groups())
            size = asset.stat().st_size
            end = min(size - 1, end)
            if start > end or end - start >= 2 * 1024 * 1024:
                return self.send_error(416)
            self.send_response(206)
            self.send_header("Content-Type", mimetypes.guess_type(asset.name)[0] or "application/octet-stream")
            self.send_header("Content-Length", str(end - start + 1))
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
            self.end_headers()
            with asset.open("rb") as file:
                file.seek(start)
                self.wfile.write(file.read(end - start + 1))
            return
        self.reply(
            asset.read_bytes(),
            mimetypes.guess_type(asset.name)[0] or "application/octet-stream",
        )


ThreadingHTTPServer(("127.0.0.1", 18732), Fixture).serve_forever()
