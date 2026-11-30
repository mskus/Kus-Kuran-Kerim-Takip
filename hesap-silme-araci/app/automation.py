from __future__ import annotations

import importlib.util
import queue
import shutil
import tempfile
import threading
from dataclasses import dataclass
from typing import Any, Optional

from .directory import get_official_domains_for
from .models import (
    STATUS_INCELEME,
    STATUS_ONAY_BEKLIYOR,
    SecretVault,
)
from .site_flows import (
    get_site_flow,
    run_site_specific_login,
    try_fill_credentials_on_verified_page,
)
from .storage import StateStorage
from .url_security import is_official_domain_match


def is_playwright_installed() -> bool:
    return importlib.util.find_spec("playwright") is not None


@dataclass
class _Command:
    action: str
    payload: dict[str, Any]
    reply: queue.Queue


class AutomationManager:
    """Her seferinde yalnizca tek bir hesabi isleyen sirali Playwright oturum yoneticisi."""

    def __init__(self, storage: StateStorage, vault: SecretVault) -> None:
        self.storage = storage
        self.vault = vault
        self._cmd_queue: queue.Queue[_Command] = queue.Queue()
        self._state_lock = threading.Lock()
        self._active_account_id: Optional[str] = None
        self._active_platform: str = ""
        self._active_username: str = ""
        self._active_url: str = ""
        self._active_note: str = ""
        self._confirmed_account_id: Optional[str] = None
        self._worker = threading.Thread(target=self._worker_loop, name="playwright-worker", daemon=True)
        self._worker.start()

    def get_active_session(self) -> Optional[dict[str, Any]]:
        with self._state_lock:
            if not self._active_account_id:
                return None
            account_id = self._active_account_id
            return {
                "account_id": account_id,
                "platform": self._active_platform,
                "username": self._active_username,
                "password": self.vault.get_password(account_id) or "",
                "has_password": self.vault.has_password(account_id),
                "current_url": self._active_url,
                "note": self._active_note,
                "final_confirmed": self._confirmed_account_id == account_id,
            }

    def _send(self, action: str, payload: Optional[dict[str, Any]] = None, timeout: float = 45.0) -> dict[str, Any]:
        reply_q: queue.Queue = queue.Queue(maxsize=1)
        self._cmd_queue.put(_Command(action=action, payload=payload or {}, reply=reply_q))
        try:
            return reply_q.get(timeout=timeout)
        except queue.Empty:
            return {"ok": False, "error": "Tarayıcı komutu zaman aşımına uğradı."}

    def start_account(self, account_id: str) -> dict[str, Any]:
        return self._send("start", {"account_id": account_id})

    def fill_credentials(self, account_id: str) -> dict[str, Any]:
        return self._send("fill_credentials", {"account_id": account_id})

    def open_deletion_page(self, account_id: str) -> dict[str, Any]:
        return self._send("open_delete", {"account_id": account_id})

    def confirm_single_account(self, account_id: str) -> dict[str, Any]:
        return self._send("confirm_single", {"account_id": account_id})

    def stop_session(self) -> dict[str, Any]:
        return self._send("stop", {}, timeout=15.0)

    def shutdown(self) -> None:
        self._send("shutdown", {}, timeout=10.0)

    def _worker_loop(self) -> None:
        pw = None
        browser = None
        context = None
        page = None
        temp_dir: Optional[str] = None

        def close_browser_resources() -> None:
            nonlocal pw, browser, context, page, temp_dir
            connected = False
            if browser is not None:
                try:
                    connected = bool(browser.is_connected())
                except BaseException:
                    connected = False

            if connected:
                for obj in (page, context, browser):
                    if obj is not None:
                        try:
                            obj.close()
                        except BaseException:
                            pass
            if pw is not None:
                try:
                    pw.stop()
                except BaseException:
                    pass
            page = None
            context = None
            browser = None
            pw = None
            if temp_dir:
                shutil.rmtree(temp_dir, ignore_errors=True)
                temp_dir = None
            with self._state_lock:
                self._active_account_id = None
                self._active_platform = ""
                self._active_username = ""
                self._active_url = ""
                self._active_note = ""
                self._confirmed_account_id = None

        def is_page_alive() -> bool:
            if page is None or browser is None:
                return False
            try:
                return bool(browser.is_connected()) and not page.is_closed()
            except BaseException:
                return False

        while True:
            cmd = self._cmd_queue.get()
            try:
                if cmd.action == "shutdown":
                    close_browser_resources()
                    cmd.reply.put({"ok": True})
                    return

                if cmd.action == "stop":
                    close_browser_resources()
                    cmd.reply.put({"ok": True, "message": "Tarayıcı oturumu kapatıldı ve geçici veriler temizlendi."})
                    continue

                if cmd.action == "start":
                    account_id = cmd.payload["account_id"]
                    with self._state_lock:
                        if self._active_account_id and self._active_account_id != account_id and is_page_alive():
                            cmd.reply.put(
                                {
                                    "ok": False,
                                    "error": "Başka bir hesap oturumu açık. Hesaplar sırayla işlenir; önce mevcut oturumu kapatın.",
                                }
                            )
                            continue

                    acc = self.storage.get_account(account_id)
                    if not acc:
                        cmd.reply.put({"ok": False, "error": "Hesap bulunamadı."})
                        continue
                    if not acc.url_valid:
                        cmd.reply.put(
                            {
                                "ok": False,
                                "error": f"Bu kayıt otomatik açılamaz ({acc.url_error}).",
                            }
                        )
                        continue

                    if not is_playwright_installed():
                        cmd.reply.put(
                            {
                                "ok": False,
                                "error": "Playwright kurulu değil. Kurulum için: pip install playwright && playwright install chromium",
                            }
                        )
                        continue

                    close_browser_resources()
                    from playwright.sync_api import sync_playwright

                    temp_dir = tempfile.mkdtemp(prefix="hesap-silme-")
                    pw = sync_playwright().start()
                    browser = pw.chromium.launch(headless=False)
                    context = browser.new_context(accept_downloads=False)
                    page = context.new_page()

                    with self._state_lock:
                        self._active_account_id = acc.id
                        self._active_platform = acc.domain
                        self._active_username = acc.username
                        self._active_url = acc.url
                        self._confirmed_account_id = None

                    secrets_list = self.vault.all_secrets_for_redaction()
                    password = self.vault.get_password(acc.id)
                    flow = get_site_flow(acc.domain)

                    if flow:
                        outcome = run_site_specific_login(page, flow, acc.username, password)
                        self.storage.update_status(acc.id, outcome.status, outcome.note, secrets_list)
                        with self._state_lock:
                            self._active_url = page.url or acc.url
                            self._active_note = outcome.note
                        cmd.reply.put({"ok": True, "status": outcome.status, "note": outcome.note})
                    else:
                        target_url = acc.url
                        if acc.delete_url and (acc.delete_url_verified or acc.user_verified_url):
                            target_url = acc.delete_url

                        page.goto(target_url, wait_until="domcontentloaded", timeout=20000)
                        # Resmi alan adi dogrulanirsa CAPTCHA olsa dahi kullanici bilgilerini doldurmayi dene (otomatik gondermez)
                        outcome = try_fill_credentials_on_verified_page(page, acc.domain, acc.username, password)
                        self.storage.update_status(acc.id, outcome.status, outcome.note, secrets_list)
                        with self._state_lock:
                            self._active_url = page.url or target_url
                            self._active_note = outcome.note
                        cmd.reply.put({"ok": True, "status": outcome.status, "note": outcome.note})
                    continue

                if cmd.action == "fill_credentials":
                    account_id = cmd.payload["account_id"]
                    with self._state_lock:
                        active_id = self._active_account_id
                    if active_id != account_id or not is_page_alive():
                        cmd.reply.put({"ok": False, "error": "Açık bir tarayıcı sayfası bulunamadı."})
                        continue
                    acc = self.storage.get_account(account_id)
                    if not acc:
                        cmd.reply.put({"ok": False, "error": "Hesap bulunamadı."})
                        continue
                    password = self.vault.get_password(acc.id)
                    outcome = try_fill_credentials_on_verified_page(page, acc.domain, acc.username, password)
                    self.storage.update_status(
                        acc.id,
                        outcome.status,
                        outcome.note,
                        self.vault.all_secrets_for_redaction(),
                    )
                    with self._state_lock:
                        self._active_url = page.url or acc.url
                        self._active_note = outcome.note
                    cmd.reply.put({"ok": True, "status": outcome.status, "note": outcome.note})
                    continue

                if cmd.action == "open_delete":
                    account_id = cmd.payload["account_id"]
                    with self._state_lock:
                        active_id = self._active_account_id
                    if active_id != account_id or not is_page_alive():
                        cmd.reply.put({"ok": False, "error": "Bu hesap için aktif bir tarayıcı oturumu yok."})
                        continue

                    acc = self.storage.get_account(account_id)
                    if not acc or not acc.delete_url:
                        cmd.reply.put({"ok": False, "error": "Bu hesap için kayıtlı silme bağlantısı bulunmuyor."})
                        continue

                    if not (acc.delete_url_verified or acc.user_verified_url):
                        cmd.reply.put(
                            {
                                "ok": False,
                                "error": "Önerilen silme bağlantısı henüz doğrulanmadı. Önce bağlantıyı inceleyip doğrulayın.",
                            }
                        )
                        continue

                    official_domains = get_official_domains_for(acc.domain)
                    ok_url, reason = is_official_domain_match(official_domains, acc.delete_url, require_https=True)
                    if not ok_url and not acc.user_verified_url:
                        cmd.reply.put({"ok": False, "error": f"Silme bağlantısı doğrulanamadı: {reason}"})
                        continue

                    page.goto(acc.delete_url, wait_until="domcontentloaded", timeout=20000)
                    note = "Silme sayfası açıldı. Son silme işleminden önce tekil onay bekleniyor."
                    self.storage.update_status(
                        acc.id,
                        STATUS_ONAY_BEKLIYOR,
                        note,
                        self.vault.all_secrets_for_redaction(),
                    )
                    with self._state_lock:
                        self._active_url = page.url or acc.delete_url
                        self._active_note = note
                    cmd.reply.put({"ok": True, "status": STATUS_ONAY_BEKLIYOR, "note": note})
                    continue

                if cmd.action == "confirm_single":
                    account_id = cmd.payload["account_id"]
                    acc = self.storage.get_account(account_id)
                    if not acc:
                        cmd.reply.put({"ok": False, "error": "Hesap bulunamadı."})
                        continue
                    with self._state_lock:
                        self._confirmed_account_id = account_id
                        self._active_note = (
                            "Tekil silme onayı kaydedildi. Açık tarayıcı penceresinde son silme adımını "
                            "tamamladıktan sonra 'Silindi İşaretle' düğmesine basın."
                        )
                    self.storage.add_history(
                        acc.id,
                        acc.domain or acc.site_name,
                        STATUS_ONAY_BEKLIYOR,
                        "Kullanıcı bu hesap için tekil silme onayını verdi.",
                        self.vault.all_secrets_for_redaction(),
                    )
                    cmd.reply.put(
                        {
                            "ok": True,
                            "message": "Tekil onay kaydedildi. Tarayıcıda son adımı tamamladıktan sonra hesabı 'Silindi' işaretleyebilirsiniz.",
                        }
                    )
                    continue

                cmd.reply.put({"ok": False, "error": f"Bilinmeyen komut: {cmd.action}"})
            except Exception as exc:
                err_msg = f"Tarayıcı işleminde hata: {type(exc).__name__}"
                with self._state_lock:
                    active_id = self._active_account_id
                if active_id:
                    try:
                        self.storage.update_status(
                            active_id,
                            STATUS_INCELEME,
                            f"{err_msg}. Elle kontrol edin.",
                            self.vault.all_secrets_for_redaction(),
                        )
                    except Exception:
                        pass
                cmd.reply.put({"ok": False, "error": err_msg})
