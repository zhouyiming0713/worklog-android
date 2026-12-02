/* 针对性验证：用户新增的两条规则 */
const fs = require('fs');
const vm = require('vm');
const assert = require('assert');

const file = process.argv[2];
const store = {};
const sandbox = {
  localStorage: { getItem: k => store[k] || null, setItem: (k, v) => { store[k] = v; } },
  console
};
sandbox.window = sandbox;
vm.createContext(sandbox);
vm.runInContext(fs.readFileSync(file, 'utf8'), sandbox);
const W = sandbox.Worklog;
assert(W, 'Worklog 未导出');

function serial(y, m, d) { return Math.floor(Date.UTC(y, m - 1, d) / 86400000) + 25569; }
function rowsOf(y, m, d) { const s = serial(y, m, d); return W.buildRows(y, m).filter(r => r.serial === s || (r.serial === null && false)); }

// === 场景 A：上午下午都在公司，无晚上 ===
W.updateSlot('2026-11-10', 'morning', { isOut: false });
W.updateSlot('2026-11-10', 'afternoon', { isOut: false });
// === 场景 B：上午下午都在公司 + 晚上加班 ===
W.updateSlot('2026-11-11', 'morning', { isOut: false });
W.updateSlot('2026-11-11', 'afternoon', { isOut: false });
W.setEvening('2026-11-11', true);
W.updateSlot('2026-11-11', 'evening', { isOut: true, customer: '加班', sales: '侯彦廷', kind: '售后' });
// === 场景 C：上午公司 + 下午外出 + 晚上加班 ===
W.updateSlot('2026-11-12', 'morning', { isOut: false });
W.updateSlot('2026-11-12', 'afternoon', { isOut: true, customer: '张总', sales: '韩坦', kind: '售前' });
W.setEvening('2026-11-12', true);
W.updateSlot('2026-11-12', 'evening', { isOut: true, customer: '加班', sales: '邢剑舞', kind: '售后' });

const all = W.buildRows(2026, 11);
function dayRows(d) {
  const s = serial(2026, 11, d);
  const idx = all.findIndex(r => r.serial === s);
  assert(idx >= 0, `11-${d} 应有起始行`);
  const out = [all[idx]];
  for (let i = idx + 1; i < all.length && all[i].serial === null; i++) out.push(all[i]);
  return out;
}

console.log('--- 场景A：全天公司 ---');
const a = dayRows(10);
a.forEach(r => console.log(JSON.stringify({ text: r.text, sales: r.sales, red: r.red, date: r.serial })));
assert.strictEqual(a.length, 1, '全天公司应为 1 行');
assert.strictEqual(a[0].text, '公司');
assert.strictEqual(a[0].red, false);

console.log('--- 场景B：全天公司 + 晚上加班 ---');
const b = dayRows(11);
b.forEach(r => console.log(JSON.stringify({ text: r.text, sales: r.sales, kind: r.kind, red: r.red, date: r.serial })));
assert.strictEqual(b.length, 2, '应为公司 + 晚上 2 行');
assert.strictEqual(b[0].text, '公司');
assert.strictEqual(b[1].text, '晚上：加班');
assert.strictEqual(b[1].serial, null, '晚上行不应带日期');
assert.strictEqual(b[1].red, true);
assert.strictEqual(b[1].sales, '侯彦廷');
assert.strictEqual(b[1].kind, '售后');

console.log('--- 场景C：下午外出 + 晚上加班 ---');
const c = dayRows(12);
c.forEach(r => console.log(JSON.stringify({ text: r.text, sales: r.sales, kind: r.kind, red: r.red, date: r.serial })));
assert.strictEqual(c.length, 2, '应为外出 + 晚上 2 行');
assert(c[0].text.includes('张总'));
assert.strictEqual(c[1].text, '晚上：加班');
assert.strictEqual(c[1].serial, null);

console.log('\n全部通过：全天公司只 1 行；晚上加班单独 1 行、无日期、红字、带销售和售前售后。');
