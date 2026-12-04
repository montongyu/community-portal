// 照护申请改由弹窗填写：办理进度内的“前往填写申请”拦截跳转后直接打开表单。
(function () {
  'use strict';

  function open(target, source) {
    var dialog = document.getElementById('pet-apply-dialog');
    if (!dialog) {
      return false;
    }
    if (dialog.open) {
      return true;
    }
    if (typeof dialog.showModal !== 'function') {
      return false;
    }
    if (window.portalDialog && typeof window.portalDialog.open === 'function') {
      window.portalDialog.open(dialog, source || target);
    } else {
      dialog.showModal();
    }
    return true;
  }

  document.addEventListener(
    'click',
    function (event) {
      var link = event.target.closest ? event.target.closest('a[href*="#pet-apply"]') : null;
      if (!link || link.closest('#pet-apply-dialog')) {
        return;
      }
      if (!open(link, link)) {
        return;
      }
      event.preventDefault();
    },
    true
  );
})();
