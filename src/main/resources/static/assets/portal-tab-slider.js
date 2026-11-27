window.portalTabSlider = function (nav) {
  let target = nav.querySelector('[aria-current="page"]');
  if (!target) return null;

  let marker = nav.querySelector(".square-tab-indicator");
  if (!marker) {
    marker = document.createElement("span");
    marker.className = "square-tab-indicator";
    marker.setAttribute("aria-hidden", "true");
    nav.prepend(marker);
  }

  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  const events = new AbortController();
  const options = {signal: events.signal};
  const move = () => {
    marker.style.width = target.offsetWidth + "px";
    marker.style.height = target.offsetHeight + "px";
    marker.style.transform = `translate(${target.offsetLeft}px,${target.offsetTop}px)`;
  };
  const reveal = (link, smooth) => {
    const left = link.offsetLeft;
    const right = left + link.offsetWidth;
    if (left < nav.scrollLeft || right > nav.scrollLeft + nav.clientWidth) {
      nav.scrollTo({left: left - (nav.clientWidth - link.offsetWidth) / 2,
        behavior: smooth && !reduced.matches ? "smooth" : "instant"});
    }
  };

  move();
  nav.classList.add("square-tabs-enhanced");
  reveal(target, false);
  const resize = window.ResizeObserver ? new ResizeObserver(move) : null;
  resize?.observe(nav);
  for (const link of nav.querySelectorAll("a")) resize?.observe(link);
  nav.addEventListener("focusin", event => {
    const link = event.target.closest("a[href]");
    if (link) reveal(link, false);
  }, options);

  let drag;
  let dragged = false;
  nav.addEventListener("pointerdown", event => {
    dragged = false;
    if (event.pointerType !== "mouse" || event.button !== 0 || nav.scrollWidth <= nav.clientWidth) return;
    drag = {id: event.pointerId, x: event.clientX, scroll: nav.scrollLeft};
  }, options);
  nav.addEventListener("pointermove", event => {
    if (!drag || drag.id !== event.pointerId || !event.buttons) return;
    const delta = event.clientX - drag.x;
    if (!dragged && Math.abs(delta) < 6) return;
    if (!dragged) {
      dragged = true;
      nav.setPointerCapture(event.pointerId);
      nav.classList.add("is-dragging");
    }
    nav.scrollLeft = drag.scroll - delta;
  }, options);
  const endDrag = () => {
    drag = undefined;
    nav.classList.remove("is-dragging");
  };
  for (const type of ["pointerup", "pointercancel", "lostpointercapture"]) {
    nav.addEventListener(type, endDrag, options);
  }
  nav.addEventListener("dragstart", event => {
    if (drag) event.preventDefault();
  }, options);
  nav.addEventListener("click", event => {
    if (!dragged || event.detail === 0) return;
    dragged = false;
    event.preventDefault();
    event.stopImmediatePropagation();
  }, {capture: true, signal: events.signal});

  return {
    select(link) {
      if (!link) return;
      target = link;
      move();
      reveal(link, true);
    },
    disconnect() {
      resize?.disconnect();
      events.abort();
    },
  };
};

document.addEventListener("DOMContentLoaded", () => {
  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  for (const nav of document.querySelectorAll("[data-page-tabs]")) {
    const slider = window.portalTabSlider(nav);
    if (!slider) continue;

    let pending;
    const current = nav.querySelector('[aria-current="page"]');
    const reset = () => {
      clearTimeout(pending);
      nav.querySelector("[data-tab-preview]")?.removeAttribute("data-tab-preview");
      slider.select(current);
    };
    nav.addEventListener("click", event => {
      const link = event.target.closest("a[href]");
      if (!link || event.defaultPrevented || event.button || event.ctrlKey || event.metaKey ||
          event.shiftKey || event.altKey || link.target || link.hasAttribute("download") ||
          link.origin !== location.origin || reduced.matches) return;
      reset();
      if (link.href === location.href) return;
      event.preventDefault();
      link.setAttribute("data-tab-preview", "");
      slider.select(link);
      pending = setTimeout(() => location.assign(link.href), 185);
    });
    addEventListener("pagehide", () => clearTimeout(pending));
    addEventListener("pageshow", event => {
      if (event.persisted) reset();
    });
  }
});
