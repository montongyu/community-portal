(() => {
  const root = document.querySelector(".health-page");
  if (!root) return;

  function renderCharts(scope = root) {
    const bpEl = scope.querySelector("[data-bp-chart]");
    if (bpEl) drawBpChart(bpEl);
    const glEl = scope.querySelector("[data-glucose-chart]");
    if (glEl) drawGlucoseChart(glEl);
  }

  function parseSeries(el) {
    try {
      return JSON.parse(el.dataset.series || "[]");
    } catch {
      return [];
    }
  }

  function svgEl(tag, attrs = {}) {
    const node = document.createElementNS("http://www.w3.org/2000/svg", tag);
    Object.entries(attrs).forEach(([k, v]) => node.setAttribute(k, String(v)));
    return node;
  }

  function drawBpChart(container) {
    const series = parseSeries(container);
    container.innerHTML = "";
    if (!series.length) {
      const empty = document.createElement("p");
      empty.className = "secondary";
      empty.textContent = "记录血压后将在此展示变化趋势。";
      container.append(empty);
      return;
    }
    const w = 440, h = 190, padL = 38, padR = 14, padT = 16, padB = 28;
    const minY = 50, maxY = Math.max(180, ...series.map(p => (p.value1 || 120) + 10));
    const plotW = w - padL - padR, plotH = h - padT - padB;
    const yOf = val => padT + plotH * (1 - (val - minY) / (maxY - minY));
    const xOf = idx => series.length === 1 ? padL + plotW / 2 : padL + (plotW * idx) / (series.length - 1);

    const svg = svgEl("svg", { viewBox: `0 0 ${w} ${h}`, class: "health-svg" });
    const bandTop = yOf(140), bandBot = yOf(60);
    svg.append(svgEl("rect", {
      x: padL, y: bandTop, width: plotW, height: Math.max(2, bandBot - bandTop),
      fill: "rgba(34, 197, 94, 0.10)", rx: 4,
    }));
    [60, 90, 120, 140, 160].forEach(tick => {
      if (tick > maxY) return;
      const y = yOf(tick);
      svg.append(svgEl("line", { x1: padL, y1: y, x2: w - padR, y2: y, stroke: "currentColor", "stroke-opacity": 0.12, "stroke-dasharray": "3 3" }));
      const txt = svgEl("text", { x: padL - 6, y: y + 4, "text-anchor": "end", "font-size": 10, fill: "currentColor", opacity: 0.6 });
      txt.textContent = String(tick);
      svg.append(txt);
    });

    const sysPts = series.map((p, i) => `${xOf(i)},${yOf(p.value1)}`).join(" ");
    const diaPts = series.map((p, i) => `${xOf(i)},${yOf(p.value2)}`).join(" ");
    if (series.length > 1) {
      svg.append(svgEl("polyline", { fill: "none", stroke: "#18181b", "stroke-width": 2.2, points: sysPts }));
      svg.append(svgEl("polyline", { fill: "none", stroke: "#64748b", "stroke-width": 2, "stroke-dasharray": "4 3", points: diaPts }));
    }
    series.forEach((p, i) => {
      const cx = xOf(i);
      svg.append(svgEl("circle", { cx, cy: yOf(p.value1), r: 3.6, fill: "#18181b" }));
      svg.append(svgEl("circle", { cx, cy: yOf(p.value2), r: 3.2, fill: "#64748b" }));
      if (series.length <= 7 || i === 0 || i === series.length - 1 || i % 2 === 0) {
        const lbl = svgEl("text", { x: cx, y: h - 8, "text-anchor": "middle", "font-size": 10, fill: "currentColor", opacity: 0.62 });
        lbl.textContent = p.label || "";
        svg.append(lbl);
      }
    });
    container.append(svg);
  }

  function drawGlucoseChart(container) {
    const series = parseSeries(container);
    container.innerHTML = "";
    if (!series.length) {
      const empty = document.createElement("p");
      empty.className = "secondary";
      empty.textContent = "记录血糖后将在此展示变化趋势。";
      container.append(empty);
      return;
    }
    const w = 440, h = 190, padL = 38, padR = 14, padT = 16, padB = 28;
    const minY = 2, maxY = Math.max(13, ...series.map(p => (p.value1 || 6) + 1.5));
    const plotW = w - padL - padR, plotH = h - padT - padB;
    const yOf = val => padT + plotH * (1 - (val - minY) / (maxY - minY));
    const xOf = idx => series.length === 1 ? padL + plotW / 2 : padL + (plotW * idx) / (series.length - 1);

    const svg = svgEl("svg", { viewBox: `0 0 ${w} ${h}`, class: "health-svg" });
    const bandTop = yOf(7.8), bandBot = yOf(3.9);
    svg.append(svgEl("rect", {
      x: padL, y: bandTop, width: plotW, height: Math.max(2, bandBot - bandTop),
      fill: "rgba(34, 197, 94, 0.12)", rx: 4,
    }));
    [3.9, 6.1, 7.8, 11.1].forEach(tick => {
      if (tick > maxY) return;
      const y = yOf(tick);
      svg.append(svgEl("line", { x1: padL, y1: y, x2: w - padR, y2: y, stroke: "currentColor", "stroke-opacity": 0.12, "stroke-dasharray": "3 3" }));
      const txt = svgEl("text", { x: padL - 6, y: y + 4, "text-anchor": "end", "font-size": 10, fill: "currentColor", opacity: 0.6 });
      txt.textContent = tick.toFixed(1);
      svg.append(txt);
    });

    const pts = series.map((p, i) => `${xOf(i)},${yOf(p.value1)}`).join(" ");
    if (series.length > 1) {
      svg.append(svgEl("polyline", { fill: "none", stroke: "#0f766e", "stroke-width": 2.2, points: pts }));
    }
    series.forEach((p, i) => {
      const cx = xOf(i);
      svg.append(svgEl("circle", { cx, cy: yOf(p.value1), r: 3.8, fill: "#0f766e" }));
      if (series.length <= 7 || i === 0 || i === series.length - 1 || i % 2 === 0) {
        const lbl = svgEl("text", { x: cx, y: h - 8, "text-anchor": "middle", "font-size": 10, fill: "currentColor", opacity: 0.62 });
        lbl.textContent = p.label || "";
        svg.append(lbl);
      }
    });
    container.append(svg);
  }

  root.addEventListener("click", event => {
    const filterBtn = event.target.closest("[data-vital-filter]");
    if (filterBtn) {
      const kind = filterBtn.dataset.vitalFilter;
      root.querySelectorAll("[data-vital-filter]").forEach(b => {
        b.setAttribute("aria-pressed", String(b === filterBtn));
      });
      let visibleCount = 0;
      root.querySelectorAll("[data-vital-kind]").forEach(card => {
        const show = kind === "ALL" || card.dataset.vitalKind === kind;
        card.hidden = !show;
        if (show) visibleCount++;
      });
      const emptyHint = root.querySelector("[data-vital-empty]");
      if (emptyHint) emptyHint.hidden = visibleCount > 0;
      return;
    }

    const btn = event.target.closest("[data-speak-meds]");
    if (!btn) return;
    if (!("speechSynthesis" in window)) {
      window.portalFeedback?.show("当前浏览器不支持语音播报功能。", true);
      return;
    }
    const items = [...root.querySelectorAll("[data-med-speech]")].map(el => el.dataset.medSpeech);
    const text = items.length ? "今日用药提醒：" + items.join("；") : "今天暂无需要服用的药物计划。";
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text);
    utter.lang = "zh-CN";
    utter.rate = 0.92;
    window.speechSynthesis.speak(utter);
  });

  if (typeof MutationObserver === "function") {
    new MutationObserver(() => renderCharts(root)).observe(root, { childList: true, subtree: false });
  }
  renderCharts(root);
})();
