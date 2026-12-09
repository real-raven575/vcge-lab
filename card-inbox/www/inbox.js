/**
 * vCGE lab: the Card Inbox (🐘 Cornerstone, HQ). Lab only; never part of the app.
 *
 * One card, many angles. A zip, loose photos or a short clip goes in; every angle lands on the Card Shelf (ticked for
 * the Reading Room, the Darkroom and the Paint Shop), then this page runs ONE published build's own code on each angle
 * in this browser: MOD03 cardFinder.js + perspective.js (edges and crop), MOD04 ocrWorker.js (reading), MOD05
 * formMapper.js (lines to fields), and the Paint Shop's logoFinder.js (is there a logo). The right answers are typed
 * once per card and saved here and as the Reading Room's shared key "<card>__card", so both benches agree.
 * A clip's best frames are picked here (sharp, little glare) with the same kind of code the app would use, and sent back
 * as photos. "All angles voted" keeps the lines most angles agree on: the test of many angles against one good photo.
 */
import { scoreSample } from '../bench/bench.js';
import { FIELDS, fieldsRight } from '../bench/setrun.js';

const ROOT = typeof location === 'undefined' ? '/' : location.pathname.replace(/inbox\/.*$/, '');
const API = `${ROOT}inbox/api/`;
const SHELF = `${ROOT}shelf/api/`;
const BENCH = `${ROOT}bench/api/`;
const FINDER_MAX_SIDE = 1200;          // same as MOD03 cropEditor.js
const FRAMES_KEPT = 8;                 // a clip's best frames kept as photos
const FRAME_STEP = 0.1;                // seconds between frames looked at (10 a second)
const FRAME_GAP = 0.25;                // kept frames at least this far apart, so they differ
const SCORE_SIDE = 640;                // frames are scored on a copy this size
const FALLBACK_ROLES = [['name', 'Name'], ['jobTitle', 'Job title'], ['organization', 'Company'], ['phone', 'Phone'], ['phoneMobile', 'Mobile phone'],
    ['phoneFax', 'Fax'], ['email', 'Email'], ['website', 'Website / social'], ['street', 'Street'], ['cityStateZip', 'City / State / ZIP'], ['address', 'Whole address'], ['notes', 'Notes']];

