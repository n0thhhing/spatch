#!/usr/bin/env python3
"""Serve the emulator's loopback playback harness."""

import json
import os
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit


HOST = '127.0.0.1'
PORT = 43877
ORIGIN = f'http://{HOST}:{PORT}'
ROOT = Path(__file__).resolve().parent
ASSETS = {
    '/': ('index.html', 'text/html; charset=utf-8'),
    '/callback': ('index.html', 'text/html; charset=utf-8'),
    '/auth.mjs': ('auth.mjs', 'text/javascript; charset=utf-8'),
    '/player.mjs': ('player.mjs', 'text/javascript; charset=utf-8'),
    '/style.css': ('style.css', 'text/css; charset=utf-8'),
}
POLICY = (
    "default-src 'none'; script-src 'self' https://sdk.scdn.co; style-src 'self'; "
    "connect-src 'self' https://*.spotify.com https://*.scdn.co https://*.spotifycdn.com "
    "wss://*.spotify.com; frame-src https://*.spotify.com https://*.scdn.co; "
    "media-src blob: https:; img-src https:; worker-src 'self' blob:; "
    "base-uri 'none'; frame-ancestors 'none'; form-action 'self'"
)


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.headers.get('Host') != f'{HOST}:{PORT}':
            self.send_error(400)
            return
        path = urlsplit(self.path).path
        if path == '/config.json':
            self.send_asset(self.server.config, 'application/json; charset=utf-8')
        elif path in ASSETS:
            filename, content_type = ASSETS[path]
            self.send_asset((ROOT / filename).read_bytes(), content_type)
        else:
            self.send_error(404)

    def send_asset(self, body, content_type):
        self.send_response(200)
        self.send_header('Content-Type', content_type)
        self.send_header('Content-Length', str(len(body)))
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Security-Policy', POLICY)
        self.send_header('Referrer-Policy', 'no-referrer')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, _format, *args):
        # The callback URL can contain a one-time OAuth authorization code.
        pass


def main():
    client_id = os.environ.get('ORBIT_SPOTIFY_CLIENT_ID', '').strip()
    if client_id and not re.fullmatch(r'[A-Za-z0-9]{32}', client_id):
        raise SystemExit('ORBIT_SPOTIFY_CLIENT_ID must contain the public Spotify Developer Client ID.')
    with ThreadingHTTPServer((HOST, PORT), Handler) as server:
        server.config = json.dumps({'clientId': client_id, 'redirectUri': f'{ORIGIN}/callback'}).encode()
        print(f'Orbit playback is available at {ORIGIN}/', flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == '__main__':
    main()
