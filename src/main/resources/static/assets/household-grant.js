(function () {
  function syncForm(form) {
    var checkboxes = form.querySelectorAll('input[type="checkbox"]');
    var checked = 0;
    checkboxes.forEach(function (box) {
      if (box.checked) checked += 1;
    });

    form.querySelectorAll('[data-grant-group]').forEach(function (group) {
      var boxes = group.querySelectorAll('input[type="checkbox"]');
      var groupChecked = 0;
      boxes.forEach(function (b) {
        if (b.checked) groupChecked += 1;
      });
      var toggle = group.querySelector('[data-grant-group-toggle]');
      if (toggle) {
        var allSelected = boxes.length > 0 && groupChecked === boxes.length;
        toggle.textContent = allSelected ? '取消全选' : '全选本栏';
        toggle.setAttribute('data-all-selected', allSelected ? 'true' : 'false');
      }
    });

    var selectAllBtn = form.querySelector('[data-grant-select-all]');
    if (selectAllBtn) {
      var allBoxesChecked = checkboxes.length > 0 && checked === checkboxes.length;
      selectAllBtn.textContent = allBoxesChecked ? '已全部勾选（' + checked + '/' + checkboxes.length + '）' : '全选全部权限';
    }

    var submitBtn = form.querySelector('[data-grant-submit]');
    if (submitBtn) {
      var groups = form.querySelectorAll('[data-grant-group]');
      var ready = true;
      groups.forEach(function (g) {
        if (g.querySelectorAll('input[type="checkbox"]:checked').length === 0) {
          ready = false;
        }
      });
      submitBtn.textContent = ready ? '授予所选权限' : '请先在每栏至少勾选一项';
    }
  }

  document.querySelectorAll('[data-grant-form]').forEach(function (form) {
    var errorEl = form.querySelector('[data-grant-error]');

    function clearError() {
      if (errorEl) {
        errorEl.textContent = '';
        errorEl.hidden = true;
      }
    }

    form.addEventListener('change', function () {
      clearError();
      syncForm(form);
    });

    var selectAllBtn = form.querySelector('[data-grant-select-all]');
    if (selectAllBtn) {
      selectAllBtn.addEventListener('click', function () {
        form.querySelectorAll('input[type="checkbox"]').forEach(function (box) {
          box.checked = true;
        });
        clearError();
        syncForm(form);
      });
    }

    var clearAllBtn = form.querySelector('[data-grant-clear-all]');
    if (clearAllBtn) {
      clearAllBtn.addEventListener('click', function () {
        form.querySelectorAll('input[type="checkbox"]').forEach(function (box) {
          box.checked = false;
        });
        clearError();
        syncForm(form);
      });
    }

    form.querySelectorAll('[data-grant-group-toggle]').forEach(function (btn) {
      btn.addEventListener('click', function () {
        var group = btn.closest('[data-grant-group]');
        if (!group) return;
        var allSelected = btn.getAttribute('data-all-selected') === 'true';
        group.querySelectorAll('input[type="checkbox"]').forEach(function (box) {
          box.checked = !allSelected;
        });
        clearError();
        syncForm(form);
      });
    });

    form.addEventListener('submit', function (event) {
      var missing = [];
      form.querySelectorAll('[data-grant-group]').forEach(function (group) {
        if (group.querySelectorAll('input[type="checkbox"]:checked').length === 0) {
          var label = group.getAttribute('data-group-label') || '当前栏';
          missing.push(label);
        }
      });
      if (missing.length > 0) {
        event.preventDefault();
        if (errorEl) {
          errorEl.textContent = '请至少勾选一项：' + missing.join('、');
          errorEl.hidden = false;
        }
      }
    });

    syncForm(form);
  });

  var tabsNav = document.querySelector('[data-household-tabs]');
  if (tabsNav) {
    var slider = window.portalTabSlider && window.portalTabSlider(tabsNav);
    var tabLinks = Array.prototype.slice.call(tabsNav.querySelectorAll('[data-household-tab]'));
    var panels = Array.prototype.slice.call(document.querySelectorAll('[data-household-panel]'));
    var reduced = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;

    var activateTab = function (tabName, pushHistory) {
      var target = tabLinks.find(function (link) {
        return link.getAttribute('data-household-tab') === tabName;
      }) || tabLinks[0];
      if (!target) return;
      var activeName = target.getAttribute('data-household-tab');

      tabLinks.forEach(function (link) {
        if (link === target) link.setAttribute('aria-current', 'page');
        else link.removeAttribute('aria-current');
      });
      if (slider && typeof slider.select === 'function') slider.select(target);

      panels.forEach(function (panel) {
        var show = panel.getAttribute('data-household-panel') === activeName;
        panel.hidden = !show;
        if (show && !reduced) {
          panel.classList.remove('page-tab-swap-in');
          void panel.offsetWidth;
          panel.classList.add('page-tab-swap-in');
        }
      });

      if (pushHistory && window.history && window.history.pushState) {
        var nextUrl = new URL(target.href, window.location.href);
        if (nextUrl.href !== window.location.href) {
          window.history.pushState({ householdTab: activeName }, '', nextUrl);
        }
      }
    };

    tabsNav.addEventListener('click', function (event) {
      var link = event.target.closest('[data-household-tab]');
      if (!link || event.defaultPrevented || event.button || event.ctrlKey || event.metaKey ||
          event.shiftKey || event.altKey) {
        return;
      }
      event.preventDefault();
      if (link.getAttribute('aria-current') === 'page') return;
      activateTab(link.getAttribute('data-household-tab'), true);
    });

    window.addEventListener('popstate', function () {
      var tab = new URL(window.location.href).searchParams.get('tab') || 'profiles';
      activateTab(tab, false);
    });
  }
})();
