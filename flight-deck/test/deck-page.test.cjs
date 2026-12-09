// Checks for the Flight Deck front page and team pages. Run: node --test flight-deck/test/
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const www = path.join(__dirname, '..', 'www');
const page = fs.readFileSync(path.join(www, 'index.html'), 'utf8');
const hangars = page.split('<li class="hangar').slice(1);

test('hangars are numbered 01, 02, ... in order, then the open bay', () => {
  const bays = [...page.matchAll(/<div class="bay">([^<]+)<\/div>/g)].map((m) => m[1]);
  const numbered = bays.filter((b) => b.startsWith('HANGAR '));
  numbered.forEach((b, i) => assert.equal(b, `HANGAR ${String(i + 1).padStart(2, '0')}`));
  assert.equal(bays.at(-1), 'OPEN BAY');
  assert.equal(numbered.length, bays.length - 1);
});

test('every team hangar has one comms line, a project line and a PM or crew', () => {
  for (const h of hangars.filter((x) => !x.startsWith(' open'))) {
    assert.equal((h.match(/<p class="comms">/g) || []).length, 1, h.slice(0, 120));
    assert.match(h, /<p class="proj">/);
    assert.match(h, /<p class="(pm|pilots)"/);
  }
});

test('no wording left over from before the teams were running', () => {
  for (const stale of ['Not started yet', "hasn't started yet", 'Not tested yet', 'Reach Inkwell via raven575', 'runs the comms desk']) {
    assert.ok(!page.includes(stale), stale);
  }
  const homelab = fs.readFileSync(path.join(__dirname, '..', 'team-pages', 'homelab', 'index.html'), 'utf8');
  assert.ok(!homelab.includes("hasn't checked in"));
});

test('every tool link stays on the deck (relative, no scheme, no host)', () => {
  const hrefs = [...page.matchAll(/href="([^"]+)"/g)].map((m) => m[1]);
  assert.ok(hrefs.includes('vcge/funhouse/'));
  for (const h of hrefs) assert.doesNotMatch(h, /^([a-z]+:|\/\/)/i, h);
});

test('the page keeps its no-internet lock', () => {
  assert.match(page, /default-src 'self'/);
  assert.match(page, /connect-src 'none'/);
});

const teamsDir = path.join(www, 'teams');
const slugs = fs.readdirSync(teamsDir).filter((d) => fs.statSync(path.join(teamsDir, d)).isDirectory());

test('every hangar opens its own team page, and every team page exists', () => {
  assert.equal(slugs.length, 11);
  const linked = [...page.matchAll(/href="teams\/([^/"]+)\/"/g)].map((m) => m[1]);
  assert.deepEqual([...linked].sort(), [...slugs].sort());
  assert.ok(!page.includes('Placeholder'));
});

