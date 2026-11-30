from __future__ import annotations

import json
from dataclasses import dataclass
from pathlib import Path
from typing import Optional

from .url_security import is_official_domain_match


DATA_PATH = Path(__file__).resolve().parent.parent / "data" / "deletion_directory.json"


@dataclass(frozen=True)
class DeletionDirectoryEntry:
    domain: str
    official_domains: tuple[str, ...]
    delete_url: str
    help_url: str
    source: str
    notes: str
    verified: bool


_CACHE: Optional[dict[str, dict]] = None


def _load_raw_directory() -> dict[str, dict]:
    global _CACHE
    if _CACHE is not None:
        return _CACHE
    if not DATA_PATH.exists():
        _CACHE = {}
        return _CACHE
    with DATA_PATH.open("r", encoding="utf-8") as fh:
        data = json.load(fh)
    _CACHE = {k.strip().lower(): v for k, v in data.items() if isinstance(v, dict)}
    return _CACHE


def lookup_deletion_info(domain: str) -> Optional[DeletionDirectoryEntry]:
    """Yerel dizinden silme/yardim baglantisini bulur ve resmi alan adi eslesmesini dogrular."""
    key = (domain or "").strip().lower()
    if not key:
        return None
    raw_dir = _load_raw_directory()
    entry = raw_dir.get(key)
    if not entry:
        return None

    official_domains = tuple(
        d.strip().lower() for d in entry.get("official_domains", [key]) if isinstance(d, str) and d.strip()
    ) or (key,)
    delete_url = (entry.get("delete_url") or "").strip()
    help_url = (entry.get("help_url") or "").strip()
    source = (entry.get("source") or "directory_suggestion").strip()
    notes = (entry.get("notes") or "").strip()

    # Resmi kaynak isaretli olsa bile son adresin beklenen resmi alan adiyla eslestigini dogrula
    verified = False
    if source == "official" and delete_url:
        ok, _ = is_official_domain_match(official_domains, delete_url, require_https=True)
        verified = ok

    return DeletionDirectoryEntry(
        domain=key,
        official_domains=official_domains,
        delete_url=delete_url,
        help_url=help_url,
        source=source,
        notes=notes,
        verified=verified,
    )


def get_official_domains_for(domain: str) -> tuple[str, ...]:
    info = lookup_deletion_info(domain)
    if info:
        return info.official_domains
    cleaned = (domain or "").strip().lower()
    return (cleaned,) if cleaned else ()
