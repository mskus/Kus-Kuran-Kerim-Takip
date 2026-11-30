from __future__ import annotations

import ipaddress
from dataclasses import dataclass
from urllib.parse import urlparse, urlunparse


# Sik kullanilan iki parcali genel alan adi uzantilari
TWO_PART_TLDS = {
    "com.tr", "org.tr", "net.tr", "gov.tr", "edu.tr", "gen.tr", "bel.tr", "k12.tr",
    "co.uk", "org.uk", "ac.uk", "gov.uk",
    "com.au", "net.au", "org.au",
    "co.jp", "ne.jp", "or.jp",
    "com.br", "com.mx", "co.in", "co.kr", "co.nz", "co.za", "com.sg", "com.hk",
}

BLOCKED_LOCAL_SUFFIXES = (
    ".local",
    ".localhost",
    ".internal",
    ".lan",
    ".home",
    ".corp",
    ".localdomain",
)


@dataclass(frozen=True)
class URLCheckResult:
    valid: bool
    clean_url: str
    host: str
    domain: str
    error: str = ""


def extract_registrable_domain(hostname: str) -> str:
    host = hostname.strip().lower().rstrip(".")
    parts = [p for p in host.split(".") if p]
    if len(parts) < 2:
        return host
    last_two = ".".join(parts[-2:])
    if last_two in TWO_PART_TLDS and len(parts) >= 3:
        return ".".join(parts[-3:])
    return last_two


def _is_blocked_ip(hostname: str) -> bool:
    try:
        ip = ipaddress.ip_address(hostname.strip("[]"))
    except ValueError:
        return False
    return (
        ip.is_private
        or ip.is_loopback
        or ip.is_link_local
        or ip.is_multicast
        or ip.is_reserved
        or ip.is_unspecified
    )


def parse_and_validate_url(raw_url: str) -> URLCheckResult:
    """URL'yi dogrular, yerel/gecersiz adresleri engeller ve sorgu/parca bilgisini temizler."""
    raw = (raw_url or "").strip()
    if not raw:
        return URLCheckResult(False, "", "", "", "URL boş.")

    if "://" not in raw:
        # android:// vb. semalar burada yakalanmaz; sadece semasiz alan adina https eklemeden once kontrol et
        if raw.startswith(("javascript:", "data:", "file:", "about:", "chrome:", "mailto:")):
            return URLCheckResult(False, "", "", "", "Desteklenmeyen URL şeması.")
        candidate = "https://" + raw
    else:
        candidate = raw

    try:
        parsed = urlparse(candidate)
    except ValueError:
        return URLCheckResult(False, "", "", "", "URL ayrıştırılamadı.")

    scheme = (parsed.scheme or "").lower()
    if scheme not in ("http", "https"):
        return URLCheckResult(False, "", "", "", f"Otomatik açılmayan şema: {scheme}")

    hostname = (parsed.hostname or "").strip().lower().rstrip(".")
    if not hostname:
        return URLCheckResult(False, "", "", "", "Alan adı bulunamadı.")

    if hostname == "localhost" or any(hostname.endswith(sfx) for sfx in BLOCKED_LOCAL_SUFFIXES):
        return URLCheckResult(False, "", hostname, hostname, "Yerel ağ adresi otomatik açılmaz.")

    if _is_blocked_ip(hostname):
        return URLCheckResult(False, "", hostname, hostname, "Özel veya yerel IP adresi otomatik açılmaz.")

    # Genel IP adreslerini de parola otomasyonu icin guvenli sayma
    try:
        ipaddress.ip_address(hostname.strip("[]"))
        return URLCheckResult(False, "", hostname, hostname, "Doğrudan IP adresleri otomatik açılmaz.")
    except ValueError:
        pass

    if "." not in hostname:
        return URLCheckResult(False, "", hostname, hostname, "Geçerli genel alan adı değil.")

    domain = extract_registrable_domain(hostname)
    # Sorgu ve fragment kisimlarini (olasi token/gizli bilgi sizmasini onlemek icin) kalici kayda alma
    netloc = hostname
    if parsed.port and not ((scheme == "https" and parsed.port == 443) or (scheme == "http" and parsed.port == 80)):
        netloc = f"{hostname}:{parsed.port}"
    clean_path = parsed.path or "/"
    clean_url = urlunparse((scheme, netloc, clean_path, "", "", ""))

    return URLCheckResult(True, clean_url, hostname, domain, "")


def is_official_domain_match(
    expected_domains: list[str] | tuple[str, ...] | str,
    current_url: str,
    require_https: bool = True,
) -> tuple[bool, str]:
    """Mevcut sayfa URL'sinin beklenen resmi alan adlariyla eslestigini dogrular."""
    if isinstance(expected_domains, str):
        allowed = [expected_domains]
    else:
        allowed = list(expected_domains)

    allowed_clean = [d.strip().lower().rstrip(".") for d in allowed if d and d.strip()]
    if not allowed_clean:
        return False, "Beklenen resmi alan adı tanımlı değil."

    check = parse_and_validate_url(current_url)
    if not check.valid:
        return False, f"Geçersiz veya engellenen URL: {check.error}"

    parsed = urlparse(check.clean_url)
    if require_https and parsed.scheme != "https":
        return False, "Parola girişi için HTTPS bağlantısı zorunludur."

    host = check.host
    for allowed_domain in allowed_clean:
        if host == allowed_domain or host.endswith("." + allowed_domain):
            return True, f"Resmi alan adı doğrulandı ({allowed_domain})."

    return False, f"Alan adı uyuşmazlığı: mevcut '{host}', beklenen {', '.join(allowed_clean)}."
