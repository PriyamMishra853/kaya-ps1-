"""Zero-dependency local HTTP server for the Live Scam-Call Shield UI/UX Test Studio."""

from __future__ import annotations

import functools
import http.server
import os
import socketserver
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent
REPO_DIR = ROOT_DIR.parent.parent
ASSETS_DIR = REPO_DIR / "android" / "app" / "src" / "main" / "assets"
PORT = int(os.environ.get("KAYA_UI_PORT", "8765"))


class StudioHandler(http.server.SimpleHTTPRequestHandler):
    def translate_path(self, path: str) -> str:
        clean = path.split("?", 1)[0].split("#", 1)[0]
        if clean.startswith("/demo_audio/") or clean.startswith("/rules/"):
            rel = clean.lstrip("/")
            return str(ASSETS_DIR / rel)
        if clean == "/" or clean == "":
            return str(ROOT_DIR / "index.html")
        return str(ROOT_DIR / clean.lstrip("/"))

    def end_headers(self) -> None:
        self.send_header("Cache-Control", "no-store")
        super().end_headers()


def main() -> None:
    socketserver.TCPServer.allow_reuse_address = True
    handler = functools.partial(StudioHandler, directory=str(ROOT_DIR))
    with socketserver.TCPServer(("127.0.0.1", PORT), handler) as httpd:
        print(f"UI/UX Test Studio running at http://127.0.0.1:{PORT}", flush=True)
        httpd.serve_forever()


if __name__ == "__main__":
    main()
