// 状态胶囊按文字语义着色：待办琥珀、办理中主色、已通过绿、退回异常红，终态保持灰。
(function () {
  'use strict';

  var ALERT = ['退回', '拒绝', '未通过', '驳回', '异常', '超时', '逾期', '欠费', '低评分', '告警', '失败', '冲突'];
  var CLOSED = ['已完成', '已确认', '已结清', '已关闭', '已结束', '已归档', '已验收', '已终止', '已撤销', '已取消', '已作废', '已完成结算'];
  var PASSED = ['已通过', '已批准', '已启用', '已核对', '已认证', '正常', '已送达', '已成交', '已签收', '已选定', '已同意', '已发布', '已上架'];
  var ACTIVE = ['已认领', '已接单', '进行中', '处理中', '上门中', '已预约', '已排期', '已派单', '已出发', '照护中', '已到达', '已离开', '已登记', '已上门'];
  var PENDING = ['待', '等待', '未开始', '排队', '待办', '受理中'];

  function containsAny(text, words) {
    for (var i = 0; i < words.length; i += 1) {
      if (text.indexOf(words[i]) !== -1) {
        return true;
      }
    }
    return false;
  }

  function toneOf(text) {
    var value = (text || '').replace(/\s+/g, '');
    if (value === '') {
      return null;
    }
    if (containsAny(value, ALERT)) {
      return 'alert';
    }
    if (containsAny(value, CLOSED)) {
      return null;
    }
    if (containsAny(value, PASSED)) {
      return 'passed';
    }
    if (containsAny(value, ACTIVE)) {
      return 'active';
    }
    if (containsAny(value, PENDING)) {
      return 'pending';
    }
    return null;
  }

  function paint(node) {
    if (!node || node.nodeType !== 1 || !node.classList || !node.classList.contains('status')) {
      return;
    }
    var tone = toneOf(node.textContent);
    if (tone) {
      node.setAttribute('data-status-tone', tone);
    } else {
      node.removeAttribute('data-status-tone');
    }
  }

  function paintAll(root) {
    var list = (root || document).querySelectorAll('.status');
    for (var i = 0; i < list.length; i += 1) {
      paint(list[i]);
    }
  }

  paintAll(document);

  if (typeof MutationObserver === 'function') {
    var observer = new MutationObserver(function (records) {
      records.forEach(function (record) {
        if (record.type === 'childList') {
          record.addedNodes.forEach(function (node) {
            if (node.nodeType === 1) {
              paint(node);
              paintAll(node);
            }
          });
        } else {
          paint(record.target);
        }
      });
    });
    observer.observe(document.body, { childList: true, subtree: true, characterData: true });
  }
})();