const $ = (id) => document.getElementById(id);
const esc = (s) => String(s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const pct = (x) => (x == null ? '–' : `${Math.round(x * 100)}%`);
const norm = (s) => String(s || '').replace(/\s+/g, ' ').trim();

// ---- Pure helpers (tested in test/inbox.test.mjs) -----------------------------------------------------------------

/** Sharpness of a grey image (Uint8 array, w x h): the variance of the Laplacian. Blurry frames score low. */
export function sharpness(grey, w, h) {
    let sum = 0, sq = 0, n = 0;
    for (let y = 1; y < h - 1; y++) for (let x = 1; x < w - 1; x++) {
        const i = y * w + x;
        const v = 4 * grey[i] - grey[i - 1] - grey[i + 1] - grey[i - w] - grey[i + w];
        sum += v; sq += v * v; n++;
    }
    if (!n) return 0;
    const mean = sum / n;
    return sq / n - mean * mean;
}

/** Share of blown-out pixels (glare): grey at or above 250. */
export function glareShare(grey) {
    let n = 0;
    for (let i = 0; i < grey.length; i++) if (grey[i] >= 250) n++;
    return grey.length ? n / grey.length : 0;
}

/** RGBA pixels to grey (Rec. 601 weights). */
export function toGrey(rgba) {
    const g = new Uint8Array(rgba.length / 4);
    for (let i = 0, j = 0; j < g.length; i += 4, j++) g[j] = (rgba[i] * 299 + rgba[i + 1] * 587 + rgba[i + 2] * 114) / 1000;
    return g;
}

/** One frame's score: sharp is good, glare costs (a frame with a quarter blown out scores zero). */
export function frameScore(sharp, glare) { return sharp * Math.max(0, 1 - 4 * glare); }

/** The best n frames ({t, score}), at least gap seconds apart, returned in time order. */
export function pickFrames(frames, n = FRAMES_KEPT, gap = FRAME_GAP) {
    const kept = [];
    for (const f of [...frames].sort((a, b) => b.score - a.score)) {
        if (kept.length >= n) break;
        if (f.score > 0 && kept.every(k => Math.abs(k.t - f.t) >= gap)) kept.push(f);
    }
    return kept.sort((a, b) => a.t - b.t);
}

/** How alike two strings are, 0 to 1: one minus the edit distance over the longer length. */
export function likeness(a, b) {
    if (a === b) return 1;
    if (!a.length || !b.length) return 0;
    let prev = Array.from({ length: b.length + 1 }, (_, j) => j);
    for (let i = 1; i <= a.length; i++) {
        const row = [i];
        for (let j = 1; j <= b.length; j++) row[j] = Math.min(prev[j] + 1, row[j - 1] + 1, prev[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
        prev = row;
    }
    return 1 - prev[b.length] / Math.max(a.length, b.length);
}

// Two readings are the same line when at least this alike (ignoring case and spacing): one slip in four characters.
// Exact matching threw most lines away, because each angle misreads a letter or two (Card Inbox run, 2026-11-18).
export const VOTE_LIKENESS = 0.75;

/**
 * All angles voted: the lines that more than half of the angles that were read agree on (near-same text, ignoring case
 * and spacing, see VOTE_LIKENESS). Each kept line takes its most common spelling and role. reads = [[{text, role}, ...], ...] per angle.
 */
export function voteLines(reads) {
    const read = reads.filter(r => Array.isArray(r) && r.length);
    if (!read.length) return [];
    const groups = [];
    read.forEach((lines, angle) => {
        const voted = new Set();
        lines.forEach((l, at) => {
            const key = norm(l.text).toLowerCase();
            if (!key) return;
            let best = null, score = VOTE_LIKENESS;
            for (const g of groups) { const k = likeness(key, g.key); if (k >= score && !voted.has(g)) { best = g; score = k; } }
            if (!best) { best = { key, angles: 0, texts: new Map(), roles: new Map(), first: angle * 1000 + at }; groups.push(best); }
            voted.add(best);
            best.angles++;
            best.texts.set(norm(l.text), (best.texts.get(norm(l.text)) || 0) + 1);
            best.roles.set(l.role, (best.roles.get(l.role) || 0) + 1);
        });
    });
    const top = (m) => [...m.entries()].sort((a, b) => b[1] - a[1])[0][0];
    return groups.filter(g => g.angles * 2 > read.length).sort((a, b) => a.first - b.first)
        .map(g => ({ text: top(g.texts), role: top(g.roles), votes: g.angles, of: read.length }));
}

/** Best and weakest angle, and the average, from [{name, chars}] (chars null when not scored). */
export function angleSummary(scored) {
    const s = scored.filter(x => x.chars != null);
    if (!s.length) return null;
    const sorted = [...s].sort((a, b) => b.chars - a.chars);
    return { n: s.length, average: s.reduce((t, x) => t + x.chars, 0) / s.length, best: sorted[0], weakest: sorted[sorted.length - 1] };
}

// ---- Page state and service calls ---------------------------------------------------------------------------------

const state = { builds: [], build: null, modules: null, card: null, running: false, stop: false, roles: FALLBACK_ROLES };

async function call(url, options) {
    const r = await fetch(url, { cache: 'no-store', ...options });
    const body = await r.json().catch(() => ({}));
    if (!r.ok) throw new Error(body.error || `HTTP ${r.status}`);
    return body;
}
const api = (path, options) => call(API + path, options);
const putJson = (url, obj) => call(url, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(obj) });

function status(text) { $('status').textContent = text; }

async function loadBuilds() {
    const { builds, latest } = await call(`${BENCH}builds`);
    state.builds = builds.filter(b => b.source);
    const wanted = new URLSearchParams(location.search).get('build') || latest;
    const sel = $('inboxBuild');
    sel.replaceChildren(...state.builds.map(b => new Option(`${b.short}  ${b.subject.slice(0, 60)}`, b.short, false, b.short === wanted)));
    state.build = state.builds.find(b => b.short === sel.value) || state.builds[0] || null;
    sel.addEventListener('change', () => { const q = new URLSearchParams(location.search); q.set('build', sel.value); location.search = q; });
    $('inboxBuildNote').textContent = state.build ? `${state.build.date.slice(0, 16).replace('T', ' ')} UTC` : 'No build with published source yet.';
}

async function loadCards() {
    const { cards } = await api('cards');
    const list = $('cardList');
    if (!cards.length) { list.innerHTML = '<li class="empty">No cards yet. Drop a zip, photos or a clip above.</li>'; return; }
    const open = state.card && state.card.id;
    list.innerHTML = cards.map(c => {
        const mark = c.photos && c.done >= c.photos ? '✓' : c.done ? '✱' : '○';
        return `<li><button class="cardpick${c.id === open ? ' on' : ''}" data-id="${esc(c.id)}"><span class="mark">${mark}</span><b>${esc(c.name)}</b>`
            + `<span class="sub">${c.photos} angle${c.photos === 1 ? '' : 's'}${c.clips ? `, ${c.clips} clip${c.clips === 1 ? '' : 's'}` : ''}, ${c.done} run${c.hasTruth ? ', answers saved' : ''}</span></button></li>`;
    }).join('');
    list.querySelectorAll('.cardpick').forEach(b => b.addEventListener('click', () => openCard(b.dataset.id)));
}

// ---- Drop ---------------------------------------------------------------------------------------------------------

async function dropFiles(files) {
    const name = norm($('cardName').value);
    if (!name) { status('Give the card a nickname first (never a real person\'s name).'); $('cardName').focus(); return; }
    if (!files.length) return;
    const card = await api('card', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ name }) });
    let n = 0;
    const tally = { photo: 0, clip: 0, same: 0, skipped: 0 };
    for (const f of files) {
        n++;
        status(`Sending ${n} of ${files.length}: ${f.name}`);
        try {
            const got = await call(`${API}upload?id=${encodeURIComponent(card.id)}&name=${encodeURIComponent(f.name)}`, { method: 'PUT', body: f });
            for (const k of Object.keys(tally)) tally[k] += got[k] || 0;
        } catch (e) { status(`${f.name}: ${e.message}`); return; }
    }
    status(`In: ${tally.photo} photo${tally.photo === 1 ? '' : 's'}, ${tally.clip} clip${tally.clip === 1 ? '' : 's'}${tally.same ? `, ${tally.same} already there` : ''}${tally.skipped ? `, ${tally.skipped} other files skipped` : ''}.`);
    await loadCards();
    await openCard(card.id, { autoRun: true });
}

