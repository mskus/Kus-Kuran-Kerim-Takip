from __future__ import annotations

from dataclasses import dataclass
from typing import Any, Optional

from .directory import get_official_domains_for
from .models import (
    STATUS_CAPTCHA,
    STATUS_INCELEME,
    STATUS_KULLANICI_GIRISI,
    STATUS_ONAY_BEKLIYOR,
)
from .url_security import is_official_domain_match


CAPTCHA_SELECTORS = (
    "iframe[src*='recaptcha']",
    "iframe[src*='hcaptcha']",
    "iframe[src*='turnstile']",
    "iframe[src*='arkoselabs']",
    "iframe[src*='funcaptcha']",
    ".g-recaptcha",
    ".h-captcha",
    "[data-sitekey]",
)

CHALLENGE_TEXT_HINTS = (
    "captcha",
    "verify you are human",
    "two-factor",
    "2fa",
    "authenticator",
    "verification code",
    "doğrulama kodu",
    "güvenlik sorusu",
    "security question",
    "sms",
    "one-time password",
)

USERNAME_CANDIDATE_SELECTORS = (
    "input[autocomplete='username']",
    "input[type='email']",
    "input[name*='email' i]",
    "input[name*='user' i]",
    "input[name*='login' i]",
    "input[id*='email' i]",
    "input[id*='user' i]",
    "input[id*='login' i]",
    "input[type='text']",
)


@dataclass(frozen=True)
class SiteFlow:
    domain: str
    login_url: str
    delete_url: str
    username_selector: str
    password_selector: str
    submit_selector: str


@dataclass(frozen=True)
class FlowOutcome:
    status: str
    note: str
    ready_for_confirmation: bool = False


SITE_FLOWS: dict[str, SiteFlow] = {
    "github.com": SiteFlow(
        domain="github.com",
        login_url="https://github.com/login",
        delete_url="https://github.com/settings/admin",
        username_selector="input#login_field",
        password_selector="input#password",
        submit_selector="input[type='submit'][name='commit']",
    ),
    "reddit.com": SiteFlow(
        domain="reddit.com",
        login_url="https://www.reddit.com/login/",
        delete_url="https://www.reddit.com/settings/account",
        username_selector="input[name='username']",
        password_selector="input[name='password']",
        submit_selector="button[type='submit']",
    ),
}


def has_site_flow(domain: str) -> bool:
    return (domain or "").strip().lower() in SITE_FLOWS


def get_site_flow(domain: str) -> Optional[SiteFlow]:
    return SITE_FLOWS.get((domain or "").strip().lower())


def detect_challenge_or_captcha(page: Any) -> Optional[str]:
    """Sayfada CAPTCHA, 2FA veya dogrulama adimi olup olmadigini kontrol eder; asla atlamaya calismaz."""
    for sel in CAPTCHA_SELECTORS:
        try:
            if page.locator(sel).count() > 0:
                return "Sayfada CAPTCHA bileşeni tespit edildi; elle tamamlanması bekleniyor."
        except Exception:
            continue

    try:
        url_lower = (page.url or "").lower()
        if any(k in url_lower for k in ("two-factor", "2fa", "challenge", "captcha", "verify", "otp")):
            return "Doğrulama/güvenlik sayfası tespit edildi; kontrol kullanıcıya bırakıldı."
    except Exception:
        pass

    try:
        body_text = (page.inner_text("body", timeout=1500) or "").lower()[:4000]
        for hint in CHALLENGE_TEXT_HINTS:
            if hint in body_text:
                return "Sayfada ek doğrulama/CAPTCHA ifadesi görüldü; kontrol kullanıcıya bırakıldı."
    except Exception:
        pass

    return None


def _first_visible(locator: Any) -> Optional[Any]:
    try:
        count = locator.count()
    except Exception:
        return None
    for i in range(min(count, 6)):
        cand = locator.nth(i)
        try:
            if cand.is_visible() and cand.is_enabled():
                return cand
        except Exception:
            continue
    return None


def try_fill_credentials_on_verified_page(
    page: Any,
    domain: str,
    username: str,
    password: Optional[str],
) -> FlowOutcome:
    """Mevcut acik sayfada resmi alan adi HTTPS olarak dogrulaniyorsa kullanici adi ve parolayi doldurur.

    CAPTCHA veya diger guvenlik onlemleri olsa bile kullanici bilgilerini doldurur;
    ancak CAPTCHA'yi asla cozmeye/atlamaya calismaz ve formu otomatik gondermez.
    """
    official_domains = get_official_domains_for(domain)
    ok, reason = is_official_domain_match(official_domains, page.url, require_https=True)
    if not ok:
        return FlowOutcome(
            status=STATUS_INCELEME,
            note=f"Parola yazılmadı; {reason}",
        )

    challenge = detect_challenge_or_captcha(page)
    filled_user = False
    filled_pass = False

    # Kullanici adi alanini bul ve doldur
    if username and username != "(kullanıcı adı yok)":
        for sel in USERNAME_CANDIDATE_SELECTORS:
            cand = _first_visible(page.locator(sel))
            if cand is not None:
                try:
                    cand.fill(username)
                    filled_user = True
                    break
                except Exception:
                    continue

    # Parola alanini bul ve doldur (son kez alan adi dogrula)
    if password:
        ok_again, reason_again = is_official_domain_match(official_domains, page.url, require_https=True)
        if not ok_again:
            return FlowOutcome(
                status=STATUS_INCELEME,
                note=f"Alan adı değişti, parola yazılmadı: {reason_again}",
            )
        pass_cand = _first_visible(page.locator("input[type='password']"))
        if pass_cand is not None:
            try:
                pass_cand.fill(password)
                filled_pass = True
            except Exception:
                pass

    if filled_user or filled_pass:
        parts = []
        if filled_user:
            parts.append("kullanıcı adı")
        if filled_pass:
            parts.append("parola")
        filled_desc = " ve ".join(parts)
        if challenge:
            return FlowOutcome(
                status=STATUS_CAPTCHA,
                note=f"Sayfada {filled_desc} dolduruldu. CAPTCHA/doğrulama tespit edildi; tarayıcıda elle tamamlayıp giriş yapın.",
            )
        return FlowOutcome(
            status=STATUS_KULLANICI_GIRISI,
            note=f"Sayfada {filled_desc} dolduruldu. Tarayıcıda kontrol edip giriş yapabilirsiniz.",
        )

    if challenge:
        return FlowOutcome(status=STATUS_CAPTCHA, note=challenge)

    return FlowOutcome(
        status=STATUS_KULLANICI_GIRISI,
        note="Bu sayfada görünür giriş alanı bulunamadı. Giriş sayfasına gidip 'Bilgileri Doldur' düğmesini kullanabilir veya elle giriş yapabilirsiniz.",
    )


