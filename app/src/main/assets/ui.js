/* 外出记录 - 界面交互 */
(function () {
  'use strict';
  const W = window.Worklog;
  const $ = (id) => document.getElementById(id);
  let currentDate = new Date();
  let currentMonth = new Date();

  function toast(msg) {
    const t = $('toast');
    t.textContent = msg;
    t.classList.add('show');
    clearTimeout(toast._t);
    toast._t = setTimeout(() => t.classList.remove('show'), 1800);
  }

  let confirmCb = null;
  function askConfirm(title, msg, cb) {
    $('confirm-title').textContent = title;
    $('confirm-msg').textContent = msg;
    confirmCb = cb;
    $('confirm').classList.add('show');
  }
  $('confirm-cancel').onclick = () => { $('confirm').classList.remove('show'); confirmCb = null; };
  $('confirm-ok').onclick = () => {
    $('confirm').classList.remove('show');
    if (confirmCb) { const f = confirmCb; confirmCb = null; f(); }
  };

  // ---------- 标签切换 ----------
  document.querySelectorAll('.tab').forEach(btn => {
    btn.onclick = () => {
      document.querySelectorAll('.tab').forEach(b => b.classList.remove('on'));
      document.querySelectorAll('.page').forEach(p => p.classList.remove('active'));
      btn.classList.add('on');
      $('page-' + btn.dataset.page).classList.add('active');
      if (btn.dataset.page === 'month') renderMonth();
      if (btn.dataset.page === 'settings') renderSettings();
    };
  });

  // ---------- 今日 ----------
  function renderToday() {
    const key = W.dateToKey(currentDate);
    $('today-date').value = key;
    const wrap = $('slots');
    wrap.innerHTML = '';

    ['morning', 'afternoon', 'evening'].forEach(period => {
      const rec = W.recordFor(key);
      const hasEvening = rec.slots.some(s => s.period === 'evening');
      if (period === 'evening' && !hasEvening) return;
      const slot = W.slotFor(key, period);
      const card = document.createElement('div');
      card.className = 'card' + (slot.isOut ? ' out' : '');
      card.innerHTML = `
        <div class="slot-head">
          <div class="slot-title"><span class="dot"></span>${W.PERIOD_LABEL[period]}</div>
          <div class="seg" data-role="place">
            <button data-v="0" class="${!slot.isOut ? 'on' : ''}">公司</button>
            <button data-v="1" class="${slot.isOut ? 'on' : ''}">外出</button>
          </div>
        </div>
        <div class="slot-detail" style="display:${slot.isOut ? 'block' : 'none'}">
          <div class="field" style="margin-top:0">
            <label>客户 / 地点</label>
            <input type="text" list="customer-options" data-role="customer" value="${attr(slot.customer)}" placeholder="输入客户名称">
            <datalist id="customer-options">${W.getData().customerHistory.map(c => `<option value="${attr(c)}"></option>`).join('')}</datalist>
          </div>
          <div class="row">
            <div class="field"><label>销售</label>
              <select data-role="sales">${W.getData().salesPeople.map(p => `<option value="${attr(p)}" ${p === slot.sales ? 'selected' : ''}>${esc(p)}</option>`).join('')}</select>
            </div>
            <div class="field"><label>类型</label>
              <div class="seg red" data-role="kind">
                <button data-v="售前" class="${slot.kind !== '售后' ? 'on' : ''}">售前</button>
                <button data-v="售后" class="${slot.kind === '售后' ? 'on' : ''}">售后</button>
              </div>
            </div>
          </div>
        </div>`;
      wrap.appendChild(card);

      card.querySelectorAll('[data-role="place"] button').forEach(b => {
        b.onclick = () => {
          const isOut = b.dataset.v === '1';
          W.updateSlot(key, period, { isOut: isOut });
          renderToday();
        };
      });
      const customerInput = card.querySelector('[data-role="customer"]');
      if (customerInput) {
        customerInput.oninput = (e) => W.updateSlot(key, period, { customer: e.target.value });
      }
      const salesSel = card.querySelector('[data-role="sales"]');
      if (salesSel) salesSel.onchange = (e) => W.updateSlot(key, period, { sales: e.target.value });
      card.querySelectorAll('[data-role="kind"] button').forEach(b => {
        b.onclick = () => {
          W.updateSlot(key, period, { kind: b.dataset.v });
          renderToday();
        };
      });
    });

    const hasEvening = W.recordFor(key).slots.some(s => s.period === 'evening');
    $('evening-switch').classList.toggle('on', hasEvening);
  }

  $('today-date').onchange = (e) => {
    if (!e.target.value) return;
    currentDate = W.keyToDate(e.target.value);
    renderToday();
  };
  $('evening-switch').onclick = () => {
    const key = W.dateToKey(currentDate);
    const has = W.recordFor(key).slots.some(s => s.period === 'evening');
    W.setEvening(key, !has);
    renderToday();
  };

  // ---------- 月历 ----------
  function renderMonth() {
    const y = currentMonth.getFullYear(), m = currentMonth.getMonth() + 1;
    $('month-picker').value = `${y}-${W.pad(m)}`;
    // 统计
    const st = W.monthStats(y, m);
    $('month-stats').innerHTML = `
      <div class="stat"><div class="stat-n">${st.outCount}</div><div class="stat-l">外出次数</div></div>
      <div class="stat"><div class="stat-n">${st.officeDays}</div><div class="stat-l">在公司天数</div></div>`;
    const list = $('month-list');
    let html = '';
    for (let d = 1; d <= W.daysInMonth(y, m); d++) {
      const key = W.dayKey(y, m, d);
      const rec = W.getData().days[key];
      const wd = W.weekdayOf(y, m, d);
      const isWeekend = (wd === 0 || wd === 6);
      let summary = '';
      let hasOut = false;
      if (rec && rec.slots.length) {
        summary = rec.slots.map(s => `${W.PERIOD_LABEL[s.period] || ''}：${W.display(s)}`).join('  ');
        hasOut = rec.slots.some(s => s.isOut);
      }
      html += `<div class="list-item ${hasOut ? 'out' : ''} ${isWeekend ? 'weekend' : ''}" data-key="${key}">
        <div class="grow"><div class="t">${key} <span class="wk">周${W.WEEK_NAMES[wd]}</span>${isWeekend ? '<span class="wkend-tag">周末</span>' : ''}</div><div class="s">${esc(summary)}</div></div>
      </div>`;
    }
    list.innerHTML = html || '<div class="empty">本月还没有记录</div>';
    list.querySelectorAll('[data-key]').forEach(el => {
      el.onclick = () => {
        currentDate = W.keyToDate(el.dataset.key);
        document.querySelectorAll('.tab').forEach(b => b.classList.remove('on'));
        document.querySelectorAll('.page').forEach(p => p.classList.remove('active'));
        document.querySelector('.tab[data-page="today"]').classList.add('on');
        $('page-today').classList.add('active');
        renderToday();
        window.scrollTo(0, 0);
      };
    });
  }

  $('month-picker').onchange = (e) => {
    if (!e.target.value) return;
    const [y, m] = e.target.value.split('-').map(Number);
    currentMonth = new Date(y, m - 1, 1);
    renderMonth();
  };
  $('btn-export').onclick = () => {
    const y = currentMonth.getFullYear(), m = currentMonth.getMonth() + 1;
    askConfirm('导出确认', `导出 ${y}年${m}月 的工作统计表？`, () => {
      W.exportXlsx(y, m);
      toast('已生成，请在分享菜单中保存');
    });
  };

  // ---------- 设置 ----------
  function renderSettings() {
    const d = W.getData();
    const rl = $('reminder-list');
    rl.innerHTML = d.reminders.length ? '' : '<div class="empty">暂无提醒</div>';
    d.reminders.forEach(r => {
      const item = document.createElement('div');
      item.className = 'list-item';
      item.innerHTML = `<div class="grow"><div class="t">🔔 ${W.pad(r.hour)}:${W.pad(r.minute)}</div><div class="s">每天提醒填写</div></div>
        <button class="icon-btn">删除</button>`;
      item.querySelector('button').onclick = () => { W.removeReminder(r.id); renderSettings(); };
      rl.appendChild(item);
    });
    $('monthly-switch').classList.toggle('on', d.monthlyReminderEnabled);

    const sl = $('sales-list');
    sl.innerHTML = d.salesPeople.map((p, i) =>
      `<span class="tag">${esc(p)}<span class="del-tag" data-i="${i}">×</span></span>`).join('');
    sl.querySelectorAll('.del-tag').forEach(el => {
      el.onclick = () => { W.removeSales(Number(el.dataset.i)); renderSettings(); };
    });
  }

  $('monthly-switch').onclick = () => {
    const d = W.getData();
    W.setMonthly(!d.monthlyReminderEnabled);
    renderSettings();
  };
  $('btn-add-reminder').onclick = () => {
    const v = $('new-reminder-time').value;
    if (!v) return;
    const [h, m] = v.split(':').map(Number);
    W.addReminder(h, m);
    renderSettings();
    toast('提醒已添加');
  };
  $('btn-add-sales').onclick = () => {
    const inp = $('new-sales');
    if (W.addSales(inp.value)) { inp.value = ''; renderSettings(); toast('已添加'); }
    else toast('为空或已存在');
  };
  $('btn-backup').onclick = () => { W.exportBackup(); toast('已生成备份'); };
  $('btn-reset').onclick = () => {
    askConfirm('确认清空', '所有填写记录会被删除，无法恢复。建议先导出备份。', () => {
      W.resetAll(); renderToday(); renderSettings(); toast('已清空');
    });
  };

  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, c =>
      ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  }
  function attr(s) { return esc(s); }

  // ---------- 版本更新 ----------
  const NB = window.NativeBridge;
  const canNative = () => !!(NB && typeof NB.checkUpdate === 'function');
  const upd = { available: false };

  function updStatus(text, isErr) {
    const el = $('update-status');
    el.style.display = text ? 'block' : 'none';
    el.className = 'update-status' + (isErr ? ' err' : '');
    el.innerHTML = text || '';
  }

  function initUpdateCard() {
    const nameEl = $('ver-name'), codeEl = $('ver-code');
    $('update-url').value = localStorage.getItem('worklog.updateUrl') || '';
    if (!canNative()) {
      nameEl.textContent = '网页预览';
      codeEl.textContent = '装到手机后才能检查更新';
      $('btn-check-update').disabled = true;
      return;
    }
    try {
      const v = JSON.parse(NB.appVersion());
      nameEl.textContent = 'v' + v.versionName;
      codeEl.textContent = 'build ' + v.versionCode;
    } catch (e) {
      nameEl.textContent = '—';
    }
  }

  // 原生通过 evaluateJavascript 调用
  window.onUpdateEvent = function (ev) {
    if (!ev || !ev.type) return;
    const btnCheck = $('btn-check-update');
    const btnInstall = $('btn-install-update');
    const prog = $('update-progress');
    const bar = $('update-bar');
    switch (ev.type) {
      case 'checking':
        btnCheck.disabled = true;
        updStatus('正在检查新版本…');
        prog.style.display = 'none';
        btnInstall.style.display = 'none';
        break;
      case 'latest':
        btnCheck.disabled = false;
        upd.available = false;
        updStatus('已是最新版本 v' + ev.versionName);
        prog.style.display = 'none';
        btnInstall.style.display = 'none';
        break;
      case 'available':
        btnCheck.disabled = false;
        upd.available = true;
        updStatus(
          '发现新版本 v' + esc(ev.versionName) +
          (ev.size ? '（' + (ev.size / 1048576).toFixed(1) + ' MB）' : '') +
          (ev.notes ? '<br>' + esc(ev.notes) : '') +
          '<br>覆盖安装，本地记录不会丢失。');
        prog.style.display = 'none';
        bar.style.width = '0%';
        btnInstall.style.display = 'block';
        btnInstall.textContent = '立即更新';
        break;
      case 'downloading':
        btnCheck.disabled = true;
        btnInstall.style.display = 'none';
        prog.style.display = 'block';
        bar.style.width = (ev.percent || 0) + '%';
        updStatus('正在下载新版本… ' + (ev.percent || 0) + '%');
        break;
      case 'installing':
        btnCheck.disabled = false;
        prog.style.display = 'none';
        btnInstall.style.display = 'none';
        updStatus('已启动安装，按系统提示点「安装」即可，数据会保留。', false);
        break;
      case 'need_permission':
        btnCheck.disabled = false;
        prog.style.display = 'none';
        btnInstall.style.display = 'block';
        updStatus(esc(ev.message || '请先允许安装未知应用'), true);
        break;
      case 'error':
        btnCheck.disabled = false;
        prog.style.display = 'none';
        btnInstall.style.display = upd.available ? 'block' : 'none';
        updStatus(esc(ev.message || '出错了'), true);
        break;
    }
  };

  $('btn-check-update').onclick = () => {
    if (!canNative()) { toast('请在手机 App 内使用'); return; }
    const url = ($('update-url').value || '').trim();
    localStorage.setItem('worklog.updateUrl', url);
    NB.checkUpdate(url);
  };

  $('btn-install-update').onclick = () => {
    if (!canNative()) { toast('请在手机 App 内使用'); return; }
    updStatus('准备下载…');
    NB.downloadUpdate();
  };

  // ---------- 启动 ----------
  renderToday();
  W.applyReminders();
  initUpdateCard();
})();
