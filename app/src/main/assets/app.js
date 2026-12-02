/* 外出记录 - 核心数据逻辑（从 iOS 版移植，逻辑保持一致） */
(function () {
  'use strict';

  const STORE_KEY = 'worklog_data_v1';
  const PERIODS = ['morning', 'afternoon', 'evening'];
  const PERIOD_LABEL = { morning: '上午', afternoon: '下午', evening: '晚上' };

  function defaultData() {
    return {
      days: {},
      salesPeople: ['侯彦廷', '韩坦', '郑晶宇', '刘川', '邢剑舞'],
      customerHistory: [],
      reminders: [
        { id: uid(), hour: 12, minute: 0 },
        { id: uid(), hour: 18, minute: 0 }
      ],
      monthlyReminderEnabled: true
    };
  }

  function uid() {
    return 'id' + Date.now().toString(36) + Math.random().toString(36).slice(2, 8);
  }

  let data = load();

  function load() {
    try {
      const raw = localStorage.getItem(STORE_KEY);
      if (raw) {
        const d = JSON.parse(raw);
        if (d && typeof d === 'object' && d.days) return normalize(d);
      }
    } catch (e) {}
    return defaultData();
  }

  function normalize(d) {
    d.salesPeople = Array.isArray(d.salesPeople) ? d.salesPeople : defaultData().salesPeople;
    d.customerHistory = Array.isArray(d.customerHistory) ? d.customerHistory : [];
    d.reminders = Array.isArray(d.reminders) ? d.reminders : defaultData().reminders;
    d.days = d.days || {};
    d.monthlyReminderEnabled = d.monthlyReminderEnabled !== false;
    return d;
  }

  function save() {
    try { localStorage.setItem(STORE_KEY, JSON.stringify(data)); } catch (e) {}
  }

  function pad(n) { return String(n).padStart(2, '0'); }
  function dayKey(y, m, d) { return `${pad4(y)}-${pad(m)}-${pad(d)}`; }
  function pad4(n) { return String(n).padStart(4, '0'); }

  function dateToKey(date) {
    return dayKey(date.getFullYear(), date.getMonth() + 1, date.getDate());
  }

  function keyToDate(key) {
    const p = key.split('-').map(Number);
    if (p.length !== 3) return new Date();
    return new Date(p[0], p[1] - 1, p[2]);
  }

  function daysInMonth(year, month) {
    return new Date(year, month, 0).getDate();
  }

  function emptySlot(period) {
    return { period: period, isOut: false, customer: '', sales: '', kind: '售前' };
  }

  function recordFor(key) {
    if (!data.days[key]) {
      data.days[key] = { key: key, slots: [emptySlot('morning'), emptySlot('afternoon')] };
    }
    const rec = data.days[key];
    if (!Array.isArray(rec.slots)) rec.slots = [];
    return rec;
  }

  function slotFor(key, period) {
    const rec = recordFor(key);
    let s = rec.slots.find(x => x.period === period);
    if (!s) {
      s = emptySlot(period);
      rec.slots.push(s);
      rec.slots.sort((a, b) => PERIODS.indexOf(a.period) - PERIODS.indexOf(b.period));
    }
    return s;
  }

  function updateSlot(key, period, patch) {
    const s = slotFor(key, period);
    Object.assign(s, patch);
    if (s.isOut && s.customer && s.customer.trim()) addCustomer(s.customer);
    save();
  }

  function setEvening(key, enabled) {
    const rec = recordFor(key);
    if (enabled) {
      if (!rec.slots.some(x => x.period === 'evening')) {
        rec.slots.push(emptySlot('evening'));
        rec.slots.sort((a, b) => PERIODS.indexOf(a.period) - PERIODS.indexOf(b.period));
      }
    } else {
      rec.slots = rec.slots.filter(x => x.period !== 'evening');
    }
    save();
  }

  function addCustomer(name) {
    const n = (name || '').trim();
    if (!n || data.customerHistory.includes(n)) return;
    data.customerHistory.unshift(n);
    if (data.customerHistory.length > 120) data.customerHistory.length = 120;
    save();
  }

  function addSales(name) {
    const n = (name || '').trim();
    if (!n || data.salesPeople.includes(n)) return false;
    data.salesPeople.push(n);
    save();
    return true;
  }

  function removeSales(index) {
    data.salesPeople.splice(index, 1);
    save();
  }

  function addReminder(hour, minute) {
    data.reminders.push({ id: uid(), hour: hour, minute: minute });
    data.reminders.sort((a, b) => (pad(a.hour) + ':' + pad(a.minute)).localeCompare(pad(b.hour) + ':' + pad(b.minute)));
    save();
    applyReminders();
  }

  function removeReminder(id) {
    data.reminders = data.reminders.filter(r => r.id !== id);
    save();
    applyReminders();
  }

  function setMonthly(enabled) {
    data.monthlyReminderEnabled = !!enabled;
    save();
    applyReminders();
  }

  function applyReminders() {
    if (window.NativeBridge && window.NativeBridge.scheduleReminders) {
      window.NativeBridge.scheduleReminders(JSON.stringify(data.reminders), data.monthlyReminderEnabled);
    }
  }

  function resetAll() {
    data = defaultData();
    save();
    applyReminders();
  }

  function display(slot) {
    if (!slot || !slot.isOut) return '公司';
    const c = (slot.customer || '').trim();
    return c ? c : '外出';
  }

  function excelSerial(y, m, d) {
    // UTC 日期 -> Excel 序列号（1900 日期系统）
    const utc = Date.UTC(y, m - 1, d);
    return Math.floor(utc / 86400000) + 25569;
  }

  const WEEK_NAMES = ['日', '一', '二', '三', '四', '五', '六'];
  function weekdayOf(y, m, d) {
    return new Date(Date.UTC(y, m - 1, d)).getUTCDay(); // 0=周日 6=周六
  }

  /** 生成导出行 —— 与 iOS XLSXWriter.rows 完全一致 */
  function buildRows(year, month) {
    const result = [];
    const count = daysInMonth(year, month);
    for (let d = 1; d <= count; d++) {
      const key = dayKey(year, month, d);
      const rec = data.days[key];
      const get = (p) => (rec && rec.slots.find(x => x.period === p)) || emptySlot(p);
      const m1 = get('morning'), a = get('afternoon'), e = get('evening');
      const mOut = !!m1.isOut, aOut = !!a.isOut, eOut = !!e.isOut;
      const serial = excelSerial(year, month, d);

      const wd = weekdayOf(year, month, d);
      const isWeekend = (wd === 0 || wd === 6);
      let dayRows = [];
      if (!mOut && !aOut && !eOut) {
        // 周末无外出：内容留空（与原表一致，标黄由 xlsx 侧根据 serial 判断）
        dayRows.push({ text: isWeekend ? '' : '公司', sales: '', kind: '', red: false });
      } else if (mOut && aOut) {
        if (display(m1) === display(a) && m1.sales === a.sales && m1.kind === a.kind) {
          dayRows.push({ text: `上午：${display(m1)}  下午：${display(a)}`, sales: m1.sales, kind: m1.kind, red: true });
        } else {
          dayRows.push({ text: `上午：${display(m1)}`, sales: m1.sales, kind: m1.kind, red: true });
          dayRows.push({ text: `下午：${display(a)}`, sales: a.sales, kind: a.kind, red: true });
        }
      } else if (mOut || aOut) {
        const out = mOut ? m1 : a;
        dayRows.push({ text: `上午：${display(m1)}  下午：${display(a)}`, sales: out.sales, kind: out.kind, red: true });
      } else {
        dayRows.push({ text: isWeekend ? '' : '公司', sales: '', kind: '', red: false });
      }

      if (eOut) {
        dayRows.push({ text: `晚上：${display(e)}`, sales: e.sales, kind: e.kind, red: true });
      }

      dayRows.forEach((r, i) => {
        result.push({
          text: r.text, sales: r.sales, kind: r.kind, red: r.red,
          isNewDay: i === 0, serial: i === 0 ? serial : null,
          weekend: isWeekend
        });
      });
    }
    return result;
  }

  function exportXlsx(year, month) {
    const rows = buildRows(year, month);
    const fileName = `${year}年${month}月工作统计.xlsx`;
    if (window.NativeBridge && window.NativeBridge.exportXlsx) {
      window.NativeBridge.exportXlsx(JSON.stringify(rows), fileName);
    } else {
      // 浏览器预览环境：下载
      const blob = new Blob([JSON.stringify(rows)], { type: 'application/json' });
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = fileName.replace('.xlsx', '.json');
      a.click();
    }
  }

  function exportBackup() {
    const text = JSON.stringify(data, null, 2);
    if (window.NativeBridge && window.NativeBridge.shareText) {
      window.NativeBridge.shareText(text, 'worklog-backup.json');
    }
  }

  // 暴露给 UI 层
  window.Worklog = {
    PERIODS, PERIOD_LABEL,
    getData: () => data,
    pad, pad4, dayKey, dateToKey, keyToDate, daysInMonth,
    recordFor, slotFor, updateSlot, setEvening, display,
    addCustomer, addSales, removeSales,
    addReminder, removeReminder, setMonthly, applyReminders, resetAll,
    buildRows, exportXlsx, exportBackup, save,
    WEEK_NAMES, weekdayOf,
    /** 月历统计：外出次数（按客户时段计）、在公司天数 */
    monthStats: function (y, m) {
      let outCount = 0, officeDays = 0;
      const count = daysInMonth(y, m);
      for (let d = 1; d <= count; d++) {
        const key = dayKey(y, m, d);
        const rec = data.days[key];
        const slots = (rec && rec.slots) || [];
        const outs = slots.filter(s => s.isOut && (s.customer || '').trim());
        outCount += outs.length;
        const anyOut = slots.some(s => s.isOut);
        if (!anyOut) officeDays++;
      }
      return { outCount: outCount, officeDays: officeDays };
    }
  };
})();