test('each team page has the five sections, links every other team, and stays offline', () => {
  for (const s of slugs) {
    const t = fs.readFileSync(path.join(teamsDir, s, 'index.html'), 'utf8');
    for (const h of ['What we do', 'Crew', 'The plan', 'What we can reach', 'Logbook']) assert.ok(t.includes(`<h2>${h}</h2>`), `${s}: ${h}`);
    for (const o of slugs) assert.ok(t.includes(`href="../${o}/"`), `${s} -> ${o}`);
    assert.ok(t.includes('<nav class="deckbar"') && t.includes('href="/"'), `${s}: deck bar back to the deck`);
    assert.match(t, /script-src 'self'; connect-src 'none'/); assert.deepEqual([...t.matchAll(/<script\b[^>]*>/gi)].map((m) => m[0]), ['<script src="/herd-theme.js">']);  // only the Herd light/dark switch (raven575 card 12-09)
    assert.doesNotMatch(t, /style="/, `${s}: inline style would be blocked by the CSP`);
    // The old tagline stays retired; "TEAM Never Forget" is raven575's own team name (11-05) and is the only allowed use.
    assert.doesNotMatch(t.replaceAll('TEAM Never Forget', ''), /never forget/i, `${s}: old tagline`);
  }
});

const menu = fs.readFileSync(path.join(www, 'menu', 'index.html'), 'utf8');

test('the deck and every team page open the menu', () => {
  assert.ok(page.includes('href="menu/"'));
  for (const s of slugs) {
    const t = fs.readFileSync(path.join(teamsDir, s, 'index.html'), 'utf8');
    assert.ok(t.includes('href="/menu/"'), `${s}: menu link`);
  }
});

test('the menu has every team, and its lab links match the deck tiles', () => {
  for (const s of slugs) {
    assert.ok(menu.includes(`id="${s}"`), `${s}: section`);
    assert.ok(menu.includes(`href="#${s}"`), `${s}: jump link`);
    assert.ok(menu.includes(`href="../teams/${s}/"`), `${s}: team page`);
  }
  const deckTools = new Set([...page.matchAll(/href="(vcge\/[^"]*)"/g)].map((m) => m[1]));
  const menuLab = [...menu.matchAll(/href="\.\.\/(vcge\/[^"]*)"/g)].map((m) => m[1]);
  assert.deepEqual([...new Set(menuLab)].sort(), [...deckTools].sort());
  assert.ok(menu.includes('<nav class="deckbar"') && menu.includes('href="/"'), 'back to the deck');
  assert.match(menu, /script-src 'self'; connect-src 'none'/); assert.deepEqual([...menu.matchAll(/<script\b[^>]*>/gi)].map((m) => m[0]), ['<script src="/herd-theme.js">']);  // only the Herd light/dark switch (raven575 card 12-09)
  assert.doesNotMatch(menu, /style="/);
});

test('menu links that leave the lab are marked, never send a referrer, and use https', () => {
  for (const m of menu.matchAll(/<a href="([^"]+)"([^>]*)>(.*?)<\/a>/g)) {
    const [, href, attrs, label] = m;
    if (href.startsWith('#') || href.startsWith('../') || href.startsWith('/')) continue;
    assert.match(href, /^https:\/\//, href);
    assert.match(attrs, /rel="noreferrer"/, href);
    assert.match(label, /opens outside the lab/, href);
  }
});

// raven575 (2026-11-10 22:08 UTC): one menu on every Flight Deck page, to go back and forth. Same bar everywhere.
test('every page carries the same deck bar: deck, Menu, Desk, all 11 teams and every lab tool', () => {
  const root = path.join(__dirname, '..', '..');
  const files = ['flight-deck/www/index.html', 'flight-deck/www/desk/index.html', 'flight-deck/www/menu/index.html',
    'bench/www/index.html', 'card-shelf/www/index.html', 'logo-bench/www/index.html', 'wipe-trials/www/index.html',
    ...slugs.map((s) => `flight-deck/www/teams/${s}/index.html`)];
  const strip = (b) => b.replace(/ aria-current="page"/g, '').replace(/<span class="db-here">.*?<\/span>/, '');
  let first;
  for (const f of files) {
    const t = fs.readFileSync(path.join(root, f), 'utf8');
    const bar = (t.match(/<nav class="deckbar"[^]*?<\/nav>/) || [])[0];
    assert.ok(bar, `${f}: deck bar`);
    assert.ok(t.includes('<link rel="stylesheet" href="/deckbar.css">'), `${f}: bar style`);
    assert.doesNotMatch(t, /<nav class="back"/, `${f}: old breadcrumb left`);
    for (const h of ['/', '/menu/', '/desk/', '/vcge/', '/vcge/shelf/', '/vcge/funhouse/', ...slugs.map((s) => `/teams/${s}/`)]) {
      assert.ok(bar.includes(`href="${h}"`), `${f}: ${h}`);
    }
    first ??= strip(bar);
    assert.equal(strip(bar), first, `${f}: bar differs from the deck's`);
    if (f !== 'flight-deck/www/index.html') assert.match(bar, /aria-current="page"/, `${f}: marks where you are`);
  }
  const versions = fs.readFileSync(path.join(root, 'versions-page', 'vcge-lab-index.py'), 'utf8');
  assert.ok(versions.includes('<nav class="deckbar"'), 'versions page bar');
  assert.ok(fs.existsSync(path.join(www, 'deckbar.css')));
});

test('the Herd roster matches the Registry (11-10)', () => {
  const read = (s) => fs.readFileSync(path.join(teamsDir, s, 'index.html'), 'utf8');
  assert.ok(read('email').includes('Waypoint') && !read('email').includes('<b>Dam</b>'), 'Waypoint on eMail, Dam moved');
  assert.ok(read('auto-fixer').includes('Rivet'), 'Rivet on Auto-Fixer');
  assert.ok(read('finance').includes('Layaway'), 'Layaway on Finance');
  assert.ok(!read('marketing').includes('On vacation from the Gemini field office: 🦡'), 'Waypoint not on vacation');
  assert.ok(!page.includes('Public beta on GitHub Tue 2026-11-03'), 'old beta date');
  assert.ok(read('vcge').includes("From the PM's desk"), 'Cornerstone spotlight');
});

// Windows 10 draws emoji only up to Emoji 12.0; newer ones show as an empty box (raven575, 11-10: the Team page
// card 🪪 14.0, the Funhouse mirror 🪞 13.0, the peanut jar 🫙 14.0). These ranges hold the Emoji 13.0+ pictographs.
const TOO_NEW = [[0x1FA74, 0x1FA77], [0x1FA7B, 0x1FA7F], [0x1FA83, 0x1FA8F], [0x1FA96, 0x1FAFF], [0x1F6D6, 0x1F6DF],
  [0x1F6FB, 0x1F6FF], [0x1F7F0, 0x1F7F0], [0x1F90C, 0x1F90C], [0x1F972, 0x1F972], [0x1F977, 0x1F979], [0x1F9A3, 0x1F9A4],
  [0x1F9AB, 0x1F9AD], [0x1F9CB, 0x1F9CC], [0x1F9DE, 0x1F9DF]];
test('no page uses an emoji newer than Emoji 12.0 (Windows 10 shows a box)', () => {
  const root = path.join(__dirname, '..', '..');
  const walk = (d) => fs.readdirSync(d, { withFileTypes: true }).flatMap((e) => {
    const p = path.join(d, e.name);
    if (e.isDirectory()) return ['.git', 'node_modules', 'test'].includes(e.name) ? [] : walk(p);
    return /\.(html|css|js|py|json|sh)$/.test(e.name) ? [p] : [];
  });
  for (const f of walk(root)) {
    const t = fs.readFileSync(f, 'utf8').replace(/&#(x?)([0-9a-f]+);/gi, (_, x, n) => String.fromCodePoint(parseInt(n, x ? 16 : 10)));
    for (const ch of t) {
      const c = ch.codePointAt(0);
      if (c < 0x1F000) continue;
      const bad = TOO_NEW.find(([a, b]) => c >= a && c <= b);
      assert.ok(!bad, `${path.relative(root, f)}: U+${c.toString(16).toUpperCase()} ${ch} is newer than Emoji 12.0`);
    }
  }
});

test('every team hangar taps through to its PM chat from the one link list', () => {
  const pm = require(path.join(www, 'pm-links.js'));
  const keys = [...page.matchAll(/<li class="hangar (?:live|reserved)" data-pm="([^"]+)"/g)].map((m) => m[1]);
  assert.equal(keys.length, hangars.filter((x) => !x.startsWith(' open')).length, 'a hangar has no data-pm');
  assert.deepEqual([...keys].sort(), Object.keys(pm.TEAMS).sort());
  assert.ok(page.includes('<script src="pm-links.js"></script>') && page.includes('href="pm-links.css"'));
  for (const [key, t] of Object.entries(pm.TEAMS)) {
    // Only real project links; never a thread or session id (those open archived threads).
    assert.ok(t.link === '' || pm.SHAPE.test(t.link), `${key}: ${t.link}`);
    assert.ok(!/thread=|cmsg_|session_/.test(t.link), key);
  }
  assert.equal(pm.pmFor('creative').href, 'https://claude.ai/code/project/chan_01FmXJmy8KCy4hAMGkMvgrFp');
  assert.ok(Object.keys(pm.TEAMS).every((k) => pm.pmFor(k).href), 'all 11 teams have a link (raven575 pasted them 12:57 UTC 11-20)');
  assert.match(pm.label({ ...pm.pmFor('marketing'), href: null }), /not pasted yet/);
  assert.equal(pm.pmFor('nobody'), null);
});

test('the deck and Team vCGE page carry the current tagline, not the retired one (HMLB-0082, 2026-11-25)', () => {
  const vcge = fs.readFileSync(path.join(www, 'teams', 'vcge', 'index.html'), 'utf8');
  for (const p of [page, vcge]) {
    assert.ok(p.includes('Scan a card once. Keep the person for good.'));
    assert.ok(!p.includes('Never Lose Contact'));
  }
});

test('text colours meet WCAG AA contrast (axe 2026-11-25: deck bay label, team mottos, Private tag)', () => {
  const css = fs.readFileSync(path.join(www, 'deck-art.css'), 'utf8');
  assert.match(css, /--yellow: #8A6700;/);
  assert.ok(page.includes('href="deck-art.css"'));
  const team = fs.readFileSync(path.join(www, 'teams', 'team.css'), 'utf8');
  assert.match(team, /\.motto \{[^}]*color-mix\(in srgb, var\(--tint\) 55%, var\(--ink\)\)/);
  assert.match(team, /prefers-color-scheme: dark\) \{ :root:not\(\[data-theme=light\]\) \.tag\.priv/);
  assert.match(team, /:root\[data-theme=dark\] \.tag\.priv/);   // the Herd switch's forced dark keeps the AA fix
});

test('Creative art (HQ-0398): hero with alt text, a portrait for every PM, every art file present and script-free', () => {
  assert.match(page, /<figure class="hero"><img src="hero.svg" alt="The Herd at the Flight Deck[^"]+"/);
  const pms = [...page.matchAll(/<p class="pm">(<img src="([a-z]+)\.svg" alt="")?/g)];
  assert.equal(pms.length, 11);
  for (const m of pms) assert.ok(m[2], 'a PM line without a portrait');
  for (const a of ['hero', 'bee', 'rhino', 'monkey', 'robot', 'giraffe']) {
    const svg = fs.readFileSync(path.join(www, a + '.svg'), 'utf8');
    assert.match(svg, /<title>/);
    assert.doesNotMatch(svg, /<script|<text|foreignObject|href="http/);   // xmlns is the only http:// allowed
  }
  const inst = fs.readFileSync(path.join(__dirname, '..', 'install', 'deck-pages-update.sh'), 'utf8');
  for (const f of ['deck-art.css', 'hero', 'giraffe']) assert.ok(inst.includes(f), f);
});

test('portal.js radio line is current and the installer ships portal.js (2026-11-25)', () => {
  const js = fs.readFileSync(path.join(www, 'portal.js'), 'utf8');
  assert.ok(js.includes('Waypoint is back and flies for Team eMail.'));
  assert.ok(!js.includes('Syntax and Waypoint are on vacation'));
  const inst = fs.readFileSync(path.join(__dirname, '..', 'install', 'deck-pages-update.sh'), 'utf8');
  assert.match(inst, /install -m 644 "\$HERE\/www\/portal\.js" "\$W\/portal\.js"/);
});

test('doorbell page: front page links it, one bell per team (PRs 76-86), ring workflow can only post reviews', () => {
  assert.ok(page.includes('href="doorbell/"'));
  const bell = fs.readFileSync(path.join(www, 'doorbell', 'index.html'), 'utf8');
  const prs = [...bell.matchAll(/vcge-lab\/pull\/(\d+)\/files/g)].map((m) => Number(m[1]));
  assert.deepEqual(prs, [76, 77, 78, 79, 80, 81, 82, 83, 84, 85, 86]);
  assert.match(bell, /script-src 'self'; connect-src 'none'/); assert.deepEqual([...bell.matchAll(/<script\b[^>]*>/gi)].map((m) => m[0]), ['<script src="/herd-theme.js">']);  // only the Herd light/dark switch (raven575 card 12-09)
  const wf = fs.readFileSync(path.join(__dirname, '..', '..', '.github', 'workflows', 'ring-bell.yml'), 'utf8');
  assert.match(wf, /permissions:\n  pull-requests: write\njobs:/);
  assert.doesNotMatch(wf, /contents: write/);
  assert.ok(!wf.split('run: |')[1].includes('${{'), 'inputs reach the script only through env');
  const opts = [...wf.matchAll(/\((\d+)\)"/g)].map((m) => Number(m[1]));
  assert.deepEqual(opts, prs);
});

test('installer ships and checks every www folder the front page links to (no 404 links, 2026-12-07)', () => {
  const inst = fs.readFileSync(path.join(__dirname, '..', 'install', 'deck-pages-update.sh'), 'utf8');
  const dirs = fs.readdirSync(www, { withFileTypes: true }).filter((d) => d.isDirectory()).map((d) => d.name);
  const linked = dirs.filter((d) => new RegExp(`href="${d}/`).test(page));
  assert.ok(linked.includes('doorbell'));
  for (const d of linked) assert.ok(inst.includes(`"$W/${d}`), `installer never copies www/${d}/`);
  assert.match(inst, /for p in [^\n]* \/doorbell\/ /);
});

test('Herd light/dark: every deck-bar page loads the shared theme after its own CSS; switch is remembered, same-site only', () => {
  const css = fs.readFileSync(path.join(www, 'herd-theme.css'), 'utf8');
  const js = fs.readFileSync(path.join(www, 'herd-theme.js'), 'utf8');
  assert.match(css, /--bg: light-dark\(#FAF4E4,/, 'cream for light');
  assert.match(css, /:root:root\[data-theme=dark\] \{ color-scheme: dark; \}/);
  assert.match(js, /localStorage\.getItem\(KEY\)/); assert.doesNotMatch(js, /fetch|XMLHttpRequest|https?:/, 'sends nothing anywhere');
  const bars = JSON.parse(fs.readFileSync(path.join(__dirname, '..', 'install', 'deckbar-pages.json'), 'utf8'));
  for (const [here, bar] of Object.entries(bars)) {
    assert.ok(bar.endsWith('<link rel="stylesheet" href="/herd-theme.css"><script src="/herd-theme.js"></script><!-- /deckbar -->'), here);
  }
  const inst = fs.readFileSync(path.join(__dirname, '..', 'install', 'deck-pages-update.sh'), 'utf8');
  assert.match(inst, /install -m 644 "\$HERE\/www\/herd-theme\.css"/); assert.match(inst, /install -m 644 "\$HERE\/www\/herd-theme\.js"/);
});
