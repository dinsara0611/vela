// Play Store screenshots: fills Vela with made-up sample data (no real person's money) and saves phone
// screenshots at 1080x1920, then frames each one with a caption.
//     node scripts/store-shots.mjs [http://localhost:5510/index.html]
// Output: store/raw-*.png (plain) and store/shot-*.png (with caption, for Play Console).
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { launch } from '../tests/headless.mjs';

const url = process.argv.slice(2).find((a) => /^https?:/.test(a)) || 'http://localhost:5510/index.html';
const out = new URL('../store/', import.meta.url);
mkdirSync(out, { recursive: true });
const file = (name) => decodeURIComponent(new URL(name, out).pathname).replace(/^\/([A-Za-z]:)/, '$1');

// ---- sample data (all invented) ----
const today = new Date();
const iso = (d) => d.toISOString().slice(0, 10);
const day = (n) => { const d = new Date(today); d.setDate(d.getDate() - n); return iso(d); };
let id = 0;
const tx = (daysAgo, type, desc, amount, category, accountId = 'acc-bank', extra = {}) => ({
    id: `s${++id}`, type, desc, amount, currency: 'LKR', category, date: day(daysAgo), time: `${String(8 + (id % 12)).padStart(2, '0')}:${String((id * 7) % 60).padStart(2, '0')}`,
    note: '', accountId, createdAt: Date.now() - daysAgo * 86400000, ...extra
});
const lastMonth = (n) => 28 + n;
const transactions = [
    tx(0, 'expense', 'Keells Super', 4860, 'Food'),
    tx(0, 'expense', 'PickMe ride', 640, 'Travel', 'acc-cash'),
    tx(1, 'expense', 'Chicken kottu', 1200, 'Food', 'acc-cash'),
    tx(1, 'expense', 'Dialog reload', 1000, 'Utilities'),
    tx(2, 'expense', 'Netflix', 2190, 'Subscriptions'),
    tx(3, 'expense', 'Cargills Food City', 3275, 'Food'),
    tx(3, 'income', 'Logo design', 18000, 'Freelance'),
    tx(4, 'expense', 'CEB electricity bill', 6420, 'Utilities'),
    tx(5, 'expense', 'Odel', 7900, 'Shopping'),
    tx(6, 'expense', 'Pharmacy', 1850, 'Health', 'acc-cash'),
    tx(7, 'expense', 'Bus to Kandy', 450, 'Travel', 'acc-cash'),
    tx(8, 'expense', 'Spotify', 499, 'Subscriptions'),
    tx(9, 'expense', 'Pizza Hut', 4350, 'Food'),
    tx(10, 'expense', 'Water bill', 1380, 'Utilities'),
    tx(12, 'expense', 'Cinema - Scope', 2400, 'Entertainment'),
    tx(Math.max(today.getDate() - 1, 0), 'income', 'December salary', 145000, 'Salary'),
    tx(lastMonth(1), 'income', 'November salary', 145000, 'Salary'),
    tx(lastMonth(3), 'expense', 'Rent', 45000, 'Rent'),
    tx(lastMonth(5), 'expense', 'Keells Super', 9200, 'Food'),
    tx(lastMonth(8), 'expense', 'Fuel', 8000, 'Travel'),
    tx(lastMonth(10), 'expense', 'Daraz order', 5600, 'Shopping'),
    tx(lastMonth(14), 'expense', 'CEB electricity bill', 5980, 'Utilities')
];
const sample = {
    version: 3,
    transactions,
    accounts: [
        { id: 'acc-bank', name: 'Commercial Bank', kind: 'bank', currency: 'LKR', opening: 120000, createdAt: Date.now() - 90 * 86400000 },
        { id: 'acc-cash', name: 'Cash', kind: 'cash', currency: 'LKR', opening: 15000, createdAt: Date.now() - 90 * 86400000 }
    ],
    savings: [
        { id: 'g1', name: 'New laptop', target: 350000, currency: 'LKR', saved: 212000, deadline: day(-120), createdAt: Date.now() - 60 * 86400000 },
        { id: 'g2', name: 'Trip to Ella', target: 80000, currency: 'LKR', saved: 52000, deadline: day(-45), createdAt: Date.now() - 30 * 86400000 }
    ],
    recurring: [
        { id: 'r1', type: 'expense', name: 'Rent', amount: 45000, currency: 'LKR', category: 'Rent', frequency: 'monthly', nextDate: day(-5), anchorDay: 13, autoLog: false, createdAt: Date.now() - 80 * 86400000 },
        { id: 'r2', type: 'expense', name: 'Netflix', amount: 2190, currency: 'LKR', category: 'Subscriptions', frequency: 'monthly', nextDate: day(-28), anchorDay: 6, autoLog: true, createdAt: Date.now() - 80 * 86400000 },
        { id: 'r3', type: 'expense', name: 'SLT Fibre', amount: 4990, currency: 'LKR', category: 'Utilities', frequency: 'monthly', nextDate: day(-3), anchorDay: 11, autoLog: false, createdAt: Date.now() - 80 * 86400000 }
    ],
    debts: [
        { id: 'd1', direction: 'lent', person: 'Kasun', amount: 15000, currency: 'LKR', repaid: 5000, dueDate: day(-20), note: '', createdAt: Date.now() - 20 * 86400000 }
    ],
    config: {
        currency: 'LKR', currencies: ['LKR', 'USD'], theme: 'dark', budget: 90000, budgetCurrency: 'LKR', budgetOn: true,
        categoryBudgets: { Food: 30000, Travel: 10000, Shopping: 15000, Utilities: 15000, Entertainment: 6000, Subscriptions: 5000 },
        rates: { USD: 1, LKR: 300 }
    },
    auth: { user: null, isMock: true, completedOnboarding: true }
};

