(() => {
  const root = document.documentElement;
  const systemDark = matchMedia("(prefers-color-scheme: dark)");
  const serverTheme = {
    mode: root.dataset.appearanceMode,
    hue: root.hasAttribute("data-appearance-hue") ? Number(root.dataset.appearanceHue) : null,
  };
  let saved = serverTheme;
  let desired = serverTheme;
  let preview = serverTheme;
  let saving = false;

  function apply(theme) {
    preview = theme;
    root.dataset.colorMode = theme.mode === "DARK" || (theme.mode === "SYSTEM" && systemDark.matches)
      ? "dark" : "light";
    root.toggleAttribute("data-custom-hue", theme.hue !== null);
    root.style.setProperty("--theme-hue", theme.hue ?? 220);
  }

  const accountKey = root.dataset.appearanceAccount || "guest";
  const BG_IMG_KEY = `portal-bg-image-${accountKey}`;
  const BG_OPACITY_KEY = `portal-bg-opacity-${accountKey}`;
  const FONT_KEY = `portal-font-style-${accountKey}`;
  const ELDER_KEY = `portal-elder-mode-${accountKey}`;
  const FONT_PRESETS = {
    sans: {
      label: "默认无衬线",
      family: '"Inter", -apple-system, BlinkMacSystemFont, "PingFang SC", "Hiragino Sans GB", "Microsoft YaHei", "Noto Sans CJK SC", sans-serif',
    },
    mono: {
      label: "代码等宽",
      family: "'Cascadia Code', Consolas, 'Courier New', \"Microsoft YaHei\", monospace",
    },
    tech: {
      label: "极客等宽",
      family: "'JetBrains Mono', 'Fira Code', 'Cascadia Mono', 'SFMono-Regular', Consolas, \"PingFang SC\", monospace",
    },
    serif: {
      label: "优雅衬线",
      family: 'Georgia, "Times New Roman", "Songti SC", "SimSun", "Noto Serif CJK SC", serif',
    },
    kai: {
      label: "书卷楷体",
      family: '"Kaiti SC", "STKaiti", "KaiTi", Georgia, serif',
    },
    round: {
      label: "柔和圆体",
      family: '"PingFang SC", "Hiragino Maru Gothic ProN", "YouYuan", "Microsoft YaHei UI", ui-rounded, sans-serif',
    },
  };

  function readLocal(key) {
    try { return localStorage.getItem(key); } catch { return null; }
  }
  function writeLocal(key, val) {
    try {
      if (val === null) localStorage.removeItem(key);
      else localStorage.setItem(key, val);
      return true;
    } catch { return false; }
  }
  function applyFont(key) {
    const preset = FONT_PRESETS[key] || FONT_PRESETS.sans;
    const activeKey = FONT_PRESETS[key] ? key : "sans";
    root.dataset.fontStyle = activeKey;
    root.style.setProperty("--portal-font-family", preset.family);
    return { key: activeKey, label: preset.label };
  }
  function applyBackground(dataUrl, opacityPct) {
    const pct = Math.min(100, Math.max(5, Number(opacityPct) || 60));
    root.toggleAttribute("data-custom-bg", Boolean(dataUrl));
    root.style.setProperty("--portal-bg-image", dataUrl ? `url("${dataUrl}")` : "none");
    root.style.setProperty("--portal-bg-opacity", String(pct / 100));
  }

  function applyElderMode(enabled) {
    if (enabled) root.dataset.elderMode = "true";
    else delete root.dataset.elderMode;
  }

  apply(serverTheme);
  applyFont(readLocal(FONT_KEY) || "sans");
  applyElderMode(readLocal(ELDER_KEY) === "true");
  applyBackground(readLocal(BG_IMG_KEY), readLocal(BG_OPACITY_KEY) ?? 60);
  systemDark.addEventListener("change", () => apply(preview));

  document.addEventListener("DOMContentLoaded", () => {
    const form = document.querySelector("#appearance-form");
    const controls = [...form.querySelectorAll("[data-appearance-toggle]")].map(button => ({
      button,
      panel: document.getElementById(button.getAttribute("aria-controls")),
    }));
    const slider = document.querySelector("#theme-hue");
    const value = document.querySelector("#theme-value");
    const huePresets = [...form.querySelectorAll("[data-hue-preset]")];
    let opened;

    function syncControls() {
      form.elements.mode.value = preview.mode;
      form.querySelectorAll("[data-mode-icon]").forEach(icon => {
        icon.hidden = icon.dataset.modeIcon !== preview.mode;
      });
      slider.value = preview.hue ?? 220;
      value.textContent = preview.hue === null ? "默认" : `${preview.hue}°`;
      slider.setAttribute("aria-valuetext", preview.hue === null ? "默认色" : `${preview.hue} 度`);
      huePresets.forEach(chip => {
        const raw = chip.dataset.huePreset ?? "";
        const target = raw === "" ? null : Number(raw);
        chip.setAttribute("aria-pressed", String(preview.hue === target));
      });
    }

    function closePanel(restoreFocus = false) {
      if (!opened) return;
      opened.panel.hidden = true;
      opened.button.setAttribute("aria-expanded", "false");
      if (restoreFocus) opened.button.focus();
      opened = undefined;
    }

    function setStatus(message) {
      form.querySelectorAll("[data-appearance-status]").forEach(status => {
        status.textContent = message;
      });
    }

    async function save(theme) {
      desired = theme;
      if (saving) return;
      saving = true;
      setStatus("正在保存…");
      try {
        while (desired !== saved) {
          const next = desired;
          const body = new URLSearchParams(new FormData(form));
          body.set("mode", next.mode);
          if (next.hue !== null) body.set("hue", next.hue);
          else body.delete("hue");
          const response = await fetch(form.action, { method: "POST", body, keepalive: true, redirect: "error" });
          if (response.status !== 204) throw new Error("Appearance preference was not saved");
          saved = next;
        }
        setStatus("已保存");
      } catch {
        desired = saved;
        apply(saved);
        syncControls();
        setStatus("保存失败，已还原。请重试。");
      } finally {
        saving = false;
      }
    }

    syncControls();
    controls.forEach(control => {
      control.button.addEventListener("click", () => {
        const wasOpen = opened === control;
        closePanel(wasOpen);
        if (wasOpen) return;
        opened = control;
        control.panel.hidden = false;
        control.button.setAttribute("aria-expanded", "true");
        control.panel.querySelector("input:checked, input[type=range]").focus();
      });
      control.panel.querySelector("[data-close-appearance]").addEventListener("click", () => closePanel(true));
    });
    document.addEventListener("keydown", (event) => {
      if (opened && event.key === "Escape") {
        event.preventDefault();
        closePanel(true);
      }
    });
    document.addEventListener("click", (event) => {
      if (opened && !form.contains(event.target)) {
        closePanel(document.activeElement === document.body || opened.panel.contains(document.activeElement));
      }
    });
    form.addEventListener("submit", (event) => event.preventDefault());
    form.addEventListener("change", (event) => {
      if (event.target.name !== "mode") return;
      apply({ ...preview, mode: event.target.value });
      syncControls();
      void save(preview);
    });
    slider.addEventListener("input", () => {
      apply({ ...preview, hue: Number(slider.value) });
      syncControls();
    });
    slider.addEventListener("change", () => void save(preview));
    form.querySelector("[data-reset-appearance]").addEventListener("click", () => {
      apply({ ...preview, hue: null });
      syncControls();
      void save(preview);
    });
    huePresets.forEach(chip => {
      chip.addEventListener("click", () => {
        const raw = chip.dataset.huePreset ?? "";
        const hue = raw === "" ? null : Number(raw);
        apply({ ...preview, hue });
        syncControls();
        void save(preview);
      });
    });

    // Font style selector controls
    const fontButtons = [...document.querySelectorAll("[data-font-choice]")];
    const fontOutput = document.querySelector("#font-style-value");
    function syncFontControls(activeKey) {
      const info = applyFont(activeKey);
      if (fontOutput) fontOutput.textContent = info.label;
      fontButtons.forEach(btn => {
        const key = btn.dataset.fontChoice;
        btn.setAttribute("aria-pressed", String(key === info.key));
        if (FONT_PRESETS[key]) btn.style.fontFamily = FONT_PRESETS[key].family;
      });
    }
    if (fontButtons.length) {
      syncFontControls(readLocal(FONT_KEY) || "sans");
      fontButtons.forEach(btn => {
        btn.addEventListener("click", () => {
          const key = btn.dataset.fontChoice;
          writeLocal(FONT_KEY, key);
          syncFontControls(key);
        });
      });
    }

    function syncElderControls(enabled) {
      applyElderMode(enabled);
      const elderValue = document.querySelector("#elder-mode-value");
      if (elderValue) elderValue.textContent = enabled ? "大字清晰版" : "标准字号";
      document.querySelectorAll("[data-elder-toggle]").forEach(toggle => {
        toggle.setAttribute("aria-pressed", String(enabled));
        const labelOn = toggle.dataset.elderLabelOn || "已开启长辈大字模式（点击关闭）";
        const labelOff = toggle.dataset.elderLabelOff || "开启长辈大字模式（放大字体与按钮）";
        toggle.textContent = enabled ? labelOn : labelOff;
      });
    }
    syncElderControls(readLocal(ELDER_KEY) === "true");
    document.addEventListener("click", event => {
      const toggle = event.target?.closest?.("[data-elder-toggle]");
      if (!toggle) return;
      const next = readLocal(ELDER_KEY) !== "true";
      writeLocal(ELDER_KEY, String(next));
      syncElderControls(next);
    });

    // Custom background image & opacity controls
    const bgInput = document.querySelector("#bg-image-input");
    const bgReset = document.querySelector("[data-reset-bg]");
    const bgPreview = document.querySelector("#bg-preview");
    const bgPreviewImg = bgPreview?.querySelector("img");
    const bgOpacity = document.querySelector("#bg-opacity");
    const bgOpacityVal = document.querySelector("#bg-opacity-value");
    const bgStatus = document.querySelector("#bg-status");

    function syncBgControls() {
      const img = readLocal(BG_IMG_KEY);
      const pct = Math.min(100, Math.max(5, Number(readLocal(BG_OPACITY_KEY)) || 60));
      if (bgOpacity) bgOpacity.value = String(pct);
      if (bgOpacityVal) bgOpacityVal.textContent = `${pct}%`;
      if (bgReset) bgReset.hidden = !img;
      if (bgPreview && bgPreviewImg) {
        bgPreview.hidden = !img;
        if (img) bgPreviewImg.src = img;
        else bgPreviewImg.removeAttribute("src");
      }
    }

    function compressBackgroundFile(file) {
      return new Promise((resolve, reject) => {
        const url = URL.createObjectURL(file);
        const img = new Image();
        img.onload = () => {
          URL.revokeObjectURL(url);
          const maxEdge = 1920;
          let { width, height } = img;
          if (Math.max(width, height) > maxEdge) {
            const ratio = maxEdge / Math.max(width, height);
            width = Math.max(1, Math.round(width * ratio));
            height = Math.max(1, Math.round(height * ratio));
          }
          const canvas = document.createElement("canvas");
          canvas.width = width;
          canvas.height = height;
          const ctx = canvas.getContext("2d");
          ctx.drawImage(img, 0, 0, width, height);
          let dataUrl = canvas.toDataURL("image/jpeg", 0.82);
          if (dataUrl.length > 2_800_000) {
            dataUrl = canvas.toDataURL("image/jpeg", 0.65);
          }
          resolve(dataUrl);
        };
        img.onerror = () => {
          URL.revokeObjectURL(url);
          reject(new Error("无法读取图片"));
        };
        img.src = url;
      });
    }

    if (bgInput && bgOpacity) {
      syncBgControls();
      bgInput.addEventListener("change", async () => {
        const file = bgInput.files?.[0];
        if (!file) return;
        if (bgStatus) bgStatus.textContent = "正在处理图片…";
        try {
          const dataUrl = await compressBackgroundFile(file);
          if (!writeLocal(BG_IMG_KEY, dataUrl)) {
            if (bgStatus) bgStatus.textContent = "图片过大，无法保存到本地存储。";
            return;
          }
          const pct = Number(bgOpacity.value) || 25;
          applyBackground(dataUrl, pct);
          syncBgControls();
          if (bgStatus) bgStatus.textContent = "背景图已生效";
        } catch {
          if (bgStatus) bgStatus.textContent = "无法读取该图片，请换一张重试。";
        } finally {
          bgInput.value = "";
        }
      });
      bgOpacity.addEventListener("input", () => {
        const pct = Number(bgOpacity.value) || 25;
        if (bgOpacityVal) bgOpacityVal.textContent = `${pct}%`;
        applyBackground(readLocal(BG_IMG_KEY), pct);
      });
      bgOpacity.addEventListener("change", () => {
        const pct = Number(bgOpacity.value) || 25;
        writeLocal(BG_OPACITY_KEY, String(pct));
        if (bgStatus) bgStatus.textContent = `背景透明度已设为 ${pct}%`;
      });
      bgReset?.addEventListener("click", () => {
        writeLocal(BG_IMG_KEY, null);
        applyBackground(null, Number(bgOpacity.value) || 25);
        syncBgControls();
        if (bgStatus) bgStatus.textContent = "已恢复默认背景";
      });
    }

    const profileEditorManaged = Boolean(document.querySelector("[data-profile-tabs]"));
    const avatarForm = profileEditorManaged ? null : document.querySelector("[data-avatar-form]");
    if (avatarForm) {
      const updateAvatarPreview = () => {
        const choice = avatarForm.querySelector("input:checked")?.nextElementSibling;
        const preview = document.querySelector(".profile-avatar .account-avatar");
        const nextAvatar = choice?.querySelector(".account-avatar");
        if (preview && nextAvatar) {
          preview.replaceWith(nextAvatar.cloneNode(true));
        }
      };
      avatarForm.addEventListener("change", updateAvatarPreview);
      avatarForm.querySelector("[data-reset-avatar]")?.addEventListener("click", () => {
        const initialInput = avatarForm.querySelector('input[value="initial"]');
        if (initialInput) {
          initialInput.checked = true;
          updateAvatarPreview();
        }
      });
    }
    const upload = profileEditorManaged ? null : document.querySelector("[data-avatar-upload]");
    if (upload) {
      const input = upload.elements?.image;
      const preview = upload.querySelector(".upload-preview");
      const image = preview?.querySelector("img");
      let previewUrl;
      if (input && preview && image) {
        input.addEventListener("change", () => {
          if (previewUrl) URL.revokeObjectURL(previewUrl);
          preview.hidden = !input.files.length;
          if (input.files.length) {
            previewUrl = URL.createObjectURL(input.files[0]);
            image.src = previewUrl;
          } else {
            image.removeAttribute("src");
          }
        });
      }
    }

    // A browser may restore the previous document and its old account settings from history.
    window.addEventListener("pageshow", (event) => {
      if (!event.persisted) return;
      const url = new URL(form.action);
      fetch(url, { cache: "no-store" })
        .then((response) => response.ok && !response.redirected ? response.json() : null)
        .then((account) => {
          if (!account || String(account.accountId) !== root.dataset.appearanceAccount) {
            location.reload();
            return;
          }
          if (account.displayName !== root.dataset.appearanceName ||
              document.querySelector(".account-link .account-avatar")?.dataset.avatar !== account.avatarId) {
            location.reload();
          } else if (!saving) {
            saved = desired = { mode: account.mode, hue: account.hue };
            apply(saved);
            syncControls();
          }
        })
        .catch(() => {});
    });
  });
})();
