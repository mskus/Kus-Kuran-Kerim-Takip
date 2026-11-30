from __future__ import annotations

import json
import secrets
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

from .automation import AutomationManager, is_playwright_installed
from .csv_loader import CSVFormatError, parse_csv_in_memory
from .models import STATUS_ONAY_BEKLIYOR, SecretVault, VALID_STATUSES
from .storage import StateStorage


STATIC_DIR = Path(__file__).resolve().parent.parent / "static"
MAX_CSV_BYTES = 15 * 1024 * 1024  # 15 MB


class AppContext:
    def __init__(self) -> None:
        self.storage = StateStorage()
        self.vault = SecretVault()
        self.automation = AutomationManager(self.storage, self.vault)
        self.session_token = secrets.token_urlsafe(24)

    def cleanup_all(self) -> dict[str, Any]:
        self.automation.stop_session()
        cleared_passwords = self.vault.clear()
        return {
            "ok": True,
            "cleared_passwords": cleared_passwords,
            "message": (
                "Aktif tarayıcı oturumu kapatıldı, geçici dosyalar silindi ve bellek parola referansları temizlendi. "
                "Not: İşletim sistemi/Python bellek yönetimi nedeniyle RAM'in fiziksel olarak sıfırlandığı garanti edilemez. "
                "İşiniz bittiyse Google Şifre Yöneticisi'nden dışa aktardığınız CSV dosyasını da bilgisayarınızdan güvenli biçimde silmeyi unutmayın."
            ),
        }


