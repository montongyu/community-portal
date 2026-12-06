(() => {
  const root = document.documentElement;
  const accountId = root.dataset.appearanceAccount;
  if (!accountId) return;

  const DUE_URL = "/resident/health/due-reminders";
  let lastData = null;
  let popupEl = null;
  let activePlanId = null;
  let previewMode = false;
  let lastChimeKey = "";

  function snoozeStorageKey(today) {
    return `portal-med-snooze-${accountId}-${today}`;
  }

  function readSnoozes(today) {
    try {
      const raw = localStorage.getItem(snoozeStorageKey(today));
      return raw ? JSON.parse(raw) : {};
    } catch {
      return {};
    }
  }

  function writeSnooze(today, planId, untilEpochMs) {
    try {
      const map = readSnoozes(today);
      map[String(planId)] = untilEpochMs;
      localStorage.setItem(snoozeStorageKey(today), JSON.stringify(map));
    } catch {
      // Ignore storage errors in private browsing mode.
    }
  }

  function currentHhMm() {
    const now = new Date();
    return String(now.getHours()).padStart(2, "0") + ":" + String(now.getMinutes()).padStart(2, "0");
  }

  function localToday() {
    const now = new Date();
    const y = now.getFullYear();
    const m = String(now.getMonth() + 1).padStart(2, "0");
    const d = String(now.getDate()).padStart(2, "0");
    return `${y}-${m}-${d}`;
  }

  function playChime() {
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    if (!AudioCtx) return;
    try {
      const ctx = new AudioCtx();
      const notes = [587.33, 880.0];
      notes.forEach((freq, i) => {
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = "sine";
        osc.frequency.value = freq;
        const start = ctx.currentTime + i * 0.18;
        gain.gain.setValueAtTime(0.001, start);
        gain.gain.exponentialRampToValueAtTime(0.14, start + 0.03);
        gain.gain.exponentialRampToValueAtTime(0.001, start + 0.35);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start(start);
        osc.stop(start + 0.36);
      });
    } catch {
      // Autoplay blocked before user gesture; visual popup still appears.
    }
  }

  function speakDose(dose) {
    if (!("speechSynthesis" in window)) {
      window.portalFeedback?.show("当前浏览器不支持语音播报。", true);
      return;
    }
    const text = `服药时间到了，${dose.periodLabel || ""}${dose.remindTime || ""}，请${dose.mealTimingLabel || ""}服用${dose.medicineName}${dose.dosage || ""}。${dose.note || ""}`;
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text);
    utter.lang = "zh-CN";
    utter.rate = 0.92;
    window.speechSynthesis.speak(utter);
  }

  function fireDesktopNotification(dose) {
    if (!("Notification" in window) || Notification.permission !== "granted") return;
    try {
      const n = new Notification(`该吃药了：${dose.medicineName}`, {
        body: `${dose.remindTime} · ${dose.mealTimingLabel} · ${dose.dosage}`,
        tag: `portal-med-${dose.planId}`,
      });
      n.onclick = () => {
        window.focus();
        n.close();
      };
    } catch {
      // Notification constructor unsupported in current context.
    }
  }

  function removePopup() {
    if (popupEl) {
      popupEl.remove();
      popupEl = null;
    }
    activePlanId = null;
    previewMode = false;
  }

  function csrfToken() {
    return document.querySelector('input[name="_csrf"]')?.value || "";
  }

  async function markTakenFromPopup(dose, isPreview) {
    if (isPreview) {
      removePopup();
      window.portalFeedback?.show("测试提醒完成：真实到点后点击即可一键打卡。", false);
      return;
    }
    const confirmBtn = popupEl?.querySelector("[data-popup-taken]");
    if (confirmBtn) confirmBtn.disabled = true;
    try {
      const body = new URLSearchParams();
      body.set("taken", "true");
      const token = csrfToken();
      if (token) body.set("_csrf", token);
      const res = await fetch(`/resident/health/medications/${dose.planId}/dose-json`, {
        method: "POST",
        body,
      });
      if (!res.ok || res.redirected) throw new Error("标记失败");
      const result = await res.json();
      removePopup();
      if (lastData?.items) {
        lastData.items = lastData.items.map(it => it.planId === dose.planId ? { ...it, taken: true } : it);
      }
      window.portalFeedback?.show(result.message || "已标记今日服药完成。", false);
      if (location.pathname.startsWith("/resident/health")) {
        location.reload();
      } else {
        evaluateDueDoses();
      }
    } catch {
      if (confirmBtn) confirmBtn.disabled = false;
      window.portalFeedback?.show("服药标记失败，请检查网络或前往「健康与用药」确认。", true);
    }
  }

  function renderPopup(dose, remainingCount, { isPreview = false } = {}) {
    if (popupEl && activePlanId === dose.planId && previewMode === isPreview) return;
    removePopup();
    activePlanId = dose.planId;
    previewMode = isPreview;

    const aside = document.createElement("aside");
    aside.className = "health-reminder-popup panel";
    aside.setAttribute("role", "alertdialog");
    aside.setAttribute("aria-live", "assertive");
    aside.setAttribute("aria-label", "服药提醒弹窗");

    const head = document.createElement("div");
    head.className = "health-reminder-head";
    const badge = document.createElement("span");
    badge.className = "health-reminder-badge";
    badge.textContent = isPreview ? `提醒预览 · ${dose.remindTime}` : `该吃药了 · ${dose.remindTime}`;
    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "quiet health-reminder-close";
    closeBtn.textContent = "稍后";
    closeBtn.setAttribute("aria-label", "10 分钟后再提醒");
    head.append(badge, closeBtn);

    const title = document.createElement("strong");
    title.className = "health-reminder-title";
    title.textContent = `${dose.medicineName} · ${dose.dosage}`;

    const meta = document.createElement("p");
    meta.className = "secondary health-reminder-meta";
    meta.textContent = [dose.periodLabel, dose.mealTimingLabel, dose.note, remainingCount > 1 ? `另有 ${remainingCount - 1} 项待服` : ""]
      .filter(Boolean)
      .join(" · ");

    const actions = document.createElement("div");
    actions.className = "health-reminder-actions";

    const takenBtn = document.createElement("button");
    takenBtn.type = "button";
    takenBtn.className = "health-confirm-btn";
    takenBtn.setAttribute("data-popup-taken", "");
    takenBtn.textContent = "我已服药";

    const snoozeBtn = document.createElement("button");
    snoozeBtn.type = "button";
    snoozeBtn.className = "quiet";
    snoozeBtn.textContent = "10 分钟后再提醒";

    const speakBtn = document.createElement("button");
    speakBtn.type = "button";
    speakBtn.className = "quiet";
    speakBtn.textContent = "语音播报";

    actions.append(takenBtn, snoozeBtn, speakBtn);
    aside.append(head, title, meta, actions);
    document.body.append(aside);
    popupEl = aside;

    const today = lastData?.today || localToday();
    const snoozeHandler = () => {
      if (!isPreview) {
        writeSnooze(today, dose.planId, Date.now() + 10 * 60 * 1000);
      }
      removePopup();
      if (!isPreview) evaluateDueDoses();
    };
    closeBtn.addEventListener("click", snoozeHandler);
    snoozeBtn.addEventListener("click", snoozeHandler);
    speakBtn.addEventListener("click", () => speakDose(dose));
    takenBtn.addEventListener("click", () => { void markTakenFromPopup(dose, isPreview); });

    const chimeKey = `${today}:${dose.planId}:${isPreview ? Date.now() : "due"}`;
    if (lastChimeKey !== chimeKey) {
      lastChimeKey = chimeKey;
      playChime();
      fireDesktopNotification(dose);
    }
  }

  function evaluateDueDoses() {
    if (!lastData || !Array.isArray(lastData.items) || previewMode) return;
    const today = lastData.today || localToday();
    const nowHm = currentHhMm();
    const snoozes = readSnoozes(today);
    const nowMs = Date.now();
    const dueList = lastData.items.filter(item => {
      if (item.taken) return false;
      if (!item.remindTime || item.remindTime > nowHm) return false;
      const until = Number(snoozes[String(item.planId)] || 0);
      return until <= nowMs;
    });

    if (dueList.length === 0) {
      if (popupEl && !previewMode) removePopup();
      return;
    }
    dueList.sort((a, b) => String(a.remindTime).localeCompare(String(b.remindTime)));
    renderPopup(dueList[0], dueList.length, { isPreview: false });
  }

  async function refreshDueReminders() {
    if (document.hidden) return;
    try {
      const response = await fetch(DUE_URL, { cache: "no-store" });
      if (!response.ok || response.redirected) return;
      const data = await response.json();
      if (!data || !Array.isArray(data.items)) return;
      lastData = data;
      evaluateDueDoses();
    } catch {
      // Keep running quietly during transient offline state.
    }
  }

  function syncDesktopNotifyButton() {
    const btn = document.querySelector("[data-enable-browser-notify]");
    if (!btn) return;
    const supported = "Notification" in window && window.isSecureContext;
    if (!supported) {
      btn.hidden = true;
      return;
    }
    btn.hidden = false;
    if (Notification.permission === "granted") {
      btn.textContent = "已开启浏览器桌面通知";
      btn.disabled = true;
    } else if (Notification.permission === "denied") {
      btn.textContent = "浏览器通知已被屏蔽";
      btn.disabled = true;
    } else {
      btn.textContent = "开启浏览器桌面通知";
      btn.disabled = false;
    }
  }

  async function requestDesktopPermission() {
    if (!("Notification" in window)) return;
    if (!window.isSecureContext) {
      window.portalFeedback?.show("当前 HTTP 地址不支持系统桌面通知，已为您启用网页内弹窗与提示音提醒。", false);
      return;
    }
    const perm = await Notification.requestPermission();
    syncDesktopNotifyButton();
    if (perm === "granted") {
      window.portalFeedback?.show("已开启浏览器桌面通知，到点后会同步弹出桌面提示。", false);
    }
  }

  function testPreview() {
    const firstPending = lastData?.items?.find(i => !i.taken) || lastData?.items?.[0] || {
      planId: 0,
      medicineName: "苯磺酸氨氯地平片",
      dosage: "1片（5mg）",
      mealTimingLabel: "餐后服用",
      periodLabel: "早间",
      remindTime: currentHhMm(),
      note: "测试提醒预览，请温水送服",
      taken: false,
    };
    renderPopup({ ...firstPending, remindTime: currentHhMm() }, 1, { isPreview: true });
  }

  window.portalHealthReminder = { testPreview, requestDesktopPermission };

  document.addEventListener("DOMContentLoaded", () => {
    syncDesktopNotifyButton();
    void refreshDueReminders();
  });
  document.addEventListener("click", event => {
    if (event.target.closest("[data-test-med-reminder]")) {
      testPreview();
    } else if (event.target.closest("[data-enable-browser-notify]")) {
      void requestDesktopPermission();
    }
  });
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) void refreshDueReminders();
  });
  window.addEventListener("pageshow", () => {
    syncDesktopNotifyButton();
    void refreshDueReminders();
  });
  window.setInterval(() => {
    void refreshDueReminders();
  }, 20000);
  window.setInterval(evaluateDueDoses, 5000);
})();
