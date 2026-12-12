// Screen tour: opens every tab and sheet (same list as app-check.mjs) with sample data and saves a screenshot
// of each, plus contact sheets (6 screens per image) for a quick visual review.
//     node tests/screen-tour.mjs [--light] [--out=<folder>]
import { mkdirSync, readFileSync } from 'node:fs';
import { launch, APP_READY } from './headless.mjs';

const src = readFileSync(new URL('./app-check.mjs', import.meta.url), 'utf8');
const SEED = eval(src.match(/const SEED = (`[\s\S]*?`);/)[1]);
const STEPS = eval(src.match(/const STEPS = (\[[\s\S]*?\]);/)[1]).filter((s) => !/applyTheme|wipeData/.test(s));
const light = process.argv.includes('--light');
const outArg = process.argv.find((a) => a.startsWith('--out='));
const out = (outArg ? outArg.slice(6) : 'tour') + (light ? '-light' : '-dark');
mkdirSync(out, { recursive: true });

const page = await launch({ width: 412, height: 915 });
await page.open('http://localhost:5510/app/index.html'); await page.evaluate(APP_READY); await page.evaluate(SEED);
await page.evaluate("localStorage.setItem('vela-snow', '0'); 'ok'");
await page.open('http://localhost:5510/app/index.html'); await page.evaluate(APP_READY);
await page.evaluate('new Promise((r) => setTimeout(r, 900))');
await page.evaluate(`(() => { document.getElementById('splash')?.click(); document.documentElement.classList.remove('is-december'); document.documentElement.classList.add('no-snow'); applyTheme('${light ? 'light' : 'dark'}'); renderActive(); return 'ok'; })()`);
await page.evaluate('new Promise((r) => setTimeout(r, 700))');
const files = [];
for (const [i, step] of STEPS.entries()) {
    await page.evaluate(`(async () => { try { while (openSheets.length) hideSheet(openSheets[openSheets.length - 1]); ${step}; } catch (e) { return e.message; } return 'ok'; })()`);
    await page.evaluate('new Promise((r) => setTimeout(r, 650))');
    const f = `${out}/${String(i + 1).padStart(2, '0')}.png`;
    await page.screenshot(f);
    files.push({ f, step });
}
// Contact sheets
await page.send('Emulation.setDeviceMetricsOverride', { width: 1260, height: 930, deviceScaleFactor: 1, mobile: false });
for (let k = 0; k < files.length; k += 6) {
    const cells = files.slice(k, k + 6).map(({ f, step }, j) => `<figure><img src="data:image/png;base64,${readFileSync(f).toString('base64')}"><figcaption>${k + j + 1}. ${step.replace(/</g, '&lt;').slice(0, 60)}</figcaption></figure>`).join('');
    const html = `<!doctype html><html><head><style>body{margin:0;background:#888;display:grid;grid-template-columns:repeat(6,1fr);gap:6px;padding:6px;font:11px system-ui}figure{margin:0}img{width:100%;display:block}figcaption{color:#000;padding:2px}</style></head><body>${cells}</body></html>`;
    await page.evaluate(`(() => { document.open(); document.write(${JSON.stringify(html)}); document.close(); return 'ok'; })()`);
    await page.evaluate('new Promise((r) => setTimeout(r, 400))');
    await page.screenshot(`${out}/sheet-${k / 6 + 1}.png`);
}
await page.close();
console.log(`${files.length} screens saved in ${out}`);
process.exit(0);
