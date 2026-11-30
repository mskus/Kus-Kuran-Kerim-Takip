from __future__ import annotations

import csv
import hashlib
import io
from dataclasses import dataclass

from .directory import lookup_deletion_info
from .models import (
    AccountRecord,
    STATUS_BEKLIYOR,
    STATUS_INCELEME,
    STATUS_SILME_SAYFASI_BULUNDU,
    SecretVault,
)
from .site_flows import has_site_flow
from .url_security import parse_and_validate_url


URL_ALIASES = {"url", "website", "origin", "site", "login_uri", "web", "adres"}
USERNAME_ALIASES = {"username", "user", "email", "login_username", "login", "kullanici", "kullanıcı"}
PASSWORD_ALIASES = {"password", "pass", "login_password", "parola", "sifre", "şifre"}
NAME_ALIASES = {"name", "title", "site_name", "ad", "platform"}


class CSVFormatError(ValueError):
    """CSV bicimi taninmadiginda icerik sizdirmadan firlatilan hata."""


@dataclass
class CSVImportSummary:
    total_rows: int
    imported_accounts: int
    unique_domains: int
    invalid_url_count: int
    deletion_links_found: int
    passwords_loaded_in_memory: int


def _decode_csv_bytes(raw_bytes: bytes) -> str:
    if not raw_bytes:
        raise CSVFormatError("Seçilen CSV dosyası boş.")
    for encoding in ("utf-8-sig", "utf-8", "cp1254", "latin-1"):
        try:
            return raw_bytes.decode(encoding)
        except UnicodeDecodeError:
            continue
    raise CSVFormatError("CSV dosyasının karakter kodlaması okunamadı. UTF-8 dışa aktarım kullanın.")


def _find_column(fieldnames: list[str], aliases: set[str]) -> str | None:
    for col in fieldnames:
        normalized = (col or "").strip().lower()
        if normalized in aliases:
            return col
    return None


def _make_account_id(domain_or_key: str, username: str) -> str:
    digest = hashlib.sha256(f"{domain_or_key.lower()}|{username.lower()}".encode("utf-8")).hexdigest()
    return digest[:16]


def parse_csv_in_memory(
    raw_bytes: bytes,
    vault: SecretVault,
    source_label: str = "Google Password Manager CSV",
) -> tuple[list[AccountRecord], CSVImportSummary]:
    """CSV baytlarini yalnizca bellekte okur; parolalari yalnizca SecretVault'a koyar."""
    text = _decode_csv_bytes(raw_bytes)
    stream = io.StringIO(text, newline="")

    try:
        reader = csv.DictReader(stream)
        fieldnames = reader.fieldnames or []
    except csv.Error as exc:
        raise CSVFormatError("CSV yapısı ayrıştırılamadı. Dosyanın geçerli bir CSV olduğundan emin olun.") from exc

    if not fieldnames:
        raise CSVFormatError(
            "CSV başlık satırı bulunamadı. Beklenen sütunlar: url, username, password."
        )

    url_col = _find_column(fieldnames, URL_ALIASES)
    user_col = _find_column(fieldnames, USERNAME_ALIASES)
    pass_col = _find_column(fieldnames, PASSWORD_ALIASES)
    name_col = _find_column(fieldnames, NAME_ALIASES)

    missing = []
    if not url_col:
        missing.append("url")
    if not user_col:
        missing.append("username")
    if not pass_col:
        missing.append("password")

    if missing:
        raise CSVFormatError(
            f"Tanınmayan CSV biçimi. Eksik zorunlu sütunlar: {', '.join(missing)}. "
            "Google Şifre Yöneticisi dışa aktarımında url, username ve password sütunları bulunmalıdır."
        )

    records_by_id: dict[str, AccountRecord] = {}
    total_rows = 0
    invalid_url_count = 0
    deletion_links_found = 0
    passwords_loaded = 0

    try:
        for row in reader:
            total_rows += 1
            raw_url = (row.get(url_col) or "").strip()
            username = (row.get(user_col) or "").strip()
            password = row.get(pass_col) or ""
            raw_name = (row.get(name_col) or "").strip() if name_col else ""

            if not raw_url and not username:
                continue

            url_check = parse_and_validate_url(raw_url)
            if url_check.valid:
                domain = url_check.domain
                host = url_check.host
                clean_url = url_check.clean_url
                site_name = raw_name or domain
                url_valid = True
                url_error = ""
            else:
                invalid_url_count += 1
                domain = url_check.domain or "gecersiz-url"
                host = url_check.host or "gecersiz-url"
                clean_url = ""
                site_name = raw_name or host
                url_valid = False
                url_error = url_check.error

            display_user = username or "(kullanıcı adı yok)"
            account_id = _make_account_id(domain if url_valid else f"invalid:{site_name}", display_user)

            if password:
                vault.set_password(account_id, password)
                passwords_loaded += 1

            if account_id in records_by_id:
                continue

            delete_url = ""
            help_url = ""
            delete_verified = False
            status = STATUS_BEKLIYOR
            note = ""

            if not url_valid:
                status = STATUS_INCELEME
                note = f"Otomatik açılmıyor: {url_error}"
            else:
                info = lookup_deletion_info(domain)
                if info:
                    delete_url = info.delete_url
                    help_url = info.help_url
                    delete_verified = info.verified
                    if delete_url or help_url:
                        deletion_links_found += 1
                        status = STATUS_SILME_SAYFASI_BULUNDU
                        note = info.notes if info.verified else f"Öneri bağlantısı (doğrulama gerekir): {info.notes}"

            record = AccountRecord(
                id=account_id,
                site_name=site_name,
                domain=domain,
                host=host,
                url=clean_url,
                url_valid=url_valid,
                url_error=url_error,
                username=display_user,
                source=source_label,
                status=status,
                action_note=note,
                delete_url=delete_url,
                help_url=help_url,
                delete_url_verified=delete_verified,
                user_verified_url=False,
                has_site_flow=has_site_flow(domain) if url_valid else False,
            )
            records_by_id[account_id] = record
    except csv.Error as exc:
        raise CSVFormatError("CSV satırları okunurken biçim hatası oluştu.") from exc

    records = list(records_by_id.values())
    unique_domains = len({r.domain for r in records if r.url_valid})
    summary = CSVImportSummary(
        total_rows=total_rows,
        imported_accounts=len(records),
        unique_domains=unique_domains,
        invalid_url_count=invalid_url_count,
        deletion_links_found=deletion_links_found,
        passwords_loaded_in_memory=passwords_loaded,
    )
    return records, summary