// ---- The build's own pipeline -------------------------------------------------------------------------------------

async function loadModules() {
    if (state.modules) return state.modules;
    if (!state.build) throw new Error('no build with published source');
    const b = `${ROOT}v/${state.build.short}/`;
    const base = document.createElement('base'); base.href = new URL(b, location.href).href; document.head.prepend(base);
    await new Promise((res, rej) => { const s = document.createElement('script'); s.src = `${b}src/vendor/tesseract/tesseract.min.js`; s.onload = res; s.onerror = () => rej(new Error('tesseract.min.js not found in this build')); document.head.append(s); });
    const [finder, persp, ocr, mapper, logo] = await Promise.all([
        import(`${b}src/modules/mod03-camera/cardFinder.js`), import(`${b}src/modules/mod03-camera/perspective.js`),
        import(`${b}src/modules/mod04-ocr/ocrWorker.js`), import(`${b}src/modules/mod05-form/formMapper.js`),
        import(`${ROOT}logo-bench/logoFinder.js`).catch(() => null)]);
    if (mapper.LINE_ROLES) state.roles = mapper.LINE_ROLES.filter(([r]) => r !== 'ignore');
    state.modules = { finder, persp, ocr, mapper: new mapper.ContactFormMapper(), logo };
    return state.modules;
}

function loadImage(url) {
    return new Promise((res, rej) => { const img = new Image(); img.onload = () => res(img); img.onerror = () => rej(new Error('photo failed to load')); img.src = url; });
}

/**
 * Colour experiment (lab only, ?variants=1 on the page): the same cropped card drawn five other ways, for cards whose
 * lettering the reader can't make out (light on colour, coloured ink). Each variant is a plain canvas the build reads
 * like any photo.
 */
export const VARIANTS = ['invert', 'red', 'green', 'blue', 'stretch', 'bands', 'lines'];
export function variantPixels(px, kind) {
    const out = new Uint8ClampedArray(px.length);
    let lo = 255, hi = 0;
    if (kind === 'stretch') for (let i = 0; i < px.length; i += 4) { const g = (px[i] * 299 + px[i + 1] * 587 + px[i + 2] * 114) / 1000; if (g < lo) lo = g; if (g > hi) hi = g; }
    const span = Math.max(1, hi - lo);
    for (let i = 0; i < px.length; i += 4) {
        const g = (px[i] * 299 + px[i + 1] * 587 + px[i + 2] * 114) / 1000;
        const v = kind === 'invert' ? 255 - g : kind === 'red' ? px[i] : kind === 'green' ? px[i + 1] : kind === 'blue' ? px[i + 2] : ((g - lo) * 255) / span;
        out[i] = out[i + 1] = out[i + 2] = v; out[i + 3] = 255;
    }
    return out;
}
/**
 * Multi-pass step C (raven575 12-09: "if it has to take multiple passes, then it needs to take multiple passes"; Bird
 * photo first). The reader likes letters 20-40 px tall and one background at a time, so a card is also read enlarged
 * ("big": the whole card at 2x) and in three overlapping bands, each enlarged 2x and read on its own ("bands"); the
 * bands' lines are joined top to bottom, a line read twice in an overlap kept once. Step B (each spot's own contrast)
 * was dropped: 0 of 28 tries passed on 12-09.
 */
export const BIG_SCALE = 2, BIG_MAX_SIDE = 3200;
export function bandRects(w, h) {
    const bh = Math.round(h * 0.45);
    return [0, 0.275, 0.55].map(f => ({ x: 0, y: Math.min(h - bh, Math.round(h * f)), w, h: bh }));
}
export function mergeBandLines(bands) {
    const seen = new Set(), out = [];
    for (const lines of bands) for (const l of lines || []) {
        const key = String((l && l.text) || l || '').replace(/\s+/g, ' ').trim().toLowerCase();
        if (!key || seen.has(key)) continue;
        seen.add(key); out.push(l);
    }
    return out;
}
/**
 * Strips cut at the card's real lines of text ("lines", raven575's tap 12-09 after bands passed 9 of 28 and big 0 of
 * 28). A row of text has many light-dark changes from left to right; plain background or a photo's soft shading has
 * few. Each pixel row gets that change count (grey steps over STEP), rows well above the card's quiet level are ink,
 * and touching ink rows (small gaps closed) make one text line. grey = one byte per pixel, w x h.
 */
