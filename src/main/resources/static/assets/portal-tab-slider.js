window.portalTabSlider = function (nav) {
  const marker = nav.querySelector(".square-tab-indicator");
  let target = nav.querySelector('[aria-current="page"]');
  if (!marker || !target || !window.ResizeObserver) return null;

  const move = () => {
    marker.style.width = target.offsetWidth + "px";
    marker.style.height = target.offsetHeight + "px";
    marker.style.transform = `translate(${target.offsetLeft}px,${target.offsetTop}px)`;
  };
  move();
  nav.classList.add("square-tabs-enhanced");
  const resize = new ResizeObserver(move);
  resize.observe(nav);
  return {
    select(link) {
      if (link) { target = link; move(); }
    },
    disconnect: () => resize.disconnect(),
  };
};
