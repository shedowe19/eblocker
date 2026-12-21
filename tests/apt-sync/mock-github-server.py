#!/usr/bin/env python3
"""Minimal local mock of the GitHub releases API for apt-sync tests.

Serves a release described by <root>/release.json (latest and default for any
tag) or by <root>/releases/<tag>.json for a matching /releases/tags/<tag>
request:

    {
      "tag_name": "v1.0.0",
      "draft": false,
      "assets": [{"id": 1001, "name": "SHA256SUMS"}, ...]
    }

Asset bytes are read from <root>/assets/<name>. If <root>/expected-token
exists, every request must send "Authorization: Bearer <token>". Requests are
logged to <root>/requests.log without header values (only auth=yes/no).
"""

import argparse
import json
import os
import re
import sys
import threading
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

REPO_PREFIX = "/repos/test/eblocker/releases"


class MockGitHubServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self, server_address, handler_class, root):
        super().__init__(server_address, handler_class)
        self.root = root
        self.log_lock = threading.Lock()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.0"

    def log_message(self, fmt, *args):
        # Keep the test output quiet; requests are written to requests.log.
        pass

    @property
    def root(self):
        return self.server.root

    def record_request(self, path):
        has_auth = "yes" if self.headers.get("Authorization") else "no"
        line = f"{self.command} {path} auth={has_auth}\n"
        with self.server.log_lock:
            with open(self.root / "requests.log", "a", encoding="utf-8") as fh:
                fh.write(line)

    def expected_token(self):
        token_file = self.root / "expected-token"
        if not token_file.is_file():
            return None
        return token_file.read_text(encoding="utf-8").strip()

    def auth_ok(self):
        expected = self.expected_token()
        if expected is None:
            return True
        header = self.headers.get("Authorization", "")
        return header == f"Bearer {expected}"

    def send_json(self, status, payload):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def send_text(self, status, message):
        body = (message.rstrip("\n") + "\n").encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def release_files(self):
        files = []
        default_file = self.root / "release.json"
        if default_file.is_file():
            files.append(default_file)
        releases_dir = self.root / "releases"
        if releases_dir.is_dir():
            files.extend(sorted(releases_dir.glob("*.json")))
        return files

    def load_release_config_from(self, path):
        with open(path, encoding="utf-8") as fh:
            cfg = json.load(fh)
        if not isinstance(cfg, dict):
            raise ValueError(f"{path.name} is not an object")
        return cfg

    def load_release_config(self, tag=None):
        if tag is not None and re.fullmatch(r"[A-Za-z0-9._+-]+", tag):
            tag_file = self.root / "releases" / f"{tag}.json"
            if tag_file.is_file():
                return self.load_release_config_from(tag_file)
        return self.load_release_config_from(self.root / "release.json")

    def build_release(self, cfg):
        port = self.server.server_address[1]
        assets = []
        for item in cfg.get("assets", []):
            asset_id = int(item["id"])
            name = str(item["name"])
            asset_path = self.root / "assets" / name
            size = asset_path.stat().st_size if asset_path.is_file() else 0
            quoted = urllib.parse.quote(name, safe="")
            assets.append(
                {
                    "id": asset_id,
                    "name": name,
                    "size": size,
                    "content_type": "application/octet-stream",
                    "browser_download_url": f"http://127.0.0.1:{port}/assets/{quoted}",
                    "url": f"http://127.0.0.1:{port}{REPO_PREFIX}/assets/{asset_id}",
                    "state": "uploaded",
                }
            )
        tag = cfg.get("tag_name", "")
        return {
            "id": 1,
            "tag_name": tag,
            "name": tag,
            "draft": bool(cfg.get("draft", False)),
            "prerelease": False,
            "assets": assets,
        }

    def serve_asset(self, name):
        if not name or "/" in name or "\\" in name or name in (".", "..") or "\x00" in name:
            self.send_text(400, "invalid asset name")
            return
        asset_path = self.root / "assets" / name
        if not asset_path.is_file():
            self.send_text(404, f"asset not found: {name}")
            return
        size = asset_path.stat().st_size
        self.send_response(200)
        self.send_header("Content-Type", "application/octet-stream")
        self.send_header("Content-Length", str(size))
        self.end_headers()
        try:
            with open(asset_path, "rb") as fh:
                while True:
                    chunk = fh.read(1024 * 1024)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
        except BrokenPipeError:
            pass

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        self.record_request(self.path)
        try:
            if not self.auth_ok():
                self.send_json(401, {"message": "Bad credentials"})
                return
            if path == f"{REPO_PREFIX}/latest":
                cfg = self.load_release_config()
                self.send_json(200, self.build_release(cfg))
                return
            if path.startswith(f"{REPO_PREFIX}/tags/"):
                tag = urllib.parse.unquote(path[len(f"{REPO_PREFIX}/tags/") :])
                cfg = self.load_release_config(tag)
                self.send_json(200, self.build_release(cfg))
                return
            if path.startswith("/assets/"):
                name = urllib.parse.unquote(path[len("/assets/") :])
                self.serve_asset(name)
                return
            if path.startswith(f"{REPO_PREFIX}/assets/"):
                raw_id = path.rsplit("/", 1)[-1]
                for release_file in self.release_files():
                    cfg = self.load_release_config_from(release_file)
                    for item in cfg.get("assets", []):
                        if str(item.get("id")) == raw_id:
                            self.serve_asset(str(item.get("name")))
                            return
                self.send_text(404, f"asset id not found: {raw_id}")
                return
            self.send_json(404, {"message": "Not Found"})
        except (OSError, ValueError, KeyError) as exc:
            self.send_text(500, f"mock server error: {exc}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", required=True)
    parser.add_argument("--port-file", required=True)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=0)
    args = parser.parse_args()

    root = Path(args.root).resolve()
    (root / "assets").mkdir(parents=True, exist_ok=True)
    server = MockGitHubServer((args.host, args.port), Handler, root)
    port = server.server_address[1]

    port_file = Path(args.port_file)
    tmp_file = port_file.with_name(port_file.name + ".tmp")
    tmp_file.write_text(f"{port}\n", encoding="utf-8")
    os.replace(tmp_file, port_file)

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    sys.exit(main())
