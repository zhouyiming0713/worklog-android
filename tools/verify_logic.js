/* app.js 导出逻辑断言（Node 环境） */
const fs = require('fs');
const vm = require('vm');
const assert = require('assert');

const file = process.argv[2];
const store = {};
const sandbox = {
  localStorage: { getItem: k => store[k] || null, setItem: (k,v) => { store[k] = v; } },
  console
};
sandbox.window = sandbox;
vm.createContext(sandbox);
vm.runInContext(fs.readFileSync(file, 'utf8'), sandbox);
const W = sandbox.Worklog;
assert(W, 'Worklog 未导出');

const d = W.getData();
d.salesPeople = ['侯彦廷','韩坦','郑晶宇','刘川','邢剑舞'];

// 场景1: 上午公司 + 下午客户 -> 一行红字，显示公司
W.updateSlot('2026-11-02','morning',{isOut:false});
W.updateSlot('2026-11-02','afternoon',{isOut:true,customer:'张总',sales:'侯彦廷',kind:'售前'});

// 场景2: 上午下午不同客户 -> 两行，第二行无 serial
W.updateSlot('2026-11-03','morning',{isOut:true,customer:'客户A',sales:'韩坦',kind:'售前'});
W.updateSlot('2026-11-03','afternoon',{isOut:true,customer:'客户B',sales:'郑晶宇',kind:'售后'});

// 场景3: 全天公司 -> 一行"公司"且不红
W.updateSlot('2026-11-04','morning',{isOut:false});
W.updateSlot('2026-11-04','afternoon',{isOut:false});

// 场景4: 同一客户上/下午 + 晚上外出 -> 一行合并 + 一行晚上
W.updateSlot('2026-11-05','morning',{isOut:true,customer:'客户C',sales:'刘川',kind:'售前'});
W.updateSlot('2026-11-05','afternoon',{isOut:true,customer:'客户C',sales:'刘川',kind:'售前'});
W.setEvening('2026-11-05',true);
W.updateSlot('2026-11-05','evening',{isOut:true,customer:'客户D',sales:'邢剑舞',kind:'售后'});

const rows = W.buildRows(2026, 11);

// 断言1: 11-02 一行，含"公司"和"张总"，红字
const r2 = rows.filter(r => r.text.includes('张总'));
assert.strictEqual(r2.length, 1, '11-02 应为一行');
assert(r2[0].text.includes('公司') && r2[0].text.includes('张总'), '11-02 应显示公司+张总');
assert.strictEqual(r2[0].red, true, '11-02 应红字');
assert.strictEqual(r2[0].sales, '侯彦廷');

// 断言2: 11-03 两行，每行不同销售，第二行 serial 为 null
const r3 = rows.filter(r => r.text.includes('客户A') || r.text.includes('客户B'));
assert.strictEqual(r3.length, 2, '11-03 应拆两行');
assert.strictEqual(r3[0].sales, '韩坦');
assert.strictEqual(r3[1].sales, '郑晶宇');
assert.strictEqual(r3[1].serial, null, '11-03 第二行不应有日期');

// 断言3: 11-04 全天公司 -> "公司" 不红
const r4 = rows.filter(r => r.serial === 46330);
assert.strictEqual(r4.length, 1, '11-04 应一行');
assert.strictEqual(r4[0].text, '公司');
assert.strictEqual(r4[0].red, false, '11-04 不应红字');
assert.strictEqual(r4[0].sales, '');

// 断言4: 11-05 一行合并 + 晚上行，销售不同
const r5 = rows.filter(r => r.text.includes('客户C') || r.text.includes('客户D'));
assert.strictEqual(r5.length, 2, '11-05 应两行');
assert(r5[0].text.includes('上午') && r5[0].text.includes('下午'), '11-05 首行应合并上午下午');
assert.strictEqual(r5[0].sales, '刘川');
assert.strictEqual(r5[1].sales, '邢剑舞');
assert.strictEqual(r5[1].serial, null);

// 断言5: Excel 序列号
assert.strictEqual(r2[0].serial, 46328, '11-02 serial 应为 46328');
assert.strictEqual(r3[0].serial, 46329, '11-03 serial 应为 46329');

// 断言6: 11月共30天，每行 serial 递增（每个新日）
let daySerials = rows.filter(r => r.isNewDay).map(r => r.serial);
assert.strictEqual(daySerials.length, 30, '11月应有30天');
for (let i = 1; i < daySerials.length; i++) {
  assert.strictEqual(daySerials[i], daySerials[i-1] + 1, '日期应连续');
}

console.log('逻辑断言全部通过：' + rows.length + ' 行 / 30 天 / 合并与红字正确');
