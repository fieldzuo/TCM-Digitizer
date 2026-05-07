#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""简单HTTP服务器，正确设置UTF-8编码"""
import http.server
import socketserver

class UTF8Handler(http.server.SimpleHTTPRequestHandler):
    def end_headers(self):
        self.send_header('Access-Control-Allow-Origin', '*')
        if self.path.endswith('.html'):
            self.send_header('Content-Type', 'text/html; charset=utf-8')
        elif self.path.endswith('.js'):
            self.send_header('Content-Type', 'application/javascript; charset=utf-8')
        elif self.path.endswith('.css'):
            self.send_header('Content-Type', 'text/css; charset=utf-8')
        super().end_headers()

if __name__ == '__main__':
    PORT = 8000
    with socketserver.TCPServer(("", PORT), UTF8Handler) as httpd:
        print(f"Serving at http://0.0.0.0:{PORT} with UTF-8 encoding")
        httpd.serve_forever()
