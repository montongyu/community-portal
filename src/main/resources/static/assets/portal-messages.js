(() => {
  const link = document.querySelector('[data-unread-url]');
  if (!link) return;
  const dot = link.querySelector('.portal-unread-dot');
  const detail = document.querySelector('[data-message-opened]');
  let marking = false;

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

  async function markOpened() {
    if (!detail || detail.hidden || marking || document.hidden || document.prerendering) return;
    marking = true;
    try {
      const body = new URLSearchParams(new FormData(detail));
      body.set('opened', 'true');
      const response = await fetch(detail.action, {method: 'POST', body, keepalive: true});
      if (!response.ok || response.redirected) return;
      const {readAt} = await response.json();
      const time = document.querySelector('[data-message-read-time]');
      time.textContent = readAt;
      time.hidden = false;
      document.querySelector('[data-message-read-label]').hidden = false;
      const status = document.querySelector('[data-message-read-status]');
      if (status) {
        status.textContent = '已读';
        status.dataset.tone = 'read';
      }
      detail.hidden = true;
      refresh();
    } catch {
      // Leave the manual action available if the request cannot finish.
    } finally {
      marking = false;
    }
  }

  refresh();
  requestAnimationFrame(markOpened);
  window.addEventListener('pageshow', markOpened);
  document.addEventListener('visibilitychange', markOpened);
  document.addEventListener('prerenderingchange', markOpened);
  document.addEventListener('visibilitychange', refresh);
  window.addEventListener('pageshow', refresh);
  window.setInterval(refresh, 20000);
})();
