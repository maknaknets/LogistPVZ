#!/usr/bin/env python3
"""Учебный сервер чата для ЛогистПВЗ. Запуск: python chat_server.py
Без авторизации и шифрования: использовать только в домашней сети для демонстрации."""
import json
import os
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "messages.json")
LOCK = threading.Lock()


def load():
    try:
        with open(FILE, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return []


class Handler(BaseHTTPRequestHandler):
    def reply(self, code, data):
        body = json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        url = urlparse(self.path)
        if url.path != "/messages":
            return self.reply(404, {"error": "not found"})
        chat = parse_qs(url.query).get("chat", [""])[0]
        with LOCK:
            self.reply(200, [m for m in load() if m["chat"] == chat][-200:])

    def do_POST(self):
        if self.path != "/messages":
            return self.reply(404, {"error": "not found"})
        try:
            size = int(self.headers.get("Content-Length", 0))
            if not 0 < size <= 10_000:
                raise ValueError
            m = json.loads(self.rfile.read(size))
            msg = {k: str(m[k]) for k in ("uid", "chat", "sender", "text")}
            msg["time"] = int(m["time"])
        except (ValueError, KeyError, TypeError):
            return self.reply(400, {"error": "bad request"})
        with LOCK:
            items = load()
            if all(x["uid"] != msg["uid"] for x in items):
                items.append(msg)
                with open(FILE, "w", encoding="utf-8") as f:
                    json.dump(items, f, ensure_ascii=False)
        self.reply(200, {"ok": True})


if __name__ == "__main__":
    print("Сервер чата запущен: порт 8000. Остановить: Ctrl+C")
    ThreadingHTTPServer(("0.0.0.0", 8000), Handler).serve_forever()