export const ROW_STEP = 24, ROW_GAP = 2, MAX_TEXT_LINES = 14;
export function textRows(grey, w, h) {
    const energy = new Float64Array(h);
    for (let y = 0; y < h; y++) { let n = 0; const o = y * w; for (let x = 1; x < w; x++) if (Math.abs(grey[o + x] - grey[o + x - 1]) > ROW_STEP) n++; energy[y] = n / w; }
    const sorted = [...energy].sort((a, b) => a - b);
    const lo = sorted[Math.floor(h * 0.1)], hi = sorted[Math.min(h - 1, Math.floor(h * 0.95))];
    if (hi - lo < 0.01) return [];
    const cut = lo + (hi - lo) * 0.3, minH = Math.max(3, Math.round(h * 0.012));
    const rows = [];
    let start = -1, quiet = 0;
    for (let y = 0; y <= h; y++) {
        const ink = y < h && energy[y] > cut;
        if (ink) { if (start < 0) start = y; quiet = 0; continue; }
        if (start < 0) continue;
        if (++quiet <= ROW_GAP && y < h) continue;
        const end = y - quiet + 1;
        if (end - start >= minH) rows.push({ y0: start, y1: end });
        start = -1; quiet = 0;
    }
    return rows;
}
/**
 * Group text lines into strips of up to `per` lines, padded by half a line above and below, each with the scale that
 * makes its lines about TARGET_LINE_PX tall (never shrunk, at most 4x, longest side at most BIG_MAX_SIDE).
 */
export const TARGET_LINE_PX = 40;
export function lineStrips(rows, w, h, per = 2) {
    const out = [];
    for (let i = 0; i < rows.length; i += per) {
        const g = rows.slice(i, i + per), tall = Math.max(...g.map(r => r.y1 - r.y0));
        const pad = Math.round(tall * 0.5), y = Math.max(0, g[0].y0 - pad), y1 = Math.min(h, g[g.length - 1].y1 + pad);
        const scale = Math.max(1, Math.min(4, TARGET_LINE_PX / tall, BIG_MAX_SIDE / Math.max(w, y1 - y)));
        out.push({ x: 0, y, w, h: y1 - y, scale });
    }
    return out;
}
function enlarged(src, r) {
    const scale = r.scale || Math.min(BIG_SCALE, BIG_MAX_SIDE / Math.max(r.w, r.h));
    const c = document.createElement('canvas'); c.width = Math.round(r.w * scale); c.height = Math.round(r.h * scale);
    const ctx = c.getContext('2d'); ctx.imageSmoothingEnabled = true; ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(src, r.x, r.y, r.w, r.h, 0, 0, c.width, c.height);
    return c;
}

const TRY_VARIANTS = typeof location !== 'undefined' && new URLSearchParams(location.search).get('variants') === '1';

async function readVariants(shown, ocr, mapper) {
    const px = shown.getContext('2d').getImageData(0, 0, shown.width, shown.height).data, out = [];
    for (const kind of VARIANTS) {
        try {
            const scan = (canvas) => ocr.executeOCRScan(canvas.toDataURL('image/png'), { onStatus: () => {}, gate: false });
            let read;
            if (kind === 'big') read = await scan(enlarged(shown, { x: 0, y: 0, w: shown.width, h: shown.height }));
            else if (kind === 'bands' || kind === 'lines') {
                let rects = bandRects(shown.width, shown.height);
                if (kind === 'lines') {
                    const rows = textRows(toGrey(px), shown.width, shown.height);
                    // No clear lines, or so many that it's a photo's texture: fall back to fixed bands.
                    if (rows.length && rows.length <= MAX_TEXT_LINES) rects = lineStrips(rows, shown.width, shown.height);
                }
                const parts = [];
                for (const r of rects) parts.push(await scan(enlarged(shown, r)));
                const pass = parts.filter(p => !p.failedGate);
                read = { lines: mergeBandLines(parts.map(p => p.lines || [])), confidence: Math.round(parts.reduce((a, p) => a + (p.confidence || 0), 0) / parts.length),
                    failedGate: pass.length ? null : { readableWords: parts.reduce((a, p) => a + ((p.failedGate && p.failedGate.readableWords) || 0), 0) }, parts: rects.length };
            } else {
                const c = document.createElement('canvas'); c.width = shown.width; c.height = shown.height;
                c.getContext('2d').putImageData(new ImageData(variantPixels(px, kind), shown.width, shown.height), 0, 0);
                read = await scan(c);
            }
            const lines = mapper.classifyLines(read.lines && read.lines.length ? read.lines : read.text);
            mapper.buildFields(lines);
            out.push({ kind, confidence: read.confidence, passed: !read.failedGate, parts: read.parts, readableWords: read.failedGate ? read.failedGate.readableWords : null,
                lines: lines.map(l => ({ text: l.text, role: l.role, check: l.check || null })) });
        } catch (e) { out.push({ kind, error: (e && e.code) || 'error' }); }
    }
    return out;
}

