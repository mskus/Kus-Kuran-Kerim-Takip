from __future__ import annotations

import csv
import io
import os
import sqlite3
import threading
from pathlib import Path
from typing import Iterable, Optional

from .models import AccountRecord, VALID_STATUSES, sanitize_note, utc_now_iso


DEFAULT_DB_PATH = Path(__file__).resolve().parent.parent / "data" / "state.db"


class StateStorage:
    """Parola icermeyen kalici SQLite durum ve islem gecmisi deposu."""

    def __init__(self, db_path: Path = DEFAULT_DB_PATH) -> None:
        self.db_path = db_path
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        self._init_db()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(str(self.db_path), timeout=10.0)
        conn.row_factory = sqlite3.Row
        return conn

    def _init_db(self) -> None:
        with self._lock, self._connect() as conn:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS accounts (
                    id TEXT PRIMARY KEY,
                    site_name TEXT NOT NULL,
                    domain TEXT NOT NULL,
                    host TEXT NOT NULL,
                    url TEXT NOT NULL,
                    url_valid INTEGER NOT NULL,
                    url_error TEXT NOT NULL,
                    username TEXT NOT NULL,
                    source TEXT NOT NULL,
                    status TEXT NOT NULL,
                    action_note TEXT NOT NULL,
                    delete_url TEXT NOT NULL,
                    help_url TEXT NOT NULL,
                    delete_url_verified INTEGER NOT NULL,
                    user_verified_url INTEGER NOT NULL,
                    has_site_flow INTEGER NOT NULL,
                    updated_at TEXT NOT NULL
                )
                """
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    timestamp TEXT NOT NULL,
                    account_id TEXT NOT NULL,
                    platform TEXT NOT NULL,
                    status TEXT NOT NULL,
                    note TEXT NOT NULL
                )
                """
            )
            conn.execute("CREATE INDEX IF NOT EXISTS idx_accounts_domain ON accounts(domain)")
            conn.execute("CREATE INDEX IF NOT EXISTS idx_accounts_status ON accounts(status)")
            conn.commit()
        try:
            os.chmod(self.db_path, 0o600)
        except OSError:
            pass

    @staticmethod
    def _row_to_account(row: sqlite3.Row) -> AccountRecord:
        return AccountRecord(
            id=row["id"],
            site_name=row["site_name"],
            domain=row["domain"],
            host=row["host"],
            url=row["url"],
            url_valid=bool(row["url_valid"]),
            url_error=row["url_error"],
            username=row["username"],
            source=row["source"],
            status=row["status"],
            action_note=row["action_note"],
            delete_url=row["delete_url"],
            help_url=row["help_url"],
            delete_url_verified=bool(row["delete_url_verified"]),
            user_verified_url=bool(row["user_verified_url"]),
            has_site_flow=bool(row["has_site_flow"]),
            updated_at=row["updated_at"],
        )

    def replace_accounts(self, records: Iterable[AccountRecord]) -> None:
        """Yeni CSV yuklendiginde eski CSV'deki kayitlari temizler; yeni CSV'de de bulunan hesaplarin durum/notlarini korur."""
        records_list = list(records)
        new_ids = {rec.id for rec in records_list}
        with self._lock, self._connect() as conn:
            existing_rows = conn.execute(
                "SELECT id, status, action_note, user_verified_url FROM accounts"
            ).fetchall()
            existing_map = {row["id"]: row for row in existing_rows}

            # Yeni CSV'de olmayan eski kayitlari sil
            stale_ids = [old_id for old_id in existing_map.keys() if old_id not in new_ids]
            if stale_ids:
                conn.executemany("DELETE FROM accounts WHERE id = ?", [(sid,) for sid in stale_ids])

            for rec in records_list:
                existing = existing_map.get(rec.id)
                if existing:
                    conn.execute(
                        """
                        UPDATE accounts
                        SET site_name = ?, domain = ?, host = ?, url = ?, url_valid = ?,
                            url_error = ?, username = ?, source = ?, delete_url = ?,
                            help_url = ?, delete_url_verified = ?, has_site_flow = ?
                        WHERE id = ?
                        """,
                        (
                            rec.site_name,
                            rec.domain,
                            rec.host,
                            rec.url,
                            int(rec.url_valid),
                            rec.url_error,
                            rec.username,
                            rec.source,
                            rec.delete_url,
                            rec.help_url,
                            int(rec.delete_url_verified),
                            int(rec.has_site_flow),
                            rec.id,
                        ),
                    )
                else:
                    conn.execute(
                        """
                        INSERT INTO accounts (
                            id, site_name, domain, host, url, url_valid, url_error,
                            username, source, status, action_note, delete_url, help_url,
                            delete_url_verified, user_verified_url, has_site_flow, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        (
                            rec.id,
                            rec.site_name,
                            rec.domain,
                            rec.host,
                            rec.url,
                            int(rec.url_valid),
                            rec.url_error,
                            rec.username,
                            rec.source,
                            rec.status,
                            sanitize_note(rec.action_note),
                            rec.delete_url,
                            rec.help_url,
                            int(rec.delete_url_verified),
                            int(rec.user_verified_url),
                            int(rec.has_site_flow),
                            rec.updated_at,
                        ),
                    )
            conn.commit()

    def list_accounts(self) -> list[AccountRecord]:
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                "SELECT * FROM accounts ORDER BY domain ASC, username ASC"
            ).fetchall()
        return [self._row_to_account(r) for r in rows]

    def get_account(self, account_id: str) -> Optional[AccountRecord]:
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT * FROM accounts WHERE id = ?", (account_id,)).fetchone()
        return self._row_to_account(row) if row else None

    def update_status(
        self,
        account_id: str,
        status: str,
        note: str = "",
        secrets_for_redaction: Iterable[str] = (),
        record_history: bool = True,
    ) -> Optional[AccountRecord]:
        if status not in VALID_STATUSES:
            raise ValueError(f"Geçersiz durum: {status}")

        safe_note = sanitize_note(note, secrets_for_redaction)
        now = utc_now_iso()
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT * FROM accounts WHERE id = ?", (account_id,)).fetchone()
            if not row:
                return None
            conn.execute(
                "UPDATE accounts SET status = ?, action_note = ?, updated_at = ? WHERE id = ?",
                (status, safe_note, now, account_id),
            )
            if record_history:
                conn.execute(
                    """
                    INSERT INTO history (timestamp, account_id, platform, status, note)
                    VALUES (?, ?, ?, ?, ?)
                    """,
                    (now, account_id, row["domain"] or row["site_name"], status, safe_note),
                )
            conn.commit()
            updated = conn.execute("SELECT * FROM accounts WHERE id = ?", (account_id,)).fetchone()
        return self._row_to_account(updated) if updated else None

    def mark_url_verified(
        self,
        account_id: str,
        secrets_for_redaction: Iterable[str] = (),
    ) -> Optional[AccountRecord]:
        now = utc_now_iso()
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT * FROM accounts WHERE id = ?", (account_id,)).fetchone()
            if not row:
                return None
            note = sanitize_note("Önerilen silme bağlantısı kullanıcı tarafından doğrulandı.", secrets_for_redaction)
            conn.execute(
                "UPDATE accounts SET user_verified_url = 1, action_note = ?, updated_at = ? WHERE id = ?",
                (note, now, account_id),
            )
            conn.execute(
                """
                INSERT INTO history (timestamp, account_id, platform, status, note)
                VALUES (?, ?, ?, ?, ?)
                """,
                (now, account_id, row["domain"] or row["site_name"], row["status"], note),
            )
            conn.commit()
            updated = conn.execute("SELECT * FROM accounts WHERE id = ?", (account_id,)).fetchone()
        return self._row_to_account(updated) if updated else None

    def add_history(
        self,
        account_id: str,
        platform: str,
        status: str,
        note: str,
        secrets_for_redaction: Iterable[str] = (),
    ) -> None:
        now = utc_now_iso()
        safe_note = sanitize_note(note, secrets_for_redaction)
        with self._lock, self._connect() as conn:
            conn.execute(
                """
                INSERT INTO history (timestamp, account_id, platform, status, note)
                VALUES (?, ?, ?, ?, ?)
                """,
                (now, account_id, platform, status, safe_note),
            )
            conn.commit()

    def list_history(self, limit: int = 200) -> list[dict]:
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                "SELECT id, timestamp, account_id, platform, status, note FROM history ORDER BY id DESC LIMIT ?",
                (limit,),
            ).fetchall()
        return [dict(r) for r in rows]

    def export_report_csv(self) -> str:
        """Parola sutunu icermeyen temiz sonuc raporu uretir."""
        accounts = self.list_accounts()
        buf = io.StringIO()
        writer = csv.writer(buf)
        writer.writerow(
            [
                "platform",
                "domain",
                "username",
                "source",
                "status",
                "delete_url",
                "help_url",
                "action_note",
                "updated_at",
            ]
        )
        for acc in accounts:
            writer.writerow(
                [
                    acc.site_name,
                    acc.domain,
                    acc.username,
                    acc.source,
                    acc.status,
                    acc.delete_url,
                    acc.help_url,
                    acc.action_note,
                    acc.updated_at,
                ]
            )
        return buf.getvalue()
