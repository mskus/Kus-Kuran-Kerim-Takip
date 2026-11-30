from __future__ import annotations

from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Iterable, Optional


STATUS_BEKLIYOR = "Bekliyor"
STATUS_SILME_SAYFASI_BULUNDU = "Silme sayfası bulundu"
STATUS_KULLANICI_GIRISI = "Kullanıcı girişi bekleniyor"
STATUS_CAPTCHA = "CAPTCHA/doğrulama bekleniyor"
STATUS_ONAY_BEKLIYOR = "Onay bekliyor"
STATUS_SILINDI = "Silindi"
STATUS_TAMAMLANDI = "Tamamlandı"
STATUS_BASARISIZ = "Başarısız"
STATUS_INCELEME = "Kullanıcı incelemesi gerekiyor"

VALID_STATUSES = (
    STATUS_BEKLIYOR,
    STATUS_SILME_SAYFASI_BULUNDU,
    STATUS_KULLANICI_GIRISI,
    STATUS_CAPTCHA,
    STATUS_ONAY_BEKLIYOR,
    STATUS_SILINDI,
    STATUS_TAMAMLANDI,
    STATUS_BASARISIZ,
    STATUS_INCELEME,
)


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).astimezone().strftime("%Y-%m-%d %H:%M:%S")


class SecretVault:
    """Parolalari yalnizca bellekte tutan gecici depo.

    Not: Python/isletim sistemi bellek yonetimi nedeniyle `clear()` cagrisi
    RAM hucrelerinin fiziksel olarak sifirlandigini garanti etmez; ancak
    uygulama referanslarini kaldirir ve diske hicbir sey yazmaz.
    """

    def __init__(self) -> None:
        self._passwords: dict[str, str] = {}

    def set_password(self, account_id: str, password: str) -> None:
        if password:
            self._passwords[account_id] = password

    def get_password(self, account_id: str) -> Optional[str]:
        return self._passwords.get(account_id)

    def has_password(self, account_id: str) -> bool:
        return account_id in self._passwords

    def remove(self, account_id: str) -> None:
        self._passwords.pop(account_id, None)

    def clear(self) -> int:
        count = len(self._passwords)
        self._passwords.clear()
        return count

    def all_secrets_for_redaction(self) -> list[str]:
        # Sadece log/not icinde yanlislikla parola sizmasini engellemek icin kullanilir.
        return [p for p in self._passwords.values() if len(p) >= 4]

    def __len__(self) -> int:
        return len(self._passwords)

    def __repr__(self) -> str:
        return f"<SecretVault entries={len(self._passwords)}>"

    __str__ = __repr__


def sanitize_note(note: str, secrets: Iterable[str] = ()) -> str:
    """Islem notundan olasi parola/gizli degerleri temizler ve uzunlugu sinirlar."""
    cleaned = (note or "").replace("\r", " ").replace("\n", " ").strip()
    for secret in secrets:
        if secret and secret in cleaned:
            cleaned = cleaned.replace(secret, "[GIZLENDI]")
    if len(cleaned) > 300:
        cleaned = cleaned[:297] + "..."
    return cleaned


@dataclass
class AccountRecord:
    id: str
    site_name: str
    domain: str
    host: str
    url: str
    url_valid: bool
    url_error: str
    username: str
    source: str
    status: str = STATUS_BEKLIYOR
    action_note: str = ""
    delete_url: str = ""
    help_url: str = ""
    delete_url_verified: bool = False
    user_verified_url: bool = False
    has_site_flow: bool = False
    updated_at: str = field(default_factory=utc_now_iso)

    def to_public_dict(self, has_password_in_memory: bool = False) -> dict:
        return {
            "id": self.id,
            "site_name": self.site_name,
            "domain": self.domain,
            "host": self.host,
            "url": self.url,
            "url_valid": self.url_valid,
            "url_error": self.url_error,
            "username": self.username,
            "source": self.source,
            "status": self.status,
            "action_note": self.action_note,
            "delete_url": self.delete_url,
            "help_url": self.help_url,
            "delete_url_verified": self.delete_url_verified,
            "user_verified_url": self.user_verified_url,
            "has_site_flow": self.has_site_flow,
            "has_password_in_memory": has_password_in_memory,
            "updated_at": self.updated_at,
        }
