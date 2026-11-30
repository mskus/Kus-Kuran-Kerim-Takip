"use strict";

(function () {
  const tokenMeta = document.querySelector('meta[name="session-token"]');
  const SESSION_TOKEN = tokenMeta ? tokenMeta.getAttribute("content") : "";

  const state = {
    accounts: [],
    statuses: [],
    history: [],
    activeSession: null,
    playwrightInstalled: true,
    passwordsInMemoryCount: 0,
    confirmAccountId: null,
    passwordVisible: true,
  };

  const els = {
    csvInput: document.getElementById("csvFileInput"),
    cleanupBtn: document.getElementById("cleanupBtn"),
    alertBox: document.getElementById("alertBox"),
    playwrightNotice: document.getElementById("playwrightNotice"),
    activeSessionPanel: document.getElementById("activeSessionPanel"),
    sessionPlatform: document.getElementById("sessionPlatform"),
    sessionUsername: document.getElementById("sessionUsername"),
    sessionPassword: document.getElementById("sessionPassword"),
    copyUsernameBtn: document.getElementById("copyUsernameBtn"),
    copyPasswordBtn: document.getElementById("copyPasswordBtn"),
    togglePasswordBtn: document.getElementById("togglePasswordBtn"),
    sessionNote: document.getElementById("sessionNote"),
    stopSessionBtn: document.getElementById("stopSessionBtn"),
    fillCredsBtn: document.getElementById("fillCredsBtn"),
    openDeletePageBtn: document.getElementById("openDeletePageBtn"),
    openConfirmModalBtn: document.getElementById("openConfirmModalBtn"),
    markDoneBtn: document.getElementById("markDoneBtn"),
    markFailedBtn: document.getElementById("markFailedBtn"),
    statTotal: document.getElementById("statTotal"),
    statDomains: document.getElementById("statDomains"),
    statFound: document.getElementById("statFound"),
    statDone: document.getElementById("statDone"),
    statVault: document.getElementById("statVault"),
    searchInput: document.getElementById("searchInput"),
    statusFilter: document.getElementById("statusFilter"),
    groupByDomainToggle: document.getElementById("groupByDomainToggle"),
    queueContainer: document.getElementById("queueContainer"),
    historyBody: document.getElementById("historyBody"),
    confirmModal: document.getElementById("confirmModal"),
    confirmPlatform: document.getElementById("confirmPlatform"),
    confirmDomain: document.getElementById("confirmDomain"),
    confirmUsername: document.getElementById("confirmUsername"),
    confirmUrl: document.getElementById("confirmUrl"),
    confirmCheckbox: document.getElementById("confirmCheckbox"),
    cancelConfirmBtn: document.getElementById("cancelConfirmBtn"),
    submitConfirmBtn: document.getElementById("submitConfirmBtn"),
  };

  function showAlert(message, type = "info") {
    els.alertBox.textContent = message;
    els.alertBox.className = "alert";
    if (type === "error") els.alertBox.classList.add("alert-error");
    if (type === "warn") els.alertBox.classList.add("alert-warn");
  }

  async function parseJsonSafe(res) {
    const text = await res.text();
    try {
      return JSON.parse(text);
    } catch (_err) {
      throw new Error(`Sunucudan beklenmeyen yanıt alındı (HTTP ${res.status}). Sayfayı yenileyip tekrar deneyin.`);
    }
  }

  async function apiPost(url, payload) {
    const res = await fetch(url, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Session-Token": SESSION_TOKEN,
      },
      body: JSON.stringify(payload || {}),
    });
    const data = await parseJsonSafe(res);
    if (!res.ok || data.ok === false) {
      throw new Error(data.error || "İşlem başarısız oldu.");
    }
    return data;
  }

  async function loadState() {
    const res = await fetch("/api/state", { cache: "no-store" });
    const data = await parseJsonSafe(res);
    if (!res.ok) {
      throw new Error(data.error || "Durum yüklenemedi.");
    }
    state.accounts = data.accounts || [];
    state.statuses = data.statuses || [];
    state.history = data.history || [];
    state.activeSession = data.active_session || null;
    state.playwrightInstalled = Boolean(data.playwright_installed);
    state.passwordsInMemoryCount = data.passwords_in_memory_count || 0;

    populateStatusFilter();
    renderAll();
  }

  function populateStatusFilter() {
    const current = els.statusFilter.value;
    els.statusFilter.innerHTML = '<option value="">Tüm Durumlar</option>';
    for (const s of state.statuses) {
      const opt = document.createElement("option");
      opt.value = s;
      opt.textContent = s;
      els.statusFilter.appendChild(opt);
    }
    els.statusFilter.value = current;
  }

  function statusBadgeClass(status) {
    if (status === "Silindi" || status === "Tamamlandı") return "badge badge-done";
    if (status === "Başarısız") return "badge badge-danger";
    if (status === "Onay bekliyor" || status === "CAPTCHA/doğrulama bekleniyor" || status === "Kullanıcı incelemesi gerekiyor") {
      return "badge badge-warn";
    }
    if (status === "Silme sayfası bulundu" || status === "Kullanıcı girişi bekleniyor") {
      return "badge badge-info";
    }
    return "badge";
  }

  function renderStats() {
    const domains = new Set(state.accounts.filter((a) => a.url_valid).map((a) => a.domain));
    const found = state.accounts.filter((a) => a.delete_url || a.help_url).length;
    const deleted = state.accounts.filter((a) => a.status === "Silindi" || a.status === "Tamamlandı").length;

    els.statTotal.textContent = String(state.accounts.length);
    els.statDomains.textContent = String(domains.size);
    els.statFound.textContent = String(found);
    els.statDone.textContent = String(deleted);
    els.statVault.textContent = String(state.passwordsInMemoryCount);
  }

  function renderActiveSession() {
    els.playwrightNotice.classList.toggle("hidden", state.playwrightInstalled);

    if (!state.activeSession) {
      els.activeSessionPanel.classList.add("hidden");
      els.sessionPassword.textContent = "";
      return;
    }
    els.activeSessionPanel.classList.remove("hidden");
    els.sessionPlatform.textContent = state.activeSession.platform;
    els.sessionUsername.textContent = state.activeSession.username || "(yok)";

    const hasPass = Boolean(state.activeSession.has_password && state.activeSession.password);
    if (!hasPass) {
      els.sessionPassword.textContent = "(Bellekte parola yok - CSV'yi yeniden seçin)";
      els.togglePasswordBtn.disabled = true;
      els.copyPasswordBtn.disabled = true;
    } else {
      els.togglePasswordBtn.disabled = false;
      els.copyPasswordBtn.disabled = false;
      els.sessionPassword.textContent = state.passwordVisible
        ? state.activeSession.password
        : "••••••••••••";
      els.togglePasswordBtn.textContent = state.passwordVisible ? "Gizle" : "Göster";
    }

    els.sessionNote.textContent =
      state.activeSession.note || "Tarayıcı penceresi açık. Gerekirse elle kontrolü devralabilirsiniz.";
  }

  function getFilteredAccounts() {
    const query = (els.searchInput.value || "").trim().toLowerCase();
    const statusFilter = els.statusFilter.value;

    return state.accounts.filter((acc) => {
      if (statusFilter && acc.status !== statusFilter) return false;
      if (!query) return true;
      return (
        acc.domain.toLowerCase().includes(query) ||
        acc.site_name.toLowerCase().includes(query) ||
        acc.username.toLowerCase().includes(query) ||
        acc.status.toLowerCase().includes(query) ||
        (acc.action_note || "").toLowerCase().includes(query)
      );
    });
  }

  function createAccountRow(acc) {
    const row = document.createElement("div");
    row.className = "account-row";

    const col1 = document.createElement("div");
    const title = document.createElement("strong");
    title.textContent = acc.site_name;
    const userLine = document.createElement("div");
    userLine.className = "account-meta";
    userLine.textContent = `Kullanıcı: ${acc.username}`;
    const memLine = document.createElement("div");
    memLine.className = "account-meta";
    memLine.textContent = `Alan adı: ${acc.domain} · Parola bellekte: ${acc.has_password_in_memory ? "Var" : "Yok"}${acc.has_site_flow ? " · Özel akış" : ""}`;
    col1.append(title, userLine, memLine);

    const col2 = document.createElement("div");
    const badge = document.createElement("span");
    badge.className = statusBadgeClass(acc.status);
    badge.textContent = acc.status;
    const statusSelect = document.createElement("select");
    statusSelect.className = "select-input";
    statusSelect.style.marginTop = "6px";
    statusSelect.style.width = "100%";
    statusSelect.setAttribute("aria-label", `${acc.site_name} durumu`);
    for (const s of state.statuses) {
      const opt = document.createElement("option");
      opt.value = s;
      opt.textContent = s;
      if (s === acc.status) opt.selected = true;
      statusSelect.appendChild(opt);
    }
    statusSelect.addEventListener("change", async () => {
      try {
        const chosen = statusSelect.value;
        const note =
          chosen === "Silindi"
            ? "Hesap silindi olarak kayıt altına alındı."
            : "Durum kullanıcı tarafından güncellendi.";
        await apiPost(`/api/accounts/${acc.id}/status`, {
          status: chosen,
          note,
        });
        await loadState();
      } catch (err) {
        showAlert(err.message, "error");
      }
    });
    col2.append(badge, statusSelect);

    const col3 = document.createElement("div");
    const noteEl = document.createElement("div");
    noteEl.className = "account-meta";
    noteEl.textContent = acc.action_note || (acc.url_valid ? "İşlem bekliyor." : acc.url_error);
    col3.appendChild(noteEl);

    const links = document.createElement("div");
    links.className = "link-list";
    if (acc.delete_url) {
      const delLink = document.createElement("a");
      delLink.href = acc.delete_url;
      delLink.target = "_blank";
      delLink.rel = "noopener noreferrer";
      const isVerified = acc.delete_url_verified || acc.user_verified_url;
      delLink.textContent = isVerified ? "Silme Sayfası (Doğrulanmış)" : "Silme Bağlantısı (Öneri)";
      links.appendChild(delLink);

      if (!isVerified) {
        const verifyBtn = document.createElement("button");
        verifyBtn.type = "button";
        verifyBtn.className = "btn btn-secondary btn-sm";
        verifyBtn.textContent = "Bağlantıyı Doğrula";
        verifyBtn.addEventListener("click", async () => {
          try {
            await apiPost(`/api/accounts/${acc.id}/verify-url`, {});
            showAlert(`${acc.domain} için önerilen silme bağlantısı doğrulandı.`);
            await loadState();
          } catch (err) {
            showAlert(err.message, "error");
          }
        });
        links.appendChild(verifyBtn);
      }
    }
    if (acc.help_url) {
      const helpLink = document.createElement("a");
      helpLink.href = acc.help_url;
      helpLink.target = "_blank";
      helpLink.rel = "noopener noreferrer";
      helpLink.textContent = "Resmi Yardım";
      links.appendChild(helpLink);
    }
    if (links.childElementCount > 0) {
      col3.appendChild(links);
    }

    const col4 = document.createElement("div");
    col4.className = "account-actions";

    const startBtn = document.createElement("button");
    startBtn.type = "button";
    startBtn.className = "btn btn-primary btn-sm";
    startBtn.textContent = "Başlat";
    startBtn.disabled = !acc.url_valid || Boolean(state.activeSession && state.activeSession.account_id !== acc.id);
    startBtn.addEventListener("click", async () => {
      try {
        showAlert(`${acc.domain} (${acc.username}) için tarayıcı oturumu başlatılıyor...`);
        const res = await apiPost("/api/session/start", { account_id: acc.id });
        showAlert(res.note || "Oturum başlatıldı.");
        await loadState();
      } catch (err) {
        showAlert(err.message, "error");
        await loadState();
      }
    });

    const confirmBtn = document.createElement("button");
    confirmBtn.type = "button";
    confirmBtn.className = "btn btn-warning btn-sm";
    confirmBtn.textContent = "Son Onay";
    confirmBtn.disabled = !acc.url_valid;
    confirmBtn.addEventListener("click", () => openConfirmModal(acc));

    col4.append(startBtn, confirmBtn);
    row.append(col1, col2, col3, col4);
    return row;
  }

  function renderQueue() {
    const filtered = getFilteredAccounts();
    els.queueContainer.innerHTML = "";

    if (filtered.length === 0) {
      const empty = document.createElement("div");
      empty.className = "empty-state";
      empty.textContent =
        state.accounts.length === 0
          ? "Henüz hesap yüklenmedi. Yukarıdaki CSV Dosyası Seç düğmesiyle dışa aktarımınızı seçin."
          : "Arama veya durum filtresine uyan hesap bulunamadı.";
      els.queueContainer.appendChild(empty);
      return;
    }

    const fragment = document.createDocumentFragment();
    if (els.groupByDomainToggle.checked) {
      const groups = new Map();
      for (const acc of filtered) {
        const key = acc.url_valid ? acc.domain : "Geçersiz / Yerel URL (Otomatik Açılmaz)";
        if (!groups.has(key)) groups.set(key, []);
        groups.get(key).push(acc);
      }

      for (const [domain, items] of groups.entries()) {
        const card = document.createElement("div");
        card.className = "domain-group";

        const header = document.createElement("div");
        header.className = "domain-header";
        const nameSpan = document.createElement("span");
        nameSpan.textContent = domain;
        const countSpan = document.createElement("span");
        countSpan.className = "muted";
        countSpan.textContent = `${items.length} hesap`;
        header.append(nameSpan, countSpan);

        card.appendChild(header);
        for (const acc of items) {
          card.appendChild(createAccountRow(acc));
        }
        fragment.appendChild(card);
      }
    } else {
      const card = document.createElement("div");
      card.className = "domain-group";
      for (const acc of filtered) {
        card.appendChild(createAccountRow(acc));
      }
      fragment.appendChild(card);
    }

    els.queueContainer.appendChild(fragment);
  }

  function renderHistory() {
    els.historyBody.innerHTML = "";
    if (!state.history.length) {
      els.historyBody.innerHTML = '<tr><td colspan="4" class="muted">Henüz kayıt yok.</td></tr>';
      return;
    }
    const fragment = document.createDocumentFragment();
    for (const item of state.history) {
      const tr = document.createElement("tr");
      const tdTime = document.createElement("td");
      tdTime.textContent = item.timestamp;
      const tdPlatform = document.createElement("td");
      tdPlatform.textContent = item.platform;
      const tdStatus = document.createElement("td");
      tdStatus.textContent = item.status;
      const tdNote = document.createElement("td");
      tdNote.textContent = item.note;
      tr.append(tdTime, tdPlatform, tdStatus, tdNote);
      fragment.appendChild(tr);
    }
    els.historyBody.appendChild(fragment);
  }

  function renderAll() {
    renderStats();
    renderActiveSession();
    renderQueue();
    renderHistory();
  }

  function openConfirmModal(acc) {
    state.confirmAccountId = acc.id;
    els.confirmPlatform.textContent = acc.site_name;
    els.confirmDomain.textContent = acc.domain;
    els.confirmUsername.textContent = acc.username;
    els.confirmUrl.textContent = acc.delete_url || acc.url || "(Belirtilmedi)";
    els.confirmCheckbox.checked = false;
    els.submitConfirmBtn.disabled = true;
    els.confirmModal.classList.remove("hidden");
  }

  function closeConfirmModal() {
    state.confirmAccountId = null;
    els.confirmModal.classList.add("hidden");
  }

  async function copyText(text, label) {
    if (!text) return;
    try {
      await navigator.clipboard.writeText(text);
      showAlert(`${label} panoya kopyalandı.`);
    } catch (_err) {
      showAlert(`${label} kopyalanamadı; metni seçip Cmd+C ile kopyalayabilirsiniz.`, "warn");
    }
  }

  // Event listeners
  els.csvInput.addEventListener("change", async (e) => {
    const file = e.target.files && e.target.files[0];
    if (!file) return;
    try {
      showAlert("CSV yalnızca bellekte okunuyor...");
      const res = await fetch("/api/csv/upload", {
        method: "POST",
        headers: {
          "Content-Type": "text/csv; charset=utf-8",
          "X-Session-Token": SESSION_TOKEN,
        },
        body: file,
      });
      const data = await parseJsonSafe(res);
      if (!res.ok || !data.ok) {
        throw new Error(data.error || "CSV okunamadı.");
      }
      const s = data.summary;
      showAlert(
        `CSV yüklendi: ${s.imported_accounts} hesap (${s.unique_domains} alan adı), ${s.deletion_links_found} silme/yardım bağlantısı bulundu, ${s.invalid_url_count} geçersiz/yerel URL engellendi. Orijinal dosya değiştirilmedi.`
      );
      await loadState();
    } catch (err) {
      showAlert(err.message, "error");
    } finally {
      els.csvInput.value = "";
    }
  });

  els.cleanupBtn.addEventListener("click", async () => {
    try {
      const res = await apiPost("/api/cleanup", {});
      showAlert(res.message, "warn");
      await loadState();
    } catch (err) {
      showAlert(err.message, "error");
    }
  });

  els.copyUsernameBtn.addEventListener("click", () => {
    if (state.activeSession) copyText(state.activeSession.username, "Kullanıcı adı");
  });

  els.copyPasswordBtn.addEventListener("click", () => {
    if (state.activeSession && state.activeSession.password) {
      copyText(state.activeSession.password, "Parola");
    }
  });

  els.togglePasswordBtn.addEventListener("click", () => {
    state.passwordVisible = !state.passwordVisible;
    renderActiveSession();
  });

  els.fillCredsBtn.addEventListener("click", async () => {
    if (!state.activeSession) return;
    try {
      const res = await apiPost("/api/session/fill-credentials", {
        account_id: state.activeSession.account_id,
      });
      showAlert(res.note || "Kullanıcı bilgileri dolduruldu.");
      await loadState();
    } catch (err) {
      showAlert(err.message, "error");
    }
  });

  els.stopSessionBtn.addEventListener("click", async () => {
    try {
      const res = await apiPost("/api/session/stop", {});
      showAlert(res.message || "Oturum kapatıldı.");
      await loadState();
    } catch (err) {
      showAlert(err.message, "error");
    }
  });

  els.openDeletePageBtn.addEventListener("click", async () => {
    if (!state.activeSession) return;
    try {
      const res = await apiPost("/api/session/open-delete", {
        account_id: state.activeSession.account_id,
      });
      showAlert(res.note || "Silme sayfası açıldı.");
      await loadState();
    } catch (err) {
      showAlert(err.message, "error");
    }
  });

  els.openConfirmModalBtn.addEventListener("click", () => {
    if (!state.activeSession) return;
    const acc = state.accounts.find((a) => a.id === state.activeSession.account_id);
    if (acc) openConfirmModal(acc);
  });

  els.markDoneBtn.addEventListener("click", async () => {
    if (!state.activeSession) return;
    const accountId = state.activeSession.account_id;
    try {
      await apiPost(`/api/accounts/${accountId}/status`, {
        status: "Silindi",
        note: "Hesap silindi olarak kayıt altına alındı.",
      });
      await apiPost("/api/session/stop", {});
      showAlert("Hesap 'Silindi' olarak kayıt altına alındı ve oturum kapatıldı.");
      await loadState();
    } catch (err) {
      showAlert(err.message, "error");
      await loadState().catch(() => {});
    }
  });

  els.markFailedBtn.addEventListener("click", async () => {
    if (!state.activeSession) return;
    const accountId = state.activeSession.account_id;
    try {
      await apiPost(`/api/accounts/${accountId}/status`, {
        status: "Başarısız",
        note: "Hesap silme işlemi başarısız olarak işaretlendi.",
      });
      await apiPost("/api/session/stop", {});
      showAlert("Hesap 'Başarısız' olarak işaretlendi ve oturum kapatıldı.", "warn");
      await loadState();
    } catch (err) {
      showAlert(err.message, "error");
      await loadState().catch(() => {});
    }
  });

  els.confirmCheckbox.addEventListener("change", () => {
    els.submitConfirmBtn.disabled = !els.confirmCheckbox.checked;
  });

  els.cancelConfirmBtn.addEventListener("click", closeConfirmModal);

  els.submitConfirmBtn.addEventListener("click", async () => {
    if (!state.confirmAccountId || !els.confirmCheckbox.checked) return;
    try {
      await apiPost("/api/session/request-confirm", { account_id: state.confirmAccountId });
      const res = await apiPost("/api/session/confirm-delete", {
        account_id: state.confirmAccountId,
        explicit_confirm: true,
      });
      closeConfirmModal();
      showAlert(res.message || "Tekil onay kaydedildi.");
      await loadState();
    } catch (err) {
      showAlert(err.message, "error");
    }
  });

  els.searchInput.addEventListener("input", renderQueue);
  els.statusFilter.addEventListener("change", renderQueue);
  els.groupByDomainToggle.addEventListener("change", renderQueue);

  loadState().catch((err) => showAlert(err.message, "error"));
})();