/**
 * Would the app keep this reading? Since vCGE-Master fd6e9cc (11-20) the app keeps a low-confidence reading that has
 * OCR_CHECK_MIN_WORDS (10) or more readable words and marks every line to check; gate: false still hands it back as
 * failedGate. Builds without the export (before 11-20) reject it, so checkMin is then Infinity.
 */
export function appKeeps(failedGate, checkMin) {
    const min = Number.isFinite(checkMin) ? checkMin : Infinity;
    return !!failedGate && failedGate.readableWords >= min;
}

/** Edges, crop, read, map, logo: one angle through the build's code. Never throws; returns a result record. */
async function runAngle(photo) {
    const { finder, persp, ocr, mapper, logo } = state.modules;
    const r = { build: state.build.short, edges: false, outcome: 'read', error: null, ms: {}, lines: [], logo: null, confidence: null };
    let t = performance.now();
    try {
        const img = await loadImage(`${SHELF}photo?hash=${photo.hash}`);
        const full = document.createElement('canvas'); full.width = img.naturalWidth; full.height = img.naturalHeight;
        full.getContext('2d').drawImage(img, 0, 0);
        const scale = Math.min(1, FINDER_MAX_SIDE / Math.max(img.naturalWidth, img.naturalHeight));
        const small = document.createElement('canvas'); small.width = Math.max(1, Math.round(img.naturalWidth * scale)); small.height = Math.max(1, Math.round(img.naturalHeight * scale));
        const sctx = small.getContext('2d'); sctx.drawImage(img, 0, 0, small.width, small.height);
        const quad = finder.findCardQuad(sctx.getImageData(0, 0, small.width, small.height));
        r.ms.edges = Math.round(performance.now() - t);
        let shown = full;
        if (quad) {
            r.edges = true;
            const q = quad.map(p => ({ x: p.x / scale, y: p.y / scale }));
            const { width, height } = persp.quadOutputSize(q);
            const flat = persp.warpPerspective(full.getContext('2d').getImageData(0, 0, full.width, full.height), q, width, height);
            shown = document.createElement('canvas'); shown.width = width; shown.height = height;
            shown.getContext('2d').putImageData(new ImageData(flat.data, width, height), 0, 0);
        }
        t = performance.now();
        // gate: false asks builds that know it to hand back a reading the app would call unreadable, marked failedGate:
        // it still counts as unreadable here, but its lines are kept so the report can score what the check throws away.
        // Older builds ignore the option and reject as before.
        const read = await ocr.executeOCRScan(shown.toDataURL('image/png'), { onStatus: () => {}, gate: false });
        r.ms.read = Math.round(performance.now() - t);
        r.confidence = read.confidence;
        if (read.failedGate && appKeeps(read.failedGate, ocr.OCR_CHECK_MIN_WORDS)) {
            // The app keeps this reading (every line marked to check), so it counts as read here too.
            r.keptToCheck = read.failedGate;
        } else if (read.failedGate) {
            const g = read.failedGate;
            r.outcome = 'OCR_UNREADABLE';
            r.failedGate = g;
            r.error = `Image ${g.sharp ? 'sharp but its lettering could not be read' : 'too blurry or unclear to read'} (confidence ${g.confidence}, ${g.readableWords} readable words)`;
        }
        const lines = mapper.classifyLines(read.lines && read.lines.length ? read.lines : read.text);
        mapper.buildFields(lines);
        r.lines = lines.map(l => ({ text: l.text, role: l.role, check: l.check || null }));
        if (TRY_VARIANTS && read.failedGate) r.variants = await readVariants(shown, ocr, mapper);
        if (logo) {
            const px = shown.getContext('2d').getImageData(0, 0, shown.width, shown.height).data;
            const found = logo.findLogoCandidates(px, shown.width, shown.height, { textBoxes: logo.contactTextBoxes(read.lines || []), max: 1 });
            r.logo = found.length > 0;
        }
    } catch (e) {
        r.outcome = (e && e.code) || 'error';
        r.error = e && e.message ? e.message : String(e);
    }
    return r;
}

async function runCard(again = false) {
    if (state.running || !state.card) return;
    const todo = state.card.photos.filter(p => again || !state.card.results[p.hash] || state.card.results[p.hash].build !== state.build.short);
    if (!todo.length) { status('Every angle has been run with this build. Use Run again to repeat.'); return; }
    state.running = true; state.stop = false;
    $('runBtn').disabled = true; $('againBtn').disabled = true; $('stopBtn').disabled = false;
    try {
        status('Loading the build\'s reader…');
        await loadModules();
        let n = 0;
        for (const p of todo) {
            if (state.stop) { status(`Stopped: ${n} of ${todo.length} run; left: ${todo.length - n}.`); break; }
            status(`Running ${n + 1} of ${todo.length}; left: ${todo.length - n - 1}. ${p.name}`);
            setRowState(p.hash, '✱');
            const r = await runAngle(p);
            await putJson(`${API}result?id=${encodeURIComponent(state.card.id)}&hash=${p.hash}`, r);
            state.card.results[p.hash] = r;
            n++;
            renderAngles();
        }
        if (!state.stop) status(`Done: ${n} of ${todo.length} angles run with ${state.build.short}.`);
    } catch (e) {
        status(`Run failed: ${e.message}`);
    } finally {
        state.running = false;
        $('runBtn').disabled = false; $('againBtn').disabled = false; $('stopBtn').disabled = true;
        loadCards().catch(() => {});
    }
}

