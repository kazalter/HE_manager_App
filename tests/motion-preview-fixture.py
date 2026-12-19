"""HE login + gallery on loopback with a disposable SQLite DB and a read-only library.

The control file belongs to the test runner. Change its single word to 'legacy',
'offline', 'expired' or 'online' to exercise a live transition without changing
the tablet's network or contacting a production account.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import sys
import tempfile
import threading

import uvicorn
from fastapi.responses import Response


def verify(app, pack):
    """Use the actual auth middleware and HTTP file responses without starting library jobs."""
    from fastapi.testclient import TestClient

    base = "/l2d/models/crosscore/"
    index = json.loads((pack / "index.json").read_bytes())
    api = TestClient(app)
    try:
        for path in ("catalog", "previews/covers/sample", "previews/backgrounds/street"):
            assert api.get(base + path).status_code == 401
        login = api.post("/auth/login", json={"username": "qa", "password": "demo"})
        api.headers["Authorization"] = "Bearer " + login.raise_for_status().json()["access_token"]
        os.environ["HE_CROSSCORE_PREVIEWS"] = ""
        legacy = api.get(base + "catalog").raise_for_status().json()["skins"]
        os.environ["HE_CROSSCORE_PREVIEWS"] = str(pack)
        data = api.get(base + "catalog").raise_for_status().json()
        rows = data["skins"]
        assert [{k: v for k, v in r.items() if k != "preview"} for r in rows] == legacy
        covers = {r["id"]: r["preview"] for r in rows if "preview" in r}
        assert covers == index["covers"] and data["backgrounds"] == index["backgrounds"]
        for group in ("covers", "backgrounds"):
            for key, revision in index[group].items():
                result = api.get(base + "previews/" + group + "/" + key).raise_for_status()
                assert result.headers["content-type"] == "image/jpeg"
                assert "private" in result.headers["cache-control"]
                assert hashlib.sha256(result.content).hexdigest() == revision
        api.post("/auth/logout").raise_for_status()
        assert api.get(base + "catalog").status_code == 401
        print("verified", len(rows), "rows", len(covers), "covers", len(data["backgrounds"]), "backdrops")
    finally:
        api.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("pack", type=Path)
    parser.add_argument("control", type=Path, nargs="?")
    parser.add_argument("--verify", action="store_true", help="Verify all images without opening a port")
    parser.add_argument("--fail-first-cover", action="store_true")
    args = parser.parse_args()
    source, pack = args.source.resolve(), args.pack.resolve()
    control = args.control.resolve() if args.control else None
    if args.verify:
        if not __debug__ or control or args.fail_first_cover:
            parser.error("Run --verify without -O, control file or fault injection")
    elif not control or not control.is_file():
        parser.error("Provide a local control file for device mode")
    if not (source / "catalog.json").is_file() or not (pack / "index.json").is_file():
        parser.error("Provide an existing library and preview pack")
    sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "HE_manager/backend"))
    scratch = Path("build/motion-audit").resolve()
    scratch.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=scratch, prefix="preview-") as tmp:
        os.environ["HE_DATABASE_URL"] = "sqlite:///" + (Path(tmp) / "qa.db").as_posix()
        os.environ["HE_CROSSCORE_DIR"] = str(source)
        os.environ["HE_CROSSCORE_PREVIEWS"] = str(pack)
        os.environ["HE_ASSISTANT_LOG_DIR"] = str(Path(tmp) / "events")
        from app import auth, database, main as backend, models

        models.Base.metadata.create_all(bind=database.engine)
        with database.SessionLocal() as db:
            db.add(models.User(username="qa", password_hash=auth.hash_password("demo"),
                               is_active=True, is_admin=False))
            db.commit()

        def close():
            from app.services.assistant_runtime_logs import flush_events
            flush_events(timeout=2)
            database.engine.dispose()

        if args.verify:
            try:
                verify(backend.app, pack)
            finally:
                close()
            return

        prefix = "/l2d/models/crosscore/"
        attempted = set()

        async def gated(scope, receive, send):
            method, path = scope.get("method"), scope.get("path", "")
            login = method == "POST" and path == "/auth/login"
            route = path.removeprefix(prefix)
            if not login and not (method == "GET" and path.startswith(prefix)
                                  and re.fullmatch(r"catalog|previews/(covers|backgrounds)/[\w-]+"
                                                   r"|[\w-]+/(scene|files/[\w. /-]+)", route)):
                return await Response(status_code=404)(scope, receive, send)
            mode = control.read_text(encoding="utf-8-sig").strip()
            if not login and mode in ("offline", "expired"):
                code = 503 if mode == "offline" else 401
                return await Response(status_code=code)(scope, receive, send)
            if route == "catalog":
                os.environ["HE_CROSSCORE_PREVIEWS"] = "" if mode == "legacy" else str(pack)
            if (args.fail_first_cover and route.startswith("previews/covers/")
                    and route not in attempted and b"authorization" in dict(scope["headers"])):
                attempted.add(route)
                return await Response(status_code=503)(scope, receive, send)
            await backend.app(scope, receive, send)

        server = uvicorn.Server(uvicorn.Config(
            gated, host="127.0.0.1", port=18732, lifespan="off", proxy_headers=False))
        done = threading.Event()

        def stop_on_signal():
            while not done.wait(0.3):
                if not control.exists() or control.read_text(encoding="utf-8-sig").strip() == "stop":
                    server.should_exit = True
                    return

        threading.Thread(target=stop_on_signal, daemon=True).start()
        try:
            # Never start normal library jobs, migrations or other service endpoints.
            server.run()
        finally:
            done.set()
            close()


if __name__ == "__main__":
    main()