def make_handler(ctx: AppContext):
    class LocalRequestHandler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, format: str, *args: Any) -> None:
            # Parola, yol veya baslik bilgisi loglanmaz.
            return

        def _send_common_headers(self, content_type: str, content_length: int) -> None:
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(content_length))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("X-Frame-Options", "DENY")
            self.send_header(
                "Content-Security-Policy",
                "default-src 'self'; style-src 'self'; script-src 'self'; connect-src 'self'; img-src 'self' data:; form-action 'self'",
            )

        def _send_json(self, data: dict[str, Any], status: int = HTTPStatus.OK) -> None:
            body = json.dumps(data, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self._send_common_headers("application/json; charset=utf-8", len(body))
            self.end_headers()
            self.wfile.write(body)

        def _send_bytes(self, data: bytes, content_type: str, status: int = HTTPStatus.OK, extra_headers: dict[str, str] | None = None) -> None:
            self.send_response(status)
            self._send_common_headers(content_type, len(data))
            if extra_headers:
                for k, v in extra_headers.items():
                    self.send_header(k, v)
            self.end_headers()
            self.wfile.write(data)

        def _verify_token(self) -> bool:
            token = self.headers.get("X-Session-Token", "")
            return secrets.compare_digest(token, ctx.session_token)

        def _read_json_body(self) -> dict[str, Any]:
            length = int(self.headers.get("Content-Length", "0") or "0")
            if length <= 0 or length > 1024 * 1024:
                return {}
            raw = self.rfile.read(length)
            try:
                parsed = json.loads(raw.decode("utf-8"))
                return parsed if isinstance(parsed, dict) else {}
            except (UnicodeDecodeError, json.JSONDecodeError):
                return {}

        def do_GET(self) -> None:
            try:
                self._handle_get()
            except Exception as exc:
                self._send_json(
                    {"ok": False, "error": f"Sunucu hatası ({type(exc).__name__})."},
                    status=HTTPStatus.INTERNAL_SERVER_ERROR,
                )

        def _handle_get(self) -> None:
            parsed = urlparse(self.path)
            path = parsed.path

            if path == "/" or path == "/index.html":
                html_path = STATIC_DIR / "index.html"
                content = html_path.read_text(encoding="utf-8").replace("__SESSION_TOKEN__", ctx.session_token)
                self._send_bytes(content.encode("utf-8"), "text/html; charset=utf-8")
                return

            if path == "/static/styles.css":
                data = (STATIC_DIR / "styles.css").read_bytes()
                self._send_bytes(data, "text/css; charset=utf-8")
                return

            if path == "/static/app.js":
                data = (STATIC_DIR / "app.js").read_bytes()
                self._send_bytes(data, "application/javascript; charset=utf-8")
                return

            if path == "/api/state":
                accounts = [
                    acc.to_public_dict(has_password_in_memory=ctx.vault.has_password(acc.id))
                    for acc in ctx.storage.list_accounts()
                ]
                self._send_json(
                    {
                        "accounts": accounts,
                        "statuses": list(VALID_STATUSES),
                        "history": ctx.storage.list_history(limit=200),
                        "active_session": ctx.automation.get_active_session(),
                        "playwright_installed": is_playwright_installed(),
                        "passwords_in_memory_count": len(ctx.vault),
                    }
                )
                return

            if path == "/api/export/csv":
                csv_text = ctx.storage.export_report_csv()
                self._send_bytes(
                    csv_text.encode("utf-8-sig"),
                    "text/csv; charset=utf-8",
                    extra_headers={"Content-Disposition": 'attachment; filename="hesap-silme-raporu-parolasiz.csv"'},
                )
                return

            self._send_json({"ok": False, "error": "Bulunamadı."}, status=HTTPStatus.NOT_FOUND)

        def do_POST(self) -> None:
            try:
                self._handle_post()
            except Exception as exc:
                self._send_json(
                    {"ok": False, "error": f"Sunucu hatası ({type(exc).__name__})."},
                    status=HTTPStatus.INTERNAL_SERVER_ERROR,
                )

        def _handle_post(self) -> None:
            if not self._verify_token():
                self._send_json({"ok": False, "error": "Geçersiz oturum belirteci."}, status=HTTPStatus.FORBIDDEN)
                return

            parsed = urlparse(self.path)
            path = parsed.path

            if path == "/api/csv/upload":
                length = int(self.headers.get("Content-Length", "0") or "0")
                if length <= 0:
                    self._send_json({"ok": False, "error": "CSV verisi boş."}, status=HTTPStatus.BAD_REQUEST)
                    return
                if length > MAX_CSV_BYTES:
                    self._send_json({"ok": False, "error": "CSV dosyası çok büyük (en fazla 15 MB)."}, status=HTTPStatus.REQUEST_ENTITY_TOO_LARGE)
                    return
                raw_bytes = self.rfile.read(length)
                # Yeni CSV once gecici bir kasada ayristirilir; hata olursa mevcut liste bozulmaz.
                temp_vault = SecretVault()
                try:
                    records, summary = parse_csv_in_memory(raw_bytes, temp_vault)
                except CSVFormatError as exc:
                    self._send_json({"ok": False, "error": str(exc)}, status=HTTPStatus.BAD_REQUEST)
                    return

                ctx.automation.stop_session()
                ctx.vault.clear()
                for rec in records:
                    pwd = temp_vault.get_password(rec.id)
                    if pwd:
                        ctx.vault.set_password(rec.id, pwd)
                temp_vault.clear()

                ctx.storage.replace_accounts(records)
                ctx.storage.add_history(
                    "csv-import",
                    "Sistem",
                    "Bekliyor",
                    f"Yeni CSV yüklendi (eski liste güncellendi): {summary.imported_accounts} hesap, {summary.unique_domains} alan adı.",
                    ctx.vault.all_secrets_for_redaction(),
                )
                self._send_json(
                    {
                        "ok": True,
                        "summary": {
                            "total_rows": summary.total_rows,
                            "imported_accounts": summary.imported_accounts,
                            "unique_domains": summary.unique_domains,
                            "invalid_url_count": summary.invalid_url_count,
                            "deletion_links_found": summary.deletion_links_found,
                            "passwords_loaded_in_memory": summary.passwords_loaded_in_memory,
                        },
                    }
                )
                return

            if path.startswith("/api/accounts/") and path.endswith("/status"):
                account_id = path.split("/")[3]
                body = self._read_json_body()
                status_val = (body.get("status") or "").strip()
                note = (body.get("note") or "").strip()
                try:
                    updated = ctx.storage.update_status(
                        account_id,
                        status_val,
                        note,
                        ctx.vault.all_secrets_for_redaction(),
                    )
                except ValueError as exc:
                    self._send_json({"ok": False, "error": str(exc)}, status=HTTPStatus.BAD_REQUEST)
                    return
                if not updated:
                    self._send_json({"ok": False, "error": "Hesap bulunamadı."}, status=HTTPStatus.NOT_FOUND)
                    return
                self._send_json({"ok": True, "account": updated.to_public_dict(ctx.vault.has_password(updated.id))})
                return

            if path.startswith("/api/accounts/") and path.endswith("/verify-url"):
                account_id = path.split("/")[3]
                updated = ctx.storage.mark_url_verified(account_id, ctx.vault.all_secrets_for_redaction())
                if not updated:
                    self._send_json({"ok": False, "error": "Hesap bulunamadı."}, status=HTTPStatus.NOT_FOUND)
                    return
                self._send_json({"ok": True, "account": updated.to_public_dict(ctx.vault.has_password(updated.id))})
                return

            if path == "/api/session/start":
                body = self._read_json_body()
                account_id = (body.get("account_id") or "").strip()
                result = ctx.automation.start_account(account_id)
                code = HTTPStatus.OK if result.get("ok") else HTTPStatus.BAD_REQUEST
                self._send_json(result, status=code)
                return

            if path == "/api/session/fill-credentials":
                body = self._read_json_body()
                account_id = (body.get("account_id") or "").strip()
                result = ctx.automation.fill_credentials(account_id)
                code = HTTPStatus.OK if result.get("ok") else HTTPStatus.BAD_REQUEST
                self._send_json(result, status=code)
                return

            if path == "/api/session/open-delete":
                body = self._read_json_body()
                account_id = (body.get("account_id") or "").strip()
                result = ctx.automation.open_deletion_page(account_id)
                code = HTTPStatus.OK if result.get("ok") else HTTPStatus.BAD_REQUEST
                self._send_json(result, status=code)
                return

            if path == "/api/session/request-confirm":
                body = self._read_json_body()
                account_id = (body.get("account_id") or "").strip()
                updated = ctx.storage.update_status(
                    account_id,
                    STATUS_ONAY_BEKLIYOR,
                    "Son silme adımı için kullanıcıdan tekil onay bekleniyor.",
                    ctx.vault.all_secrets_for_redaction(),
                )
                if not updated:
                    self._send_json({"ok": False, "error": "Hesap bulunamadı."}, status=HTTPStatus.NOT_FOUND)
                    return
                self._send_json({"ok": True, "account": updated.to_public_dict(ctx.vault.has_password(updated.id))})
                return

            if path == "/api/session/confirm-delete":
                body = self._read_json_body()
                account_id = (body.get("account_id") or "").strip()
                if not account_id or not body.get("explicit_confirm"):
                    self._send_json(
                        {"ok": False, "error": "Bu tekil hesap için açık onay verilmelidir."},
                        status=HTTPStatus.BAD_REQUEST,
                    )
                    return
                result = ctx.automation.confirm_single_account(account_id)
                code = HTTPStatus.OK if result.get("ok") else HTTPStatus.BAD_REQUEST
                self._send_json(result, status=code)
                return

            if path == "/api/session/stop":
                result = ctx.automation.stop_session()
                self._send_json(result)
                return

            if path == "/api/cleanup":
                result = ctx.cleanup_all()
                self._send_json(result)
                return

            self._send_json({"ok": False, "error": "Bilinmeyen uç nokta."}, status=HTTPStatus.NOT_FOUND)

    return LocalRequestHandler


def create_server(host: str = "127.0.0.1", port: int = 8765) -> tuple[ThreadingHTTPServer, AppContext]:
    ctx = AppContext()
    handler = make_handler(ctx)
    server = ThreadingHTTPServer((host, port), handler)
    return server, ctx
