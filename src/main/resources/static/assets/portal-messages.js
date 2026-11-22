(() => {
  const link = document.querySelector('[data-unread-url]');
  if (!link) return;
  const dot = link.querySelector('.portal-unread-dot');

  async function refresh() {
    if (document.hidden) return;
    try {
      const response = await fetch(link.dataset.unreadUrl, { cache: 'no-store' });
      if (!response.ok || response.redirected) return;
      const { count } = await response.json();
      dot.hidden = count === 0;
      link.setAttribute('aria-label', count ? '消息，有未读消息' : '消息');
    } catch {
      // Keep the last known state while the connection is unavailable.
    }
  }

  refresh();
  document.addEventListener('visibilitychange', refresh);
  window.addEventListener('pageshow', refresh);
  window.setInterval(refresh, 20000);
})();
