#!/usr/bin/env python3
"""Minimal WebDAV server for exercising the CyIME Linux clipboard transport.

Implements just enough of RFC 4918 for the client in `webdav.cpp`:
PROPFIND (Depth 0/1), GET, PUT, MKCOL, DELETE, HEAD. Not hardened, not for
production - it exists so the transport can be tested without an internet
account, and so a failing request can be reproduced locally.

    python3 tools/webdav-devserver.py --root /tmp/dav --port 8080

Optional basic auth: --user U --password P.
"""

import argparse
import base64
import email.utils
import os
import shutil
import sys
import threading
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PROPFIND_TEMPLATE = """<?xml version="1.0" encoding="utf-8"?>
<D:multistatus xmlns:D="DAV:">{items}</D:multistatus>"""

RESPONSE_TEMPLATE = """<D:response>
<D:href>{href}</D:href>
<D:propstat><D:prop>
<D:getlastmodified>{modified}</D:getlastmodified>
<D:getcontentlength>{length}</D:getcontentlength>
<D:resourcetype>{resource_type}</D:resourcetype>
</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>
</D:response>"""


class Handler(BaseHTTPRequestHandler):
    server_version = "cyime-devserver/1.0"
    protocol_version = "HTTP/1.1"

    # --- plumbing ---------------------------------------------------------

    def log_message(self, fmt, *args):
        sys.stderr.write("%s - %s\n" % (self.address_string(), fmt % args))

    def _authorized(self):
        expected = self.server.expected_auth
        if expected is None:
            return True
        header = self.headers.get("Authorization", "")
        if not header.startswith("Basic "):
            return False
        try:
            decoded = base64.b64decode(header[6:]).decode("utf-8")
        except Exception:
            return False
        return decoded == expected

    def _deny(self):
        self.send_response(401)
        self.send_header("WWW-Authenticate", 'Basic realm="cyime"')
        self.send_header("Content-Length", "0")
        self.end_headers()

    def _resolve(self):
        """Map the request path under the server root; None if it escapes."""
        parsed = urllib.parse.urlsplit(self.path)
        relative = urllib.parse.unquote(parsed.path).lstrip("/")
        target = os.path.normpath(os.path.join(self.server.root, relative))
        root = os.path.normpath(self.server.root)
        if target != root and not target.startswith(root + os.sep):
            return None
        return target

    def _body(self):
        length = int(self.headers.get("Content-Length") or 0)
        return self.rfile.read(length) if length else b""

    def _href(self, path):
        relative = os.path.relpath(path, self.server.root)
        if relative == ".":
            relative = ""
        quoted = "/".join(urllib.parse.quote(part) for part in relative.split(os.sep) if part)
        href = "/" + quoted
        if os.path.isdir(path) and not href.endswith("/"):
            href += "/"
        return href

    # --- verbs ------------------------------------------------------------

    def do_PROPFIND(self):
        if not self._authorized():
            return self._deny()
        target = self._resolve()
        if target is None or not os.path.exists(target):
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return

        depth = self.headers.get("Depth", "1")
        items = []
        paths = [target]
        if depth != "0" and os.path.isdir(target):
            for name in sorted(os.listdir(target)):
                paths.append(os.path.join(target, name))

        for path in paths:
            is_dir = os.path.isdir(path)
            stat = os.stat(path)
            items.append(
                RESPONSE_TEMPLATE.format(
                    href=self._href(path),
                    modified=email.utils.formatdate(stat.st_mtime, usegmt=True),
                    length=0 if is_dir else stat.st_size,
                    resource_type="<D:collection/>" if is_dir else "",
                )
            )

        body = PROPFIND_TEMPLATE.format(items="".join(items)).encode("utf-8")
        self.send_response(207)
        self.send_header("Content-Type", 'application/xml; charset="utf-8"')
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if not self._authorized():
            return self._deny()
        target = self._resolve()
        if target is None or not os.path.isfile(target):
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return

        with open(target, "rb") as handle:
            body = handle.read()
        etag = '"%d-%d"' % (os.path.getmtime(target), len(body))
        if self.headers.get("If-None-Match") == etag:
            self.send_response(304)
            self.send_header("ETag", etag)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return

        self.send_response(200)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("ETag", etag)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_HEAD(self):
        if not self._authorized():
            return self._deny()
        target = self._resolve()
        if target is None or not os.path.exists(target):
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        self.send_response(200)
        self.send_header("Content-Length", str(os.path.getsize(target)))
        self.end_headers()

    def do_PUT(self):
        if not self._authorized():
            return self._deny()
        target = self._resolve()
        if target is None:
            self.send_response(403)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        if not os.path.isdir(os.path.dirname(target)):
            # Real servers answer 409 when the parent collection is missing.
            self.send_response(409)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        if self.headers.get("If-None-Match") == "*" and os.path.exists(target):
            self.send_response(412)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return

        body = self._body()
        with open(target, "wb") as handle:
            handle.write(body)
        etag = '"%d-%d"' % (os.path.getmtime(target), len(body))
        self.send_response(201 if not os.path.exists(target) else 204)
        self.send_header("ETag", etag)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_MKCOL(self):
        if not self._authorized():
            return self._deny()
        target = self._resolve()
        if target is None:
            self.send_response(403)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        if os.path.isdir(target):
            self.send_response(405)  # already there
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        if not os.path.isdir(os.path.dirname(target)):
            self.send_response(409)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        os.makedirs(target, exist_ok=True)
        self.send_response(201)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_DELETE(self):
        if not self._authorized():
            return self._deny()
        target = self._resolve()
        if target is None or not os.path.exists(target):
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        if os.path.isdir(target):
            shutil.rmtree(target)
        else:
            os.remove(target)
        self.send_response(204)
        self.send_header("Content-Length", "0")
        self.end_headers()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default="/tmp/cyime-dav", help="directory to serve")
    parser.add_argument("--port", type=int, default=8080)
    parser.add_argument("--bind", default="0.0.0.0")
    parser.add_argument("--user", default=None)
    parser.add_argument("--password", default=None)
    args = parser.parse_args()

    os.makedirs(args.root, exist_ok=True)

    server = ThreadingHTTPServer((args.bind, args.port), Handler)
    server.root = os.path.abspath(args.root)
    server.expected_auth = (
        "%s:%s" % (args.user, args.password) if args.user is not None else None
    )
    print("serving %s on http://%s:%d/ (auth: %s)"
          % (server.root, args.bind, args.port,
             "basic" if server.expected_auth else "none"), flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