// ---- Clips: pick the best frames ----------------------------------------------------------------------------------

function seek(video, t) {
    return new Promise((res, rej) => {
        const done = () => { video.removeEventListener('seeked', done); res(); };
        video.addEventListener('seeked', done);
        video.addEventListener('error', () => rej(new Error('the browser cannot play this clip')), { once: true });
        video.currentTime = t;
    });
}

async function pickFromClip(clip) {
    const video = document.createElement('video');
    video.muted = true; video.playsInline = true; video.preload = 'auto';
    video.src = `${API}clip?id=${encodeURIComponent(state.card.id)}&hash=${clip.hash}`;
    await new Promise((res, rej) => { video.onloadeddata = res; video.onerror = () => rej(new Error('the browser cannot play this clip')); });
    const w = video.videoWidth, h = video.videoHeight;
    const k = Math.min(1, SCORE_SIDE / Math.max(w, h));
    const c = document.createElement('canvas'); c.width = Math.round(w * k); c.height = Math.round(h * k);
    const ctx = c.getContext('2d', { willReadFrequently: true });
    const frames = [];
    const total = Math.floor(video.duration / FRAME_STEP);
    for (let i = 0; i <= total; i++) {
        const t = Math.min(video.duration - 0.01, i * FRAME_STEP);
        await seek(video, t);
        ctx.drawImage(video, 0, 0, c.width, c.height);
        const grey = toGrey(ctx.getImageData(0, 0, c.width, c.height).data);
        const sharp = sharpness(grey, c.width, c.height), glare = glareShare(grey);
        frames.push({ t, sharp, glare, score: frameScore(sharp, glare) });
        status(`${clip.name}: looking at frame ${i + 1} of ${total + 1}`);
    }
    const kept = pickFrames(frames);
    const big = document.createElement('canvas'); big.width = w; big.height = h;
    let n = 0;
    for (const f of kept) {
        await seek(video, f.t);
        big.getContext('2d').drawImage(video, 0, 0);
        const blob = await new Promise(res => big.toBlob(res, 'image/jpeg', 0.92));
        const stem = clip.name.replace(/\.[^.]+$/, '').replace(/[^A-Za-z0-9._-]+/g, '-').slice(0, 40);
        const name = `${stem}-${String(Math.round(f.t * 1000)).padStart(5, '0')}ms.jpg`;
        await call(`${API}upload?id=${encodeURIComponent(state.card.id)}&name=${encodeURIComponent(name)}&from=${clip.hash}`, { method: 'PUT', body: blob });
        n++;
        status(`${clip.name}: kept ${n} of ${kept.length} frames`);
    }
    video.removeAttribute('src'); video.load();
    clip.picked = { looked: frames.length, kept: kept.map(f => ({ t: f.t, sharp: Math.round(f.sharp), glare: f.glare })), size: `${w}×${h}` };
    return clip.picked;
}

async function pickAllClips() {
    if (!state.card || !state.card.clips.length) return;
    $('pickBtn').disabled = true;
    try {
        for (const clip of state.card.clips) {
            if (state.card.photos.some(p => p.from === clip.hash)) continue;
            const got = await pickFromClip(clip);
            status(`${clip.name}: looked at ${got.looked} frames (${got.size}), kept the best ${got.kept.length}.`);
        }
        await openCard(state.card.id, { autoRun: true });
    } catch (e) {
        status(`Frame picking failed: ${e.message}`);
    } finally { $('pickBtn').disabled = false; }
}

// ---- One card -----------------------------------------------------------------------------------------------------

function truthOf(card) { return card.truth && card.truth.lines && card.truth.lines.length ? card.truth : null; }

function scoreOf(result) {
    const truth = truthOf(state.card);
    if (!truth || !result || result.outcome !== 'read') return null;
    return scoreSample({ set: 'inbox', name: '', outcome: 'read', lines: result.lines }, { ...truth, edgesOk: true, hadQuad: result.edges });
}

function setRowState(hash, mark) { const el = document.querySelector(`tr[data-hash="${hash}"] .state`); if (el) el.textContent = mark; }

