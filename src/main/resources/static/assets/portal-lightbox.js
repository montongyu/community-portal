(() => {
  let dialog;
  let imgEl;
  let counterEl;
  let prevBtn;
  let nextBtn;
  let urls = [];
  let index = 0;

  function render() {
    if (!dialog || !urls.length) return;
    imgEl.src = urls[index];
    counterEl.textContent = `${index + 1} / ${urls.length}`;
    const single = urls.length <= 1;
    counterEl.hidden = single;
    prevBtn.hidden = single;
    nextBtn.hidden = single;
  }

  function step(delta) {
    if (urls.length <= 1) return;
    index = (index + delta + urls.length) % urls.length;
    render();
  }

  function ensureDialog() {
    if (dialog) return dialog;
    dialog = document.createElement("dialog");
    dialog.className = "square-lightbox";
    dialog.setAttribute("aria-label", "图片大图预览");
    dialog.innerHTML = `
      <div class="square-lightbox-bar">
        <span class="square-lightbox-counter"></span>
        <button type="button" class="square-lightbox-close" aria-label="关闭大图">×</button>
      </div>
      <div class="square-lightbox-stage">
        <button type="button" class="square-lightbox-nav prev" aria-label="上一张">‹</button>
        <img class="square-lightbox-img" alt="大图预览">
        <button type="button" class="square-lightbox-nav next" aria-label="下一张">›</button>
      </div>
    `;
    imgEl = dialog.querySelector(".square-lightbox-img");
    counterEl = dialog.querySelector(".square-lightbox-counter");
    prevBtn = dialog.querySelector(".square-lightbox-nav.prev");
    nextBtn = dialog.querySelector(".square-lightbox-nav.next");
    const closeBtn = dialog.querySelector(".square-lightbox-close");

    closeBtn.addEventListener("click", () => dialog.close());
    prevBtn.addEventListener("click", (e) => { e.stopPropagation(); step(-1); });
    nextBtn.addEventListener("click", (e) => { e.stopPropagation(); step(1); });
    imgEl.addEventListener("click", (e) => e.stopPropagation());
    dialog.addEventListener("click", (e) => {
      if (e.target === dialog || e.target.classList.contains("square-lightbox-stage")) {
        dialog.close();
      }
    });
    dialog.addEventListener("keydown", (e) => {
      if (e.key === "ArrowLeft") {
        e.preventDefault();
        step(-1);
      } else if (e.key === "ArrowRight") {
        e.preventDefault();
        step(1);
      }
    });
    let touchX = null;
    dialog.addEventListener("touchstart", (e) => {
      if (e.touches.length === 1) touchX = e.touches[0].clientX;
    }, { passive: true });
    dialog.addEventListener("touchend", (e) => {
      if (touchX === null || !e.changedTouches.length) return;
      const dx = e.changedTouches[0].clientX - touchX;
      touchX = null;
      if (Math.abs(dx) > 45) step(dx > 0 ? -1 : 1);
    });
    document.body.appendChild(dialog);
    return dialog;
  }

  document.addEventListener("click", (e) => {
    const link = e.target?.closest?.("[data-lightbox-gallery] a.square-photo-item");
    if (!link) return;
    if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
    const gallery = link.closest("[data-lightbox-gallery]");
    const items = [...gallery.querySelectorAll("a.square-photo-item")];
    if (!items.length) return;
    e.preventDefault();
    urls = items.map((a) => a.getAttribute("href") || a.querySelector("img")?.src || "").filter(Boolean);
    index = Math.max(0, items.indexOf(link));
    if (!urls.length) return;
    ensureDialog();
    render();
    if (typeof dialog.showModal === "function" && !dialog.open) {
      dialog.showModal();
    }
  });
})();