const shots = [
    { name: 'home', title: 'Every rupee,\nin one place', setup: "switchTab('dashboard')" },
    { name: 'activity', title: 'See where your\nmoney goes', setup: "switchTab('activity')" },
    { name: 'plan', title: 'Budgets that\nkeep you on track', setup: "switchTab('plan')" },
    { name: 'insights', title: 'Clear charts,\nno spreadsheets', setup: "switchTab('analytics')" },
    { name: 'goals', title: 'Save for what\nmatters to you', setup: "switchTab('plan'); setTimeout(() => { const b = [...document.querySelectorAll('button')].find((x) => x.textContent.trim() === 'Goals'); if (b) b.click(); }, 400)" },
    // No Premium shot until Premium is really on sale.
];

const page = await launch({ width: 360, height: 640 });
await page.send('Emulation.setDeviceMetricsOverride', { width: 360, height: 640, deviceScaleFactor: 3, mobile: true });
await page.open(url);
await page.evaluate(`localStorage.clear(); localStorage.setItem('VELA_STATE', ${JSON.stringify(JSON.stringify(sample))}); localStorage.setItem('vela-privacy-consent', '1'); localStorage.setItem('vela-snow', '0'); 'ok'`);
await page.open(url);
await page.evaluate(`new Promise((done) => setTimeout(done, 2500))`);
await page.evaluate(`(() => { const s = document.getElementById('splash'); if (s) s.click(); document.getElementById('auth-overlay-container')?.classList.remove('active'); return 'ok'; })()`);
await page.evaluate(`new Promise((done) => setTimeout(done, 1200))`);
for (const s of shots) {
    await page.evaluate(`(() => { try { document.querySelectorAll('.modal.active, .sheet.active, .overlay.active').forEach((m) => m.classList.remove('active')); document.documentElement.classList.remove('is-december'); document.documentElement.classList.add('no-snow'); try { renderActive(); } catch (e) {} document.querySelectorAll('.snow, .snowfall, canvas.snow').forEach((n) => n.remove()); ${s.setup}; } catch (e) { return String(e); } return 'ok'; })()`);
    await page.evaluate(`new Promise((done) => setTimeout(done, 1600))`);
    await page.screenshot(file(`raw-${s.name}.png`));
    console.log('raw', s.name);
}