function renderAngles() {
    const card = state.card;
    const yes = (v) => (v == null ? '<span class="na">–</span>' : v ? '<span class="yes">✓</span>' : '<span class="no">✗</span>');
    const rows = card.photos.map(p => {
        const r = card.results[p.hash];
        const s = scoreOf(r);
        const kind = p.kind === 'frame' ? '<span class="pill">frame</span>' : '';
        return `<tr data-hash="${p.hash}"><td class="state">${r ? (r.outcome === 'read' ? '✓' : '✗') : '○'}</td>`
            + `<td><img class="thumb" loading="lazy" alt="" src="${SHELF}thumb?hash=${p.hash}"></td><td>${esc(p.name)} ${kind}</td>`
            + `<td>${r ? yes(r.edges) : yes(null)}</td><td>${r ? `${r.lines.length} line${r.lines.length === 1 ? '' : 's'}` : '–'}</td>`
            + `<td class="num">${s ? pct(s.charAccuracy) : '–'}</td><td class="num">${s ? `${s.linesExact} of ${s.linesTotal}` : '–'}</td>`
            + `<td>${r ? yes(r.logo) : yes(null)}</td><td class="err">${r && r.error ? esc(r.error) : ''}</td></tr>`;
    }).join('');
    $('angleRows').innerHTML = rows || '<tr><td colspan="9" class="empty">No angles yet.</td></tr>';
    renderSummary();
}

function renderSummary() {
    const card = state.card;
    const results = card.photos.map(p => ({ p, r: card.results[p.hash] })).filter(x => x.r && x.r.outcome === 'read');
    const voted = voteLines(results.map(x => x.r.lines));
    state.voted = voted;
    const truth = truthOf(card);
    const parts = [];
    const ran = results.length, total = card.photos.length;
    parts.push(`<p><b>${ran} of ${total}</b> angles read${ran < total ? `; left: ${total - ran}` : ''}. Edges found on ${results.filter(x => x.r.edges).length}; a logo on ${results.filter(x => x.r.logo).length}.</p>`);
    if (truth) {
        const scored = results.map(x => ({ name: x.p.name, chars: scoreOf(x.r).charAccuracy, frame: x.p.kind === 'frame' }));
        const all = angleSummary(scored), photos = angleSummary(scored.filter(x => !x.frame)), frames = angleSummary(scored.filter(x => x.frame));
        const vs = voted.length ? scoreSample({ set: 'inbox', name: '', outcome: 'read', lines: voted }, { ...truth, edgesOk: true, hadQuad: true }) : null;
        const row = (label, a) => (a ? `<tr><td>${label}</td><td class="num">${a.n}</td><td class="num">${pct(a.average)}</td><td>${esc(a.best.name)} ${pct(a.best.chars)}</td><td>${esc(a.weakest.name)} ${pct(a.weakest.chars)}</td></tr>` : '');
        parts.push(`<div class="scroll"><table class="sum"><thead><tr><th>Characters right</th><th>Angles</th><th>Average</th><th>Best</th><th>Weakest</th></tr></thead><tbody>${row('Every angle', all)}${row('Photos', photos)}${row('Video frames', frames)}`
            + `${vs ? `<tr class="vote"><td>All angles voted</td><td class="num">${results.length}</td><td class="num">${pct(vs.charAccuracy)}</td><td colspan="2">${vs.linesExact} of ${vs.linesTotal} lines exact, ${vs.linesMissed} missed, ${vs.linesInvented} extra</td></tr>` : ''}</tbody></table></div>`);
        parts.push(fieldBoard(results.map(x => scoreOf(x.r)), vs, truth));
    } else if (ran) {
        parts.push('<p class="note">Type the right answers below (or fill them from the vote and fix them) and press Save to see scores.</p>');
    }
    $('summary').innerHTML = parts.join('');
}

// The per-field scoreboard (accuracy round 1, raven575's yes 2026-11-10): for each field the key has, how many angles
// got it right and whether the vote of all angles did. Field names only, never what the card says.
export function fieldTally(scores, voted, truth) {
    const per = scores.map(s => fieldsRight(s, truth)), vote = voted ? fieldsRight(voted, truth) : null;
    return Object.keys(FIELDS).filter(f => per.some(r => r[f] !== null) || (vote && vote[f] !== null))
        .map(f => ({ field: f, right: per.filter(r => r[f] === true).length, of: per.filter(r => r[f] !== null).length, vote: vote ? vote[f] : null }));
}

function fieldBoard(scores, voted, truth) {
    const tally = fieldTally(scores, voted, truth);
    if (!tally.length) return '';
    const mark = (v) => (v == null ? '<span class="na">–</span>' : v ? '<span class="yes">✓</span>' : '<span class="no">✗</span>');
    const rows = tally.map(t => `<tr><td>${esc(t.field)}</td><td class="num">${t.right} of ${t.of}</td><td class="num">${t.of ? pct(t.right / t.of) : '–'}</td><td>${mark(t.vote)}</td></tr>`).join('');
    const right = tally.filter(t => t.vote).length;
    return `<div class="scroll"><table class="sum"><thead><tr><th>Field</th><th>Angles right</th><th>Share</th><th>Vote right</th></tr></thead><tbody>${rows}</tbody></table></div>`
        + (voted ? `<p><b>${right} of ${tally.length}</b> fields right after the vote.</p>` : '');
}