def run_site_specific_login(
    page: Any,
    flow: SiteFlow,
    username: str,
    password: Optional[str],
) -> FlowOutcome:
    """Siteye ozel giris akisi.

    Kurallar:
    - Parola yazmadan once mevcut URL'nin resmi alan adiyla HTTPS eslestigini dogrular.
    - CAPTCHA/guvenlik onlemi olsa bile kullanici adi ve parolayi doldurur, ardindan durup kontrolu kullaniciya birakir.
    - Silme dugmesine ASLA otomatik basmaz.
    """
    official_domains = get_official_domains_for(flow.domain)

    page.goto(flow.login_url, wait_until="domcontentloaded", timeout=20000)

    # 1. Alan adi ve HTTPS dogrulamasi
    ok, reason = is_official_domain_match(official_domains, page.url, require_https=True)
    if not ok:
        return FlowOutcome(
            status=STATUS_INCELEME,
            note=f"Parola yazılmadı; {reason}",
        )

    # 2. Giris alanlarini tanima ve CAPTCHA olsa dahi bilgileri doldurma
    challenge_before = detect_challenge_or_captcha(page)

    user_loc = page.locator(flow.username_selector)
    pass_loc = page.locator(flow.password_selector)
    submit_loc = page.locator(flow.submit_selector)

    if user_loc.count() != 1 or pass_loc.count() != 1:
        # Ozel seciciler degismisse guvenli genel alan doldurmayi dene (otomatik gondermez)
        return try_fill_credentials_on_verified_page(page, flow.domain, username, password)

    if not user_loc.is_visible() or not pass_loc.is_visible():
        return try_fill_credentials_on_verified_page(page, flow.domain, username, password)

    # Parola yazmadan hemen once son alan adi kontrolu
    ok_again, reason_again = is_official_domain_match(official_domains, page.url, require_https=True)
    if not ok_again:
        return FlowOutcome(
            status=STATUS_INCELEME,
            note=f"Yönlendirme/alan adı değişikliği tespit edildi, parola yazılmadı: {reason_again}",
        )

    if username and username != "(kullanıcı adı yok)":
        user_loc.fill(username)
    if password:
        pass_loc.fill(password)
    else:
        return FlowOutcome(
            status=STATUS_KULLANICI_GIRISI,
            note="Kullanıcı adı dolduruldu ancak bellekte parola yok; tarayıcıda elle devam edin.",
        )

    # CAPTCHA/guvenlik adimi varsa bilgileri doldurduktan sonra DUR (asla atlamaya calisma)
    if challenge_before:
        return FlowOutcome(
            status=STATUS_CAPTCHA,
            note="Kullanıcı adı ve parola dolduruldu. Sayfada CAPTCHA/güvenlik doğrulaması var; tarayıcıda elle tamamlayıp giriş yapın.",
        )

    if submit_loc.count() < 1:
        return FlowOutcome(
            status=STATUS_KULLANICI_GIRISI,
            note="Kullanıcı adı ve parola dolduruldu. Giriş düğmesine tarayıcıdan basabilirsiniz.",
        )

    submit_loc.first.click()

    try:
        page.wait_for_load_state("domcontentloaded", timeout=10000)
    except Exception:
        pass

    # Giris sonrasi CAPTCHA / 2FA / alan adi kontrolu
    challenge_after = detect_challenge_or_captcha(page)
    if challenge_after:
        return FlowOutcome(status=STATUS_CAPTCHA, note=challenge_after)

    ok_post, reason_post = is_official_domain_match(official_domains, page.url, require_https=True)
    if not ok_post:
        return FlowOutcome(
            status=STATUS_INCELEME,
            note=f"Giriş sonrası beklenmedik alan adı: {reason_post}",
        )

    if page.locator(flow.password_selector).count() > 0:
        return FlowOutcome(
            status=STATUS_KULLANICI_GIRISI,
            note="Otomatik giriş tamamlanamadı (hatalı bilgi veya ek doğrulama olabilir). Tarayıcıdan elle devam edin.",
        )

    # Dogrulanmis silme sayfasina git ve SON ONAY oncesi DUR
    page.goto(flow.delete_url, wait_until="domcontentloaded", timeout=20000)
    ok_del, reason_del = is_official_domain_match(official_domains, page.url, require_https=True)
    if not ok_del:
        return FlowOutcome(
            status=STATUS_INCELEME,
            note=f"Silme sayfası yönlendirmesi doğrulanamadı: {reason_del}",
        )

    return FlowOutcome(
        status=STATUS_ONAY_BEKLIYOR,
        note="Silme sayfası açıldı. Son onay vermeden hiçbir silme düğmesine basılmadı.",
        ready_for_confirmation=True,
    )