// ---- framed versions: caption on Vela's gradient, the screen below with rounded corners ----
await page.send('Emulation.setDeviceMetricsOverride', { width: 360, height: 640, deviceScaleFactor: 3, mobile: false });
for (const s of shots) {
    const img = readFileSync(file(`raw-${s.name}.png`)).toString('base64');
    const html = `<!doctype html><html><head><style>
      html,body{margin:0;width:360px;height:640px;overflow:hidden;font-family:'Segoe UI',Roboto,system-ui,sans-serif}
      body{background:radial-gradient(90% 60% at 100% 0%,rgba(255,42,95,.45),transparent 60%),radial-gradient(90% 70% at 0% 30%,rgba(130,90,255,.55),transparent 65%),#0c0716;color:#fff}
      h1{margin:0;padding:58px 26px 0;font-size:27px;line-height:1.08;letter-spacing:-.02em;font-weight:700;white-space:pre-line}
      .phone{position:absolute;left:40px;right:40px;top:160px;bottom:-40px;border-radius:30px;overflow:hidden;border:6px solid #1d1430;box-shadow:0 30px 60px -20px rgba(0,0,0,.8)}
      .phone img{width:100%;display:block}
    </style></head><body><h1>${s.title}</h1><div class="phone"><img src="data:image/png;base64,${img}"></div></body></html>`;
    await page.evaluate(`(() => { document.open(); document.write(${JSON.stringify(html)}); document.close(); return 'ok'; })()`);
    await page.evaluate(`new Promise((done) => setTimeout(done, 500))`);
    await page.screenshot(file(`shot-${s.name}.png`));
    console.log('framed', s.name);
}
// ---- feature graphic 1024x500 (Play Console "Feature graphic") ----
await page.send('Emulation.setDeviceMetricsOverride', { width: 1024, height: 500, deviceScaleFactor: 1, mobile: false });
{
    const img = readFileSync(file('raw-home.png')).toString('base64');
    const html = `<!doctype html><html><head><style>
      html,body{margin:0;width:1024px;height:500px;overflow:hidden;background:#0c0716;font-family:'Segoe UI',Roboto,system-ui,sans-serif;color:#fff}
      body{min-height:500px;background:radial-gradient(70% 90% at 100% 0%,rgba(255,42,95,.5),transparent 60%),radial-gradient(70% 100% at 0% 100%,rgba(130,90,255,.6),transparent 65%),#0c0716}
      .t{position:absolute;left:70px;top:120px;width:520px}
      .brand{display:flex;align-items:center;gap:14px;font-size:40px;font-weight:700;letter-spacing:.01em}
      .brand svg{width:64px;height:64px}
      h1{margin:26px 0 14px;font-size:52px;line-height:1.04;letter-spacing:-.02em}
      p{margin:0;font-size:22px;color:rgba(255,255,255,.8)}
      .phone{position:absolute;right:90px;top:46px;width:300px;height:533px;border-radius:34px;overflow:hidden;border:7px solid #1d1430;transform:rotate(-5deg);box-shadow:0 40px 70px -25px rgba(0,0,0,.85)}
      .phone img{width:100%;display:block}
    </style></head><body>
      <div class="t"><div class="brand"><svg viewBox="0 0 24 24"><path d="M8.5 6 L8.5 18 L4 17 Z" fill="rgba(155,81,224,.3)" stroke="#9b51e0" stroke-width="1.5" stroke-linejoin="round"/><line x1="9.5" y1="4" x2="9.5" y2="20" stroke="#b9b9c8" stroke-width="1.8" stroke-linecap="round"/><path d="M10.5 5 Q17 11, 19 16 L10.5 19 Z" fill="#ff2a5f" stroke="#ff2a5f" stroke-width="1.5" stroke-linejoin="round"/></svg>Vela</div>
      <h1>Every rupee,<br>in one place</h1><p>Budgets, bills, goals and bank alerts. Private by default.</p></div>
      <div class="phone"><img src="data:image/png;base64,${img}"></div></body></html>`;
    await page.evaluate(`(() => { document.open(); document.write(${JSON.stringify(html)}); document.close(); return 'ok'; })()`);
    await page.evaluate(`new Promise((done) => setTimeout(done, 500))`);
    await page.screenshot(file('feature-graphic.png'));
    console.log('feature graphic');
}
await page.close();
process.exit(0);