function roleOptions(value) {
    return state.roles.map(([r, label]) => `<option value="${r}"${r === value ? ' selected' : ''}>${esc(label)}</option>`).join('');
}

function lineRow(l = { text: '', role: 'name' }) {
    const row = document.createElement('div');
    row.className = 'tline';
    row.innerHTML = `<input class="ttext" type="text" maxlength="200" value="${esc(l.text)}" aria-label="Line text"><select class="trole" aria-label="What it is">${roleOptions(l.role)}</select><button class="btn quiet tdel" type="button" aria-label="Remove this line">✕</button>`;
    row.querySelector('.tdel').addEventListener('click', () => row.remove());
    return row;
}

function renderTruth(lines) {
    const box = $('truthLines');
    box.replaceChildren(...(lines && lines.length ? lines : [{ text: '', role: 'name' }]).map(lineRow));
}

async function saveTruth() {
    const lines = Array.from(document.querySelectorAll('#truthLines .tline')).map(r => ({ text: norm(r.querySelector('.ttext').value), role: r.querySelector('.trole').value })).filter(l => l.text);
    if (!lines.length) { $('truthNote').textContent = 'Add at least one line.'; return; }
    try {
        state.card = await putJson(`${API}truth?id=${encodeURIComponent(state.card.id)}`, { lines });
        // The Reading Room's shared key for this card, so its "same card, every angle" table agrees with this page
        let bench = '';
        try { await putJson(`${BENCH}truth?set=business-cards&name=${encodeURIComponent(`${state.card.id}__card`)}`, { lines: state.card.truth.lines, edgesOk: true, hadQuad: false }); bench = ' and in the Reading Room'; }
        catch (e) { bench = ` (the Reading Room did not take it: ${e.message})`; }
        $('truthNote').textContent = `Saved here${bench}.`;
        renderAngles();
        loadCards().catch(() => {});
    } catch (e) { $('truthNote').textContent = `Not saved: ${e.message}`; }
}

async function openCard(id, { autoRun = false } = {}) {
    state.card = await api(`card?id=${encodeURIComponent(id)}`);
    $('cardPanel').hidden = false;
    $('cardTitle').textContent = state.card.name;
    $('clipNote').textContent = state.card.clips.length
        ? `${state.card.clips.length} clip${state.card.clips.length === 1 ? '' : 's'}: ${state.card.clips.map(c => `${c.name} (${(c.bytes / 1048576).toFixed(1)} MB${state.card.photos.some(p => p.from === c.hash) ? ', frames picked' : ''})`).join(', ')}`
        : '';
    $('pickBtn').hidden = !state.card.clips.length;
    renderAngles();
    renderTruth(truthOf(state.card) ? state.card.truth.lines : null);
    $('truthNote').textContent = truthOf(state.card) ? `Saved ${state.card.truth.at ? state.card.truth.at.slice(0, 16).replace('T', ' ') + ' UTC' : ''}.` : '';
    const q = new URLSearchParams(location.search); q.set('card', id); history.replaceState(null, '', `?${q}`);
    document.querySelectorAll('.cardpick').forEach(b => b.classList.toggle('on', b.dataset.id === id));
    if (autoRun) {
        if (state.card.clips.some(c => !state.card.photos.some(p => p.from === c.hash))) return pickAllClips();
        runCard();
    }
}

// ---- Boot ---------------------------------------------------------------------------------------------------------
if (typeof document !== 'undefined' && $('dropZone')) {
    const input = $('fileInput'), zone = $('dropZone');
    input.addEventListener('change', () => dropFiles(Array.from(input.files)).catch(e => status(e.message)).finally(() => { input.value = ''; }));
    zone.addEventListener('dragover', (e) => { e.preventDefault(); zone.classList.add('over'); });
    zone.addEventListener('dragleave', () => zone.classList.remove('over'));
    zone.addEventListener('drop', (e) => { e.preventDefault(); zone.classList.remove('over'); dropFiles(Array.from(e.dataTransfer.files)).catch(err => status(err.message)); });
    $('runBtn').addEventListener('click', () => runCard(false));
    $('againBtn').addEventListener('click', () => runCard(true));
    $('stopBtn').addEventListener('click', () => { state.stop = true; $('stopBtn').disabled = true; });
    $('pickBtn').addEventListener('click', pickAllClips);
    $('addLine').addEventListener('click', () => $('truthLines').append(lineRow()));
    $('fillVote').addEventListener('click', () => { if (state.voted && state.voted.length) renderTruth(state.voted); else $('truthNote').textContent = 'Run the angles first; the vote fills from what they read.'; });
    $('saveTruth').addEventListener('click', saveTruth);
    Promise.all([loadBuilds().catch(e => { $('inboxBuildNote').textContent = `The Reading Room's build list is not answering: ${e.message}`; }), loadCards()])
        .then(() => { const id = new URLSearchParams(location.search).get('card'); if (id) return openCard(id, { autoRun: true }); })
        .catch(e => status(`The inbox service is not answering: ${e.message}`));
}
