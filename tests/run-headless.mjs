// Runs tests/feature-check.js in headless Chrome or Edge at phone size and prints the result.
// The app must be served locally first (any static server on the project folder):
//     node tests/run-headless.mjs [http://localhost:5510/app/index.html] [--width=375] [--height=812] [--list]
// Exit code 0 when every test passes.
import { launch, APP_READY } from './headless.mjs';

const url = process.argv.slice(2).find((a) => /^https?:/.test(a)) || 'http://localhost:5510/app/index.html';
const num = (name, def) => { const a = process.argv.find((x) => x.startsWith(`--${name}=`)); return a ? Number(a.split('=')[1]) : def; };
const width = num('width', 375);
const height = num('height', 812);

let page;
let code = 2;
// Never hang: give up after 12 minutes, say which test was running, and close the browser.
const limit = setTimeout(async () => {
    let last = '';
    try { last = await page.evaluate(`(window.__velaResults || []).length + ' tests done, last: ' + ((window.__velaResults || []).slice(-1)[0] || {}).name`); } catch (e) { /* page gone */ }
    console.log(`FAIL  the test run took longer than 12 minutes (${last})`);
    try { await page.close(); } catch (e) { /* already closed */ }
    process.exit(3);
}, 12 * 60 * 1000);
try {
    page = await launch({ width, height });
    await page.open(url);
    if (!(await page.evaluate(APP_READY))) throw new Error(`the app did not start at ${url}`);
    const started = Date.now();
    // Start the run, then look in every 10 s (one long call could hang without saying where).
    // Headless Chrome can stop drawing during a full-screen view transition (the theme switch circle) and the page
    // freezes; phones draw it fine. The app already switches without it when the browser lacks it.
    await page.evaluate(`try { Document.prototype.startViewTransition = undefined; } catch (e) {} 1`);
    await page.evaluate(`window.__runOut = null; import('/tests/feature-check.js?t=' + Date.now()).then((m) => m.run()).then((r) => { window.__runOut = JSON.stringify({ results: r.results, errors: window.__velaErrors || [], version: typeof APP_VERSION === 'string' ? APP_VERSION : '' }); }, (e) => { window.__runOut = JSON.stringify({ crash: String(e && e.message || e) }); }); 1`);
    let out = null;
    let shown = -1;
    while (!out) {
        await new Promise((r) => setTimeout(r, 10000));
        const ask = page.evaluate(`JSON.stringify({ out: window.__runOut, n: (window.__velaResults || []).length, bad: (window.__velaResults || []).filter((r) => !r.ok).length })`);
        const raw = await Promise.race([ask, new Promise((r) => setTimeout(() => r(null), 30000))]);
        if (raw === null) { console.log(`  the page stopped answering during: ${page.trace.last}${page.trace.dialog ? ` (dialog: ${page.trace.dialog})` : ''}`); continue; }
        const p = JSON.parse(raw);
        out = p.out;
        if (!out && p.n !== shown) { shown = p.n; console.log(`  ${p.n} tests done${p.bad ? `, ${p.bad} failed so far` : ''}`); }
    }
    const parsed = JSON.parse(out);
    if (parsed.crash) throw new Error(`the tests stopped: ${parsed.crash}`);
    const { results, errors, version } = parsed;
    const bad = results.filter((r) => !r.ok);
    if (process.argv.includes('--list')) results.forEach((r) => console.log(`${r.ok ? 'ok  ' : 'FAIL'}  ${r.name}`));
    bad.forEach((r) => console.log(`FAIL  ${r.name}\n      ${r.detail}`));
    console.log(`\nVela ${version} at ${width}x${height}: ${results.length - bad.length} of ${results.length} passed in ${Math.round((Date.now() - started) / 1000)} s`);
    if (errors.length || page.pageErrors.length) console.log(`Errors in the page: ${JSON.stringify([...errors, ...page.pageErrors]).slice(0, 1500)}`);
    code = bad.length ? 1 : 0;
} catch (e) {
    console.error(`Could not run the tests: ${e.message}`);
}
clearTimeout(limit);
if (page) await page.close();
process.exit(code);
