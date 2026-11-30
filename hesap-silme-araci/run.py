#!/usr/bin/env python3
from __future__ import annotations

import atexit
import signal
import sys
import webbrowser

from app.server import create_server


def main() -> None:
    host = "127.0.0.1"
    port = 8765

    server = None
    ctx = None
    for candidate_port in range(port, port + 20):
        try:
            server, ctx = create_server(host=host, port=candidate_port)
            port = candidate_port
            break
        except OSError:
            continue

    if server is None or ctx is None:
        print("Yerel sunucu için uygun port bulunamadı (8765-8784).", file=sys.stderr)
        sys.exit(1)

    cleaned = False

    def cleanup() -> None:
        nonlocal cleaned
        if cleaned:
            return
        cleaned = True
        try:
            ctx.cleanup_all()
            ctx.automation.shutdown()
        except Exception:
            pass

    atexit.register(cleanup)

    def handle_signal(_signum: int, _frame: object) -> None:
        print("\nKapatılıyor, geçici veriler ve bellek parolaları temizleniyor...")
        cleanup()
        sys.exit(0)

    signal.signal(signal.SIGINT, handle_signal)
    signal.signal(signal.SIGTERM, handle_signal)

    url = f"http://{host}:{port}"
    print(f"Yerel Hesap Silme Yardımcısı çalışıyor: {url}")
    print("Yalnızca bu bilgisayardan (127.0.0.1) erişilebilir. Durdurmak için Ctrl+C.")
    try:
        webbrowser.open(url)
    except Exception:
        pass

    try:
        server.serve_forever()
    finally:
        server.server_close()
        cleanup()


if __name__ == "__main__":
    main()
