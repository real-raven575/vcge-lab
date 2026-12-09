// Unit tests for the Card Inbox page's pure helpers (frame picking and the angle vote). Made-up text only.
// Run: node --test card-inbox/test/inbox.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { cpSync, mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

// The page imports ../bench/bench.js as it sits on the lab (www/inbox beside www/bench), so test it laid out that way.
const repo = fileURLToPath(new URL('../../', import.meta.url));
const lab = mkdtempSync(join(tmpdir(), 'inbox-test-'));
cpSync(join(repo, 'bench/www'), join(lab, 'bench'), { recursive: true });
cpSync(join(repo, 'card-inbox/www'), join(lab, 'inbox'), { recursive: true });
process.on('exit', () => rmSync(lab, { recursive: true, force: true }));
const { sharpness, glareShare, toGrey, frameScore, pickFrames, voteLines, likeness, angleSummary, fieldTally, variantPixels, VARIANTS, appKeeps, localInk } = await import(pathToFileURL(join(lab, 'inbox/inbox.js')).href);
const { scoreSample } = await import(pathToFileURL(join(lab, 'bench/bench.js')).href);

const W = 32, H = 32;
const stripes = (blur) => { const g = new Uint8Array(W * H); for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) g[y * W + x] = blur ? 128 + (x % 8 < 4 ? 10 : -10) : (x % 2 ? 230 : 20); return g; };

test('sharp edges score higher than soft ones; a flat grey scores zero', () => {
    assert.ok(sharpness(stripes(false), W, H) > sharpness(stripes(true), W, H) * 10);
    assert.equal(sharpness(new Uint8Array(W * H).fill(90), W, H), 0);
});

test('glare is the share of blown-out pixels, and costs the frame its score', () => {
    const g = new Uint8Array(100).fill(100); g.fill(255, 0, 10);
    assert.equal(glareShare(g), 0.1);
    assert.equal(frameScore(1000, 0), 1000);
    assert.equal(frameScore(1000, 0.1), 600);
    assert.equal(frameScore(1000, 0.3), 0, 'a frame with a quarter or more blown out is never kept');
});

test('toGrey weighs green most, like the eye', () => {
    assert.deepEqual(Array.from(toGrey(new Uint8ClampedArray([255, 0, 0, 255, 0, 255, 0, 255, 0, 0, 255, 255]))), [76, 149, 29]);
});

test('pickFrames keeps the best frames, spaced apart, in time order', () => {
    const frames = Array.from({ length: 50 }, (_, i) => ({ t: i * 0.1, score: i === 20 || i === 21 ? 100 : i }));
    const kept = pickFrames(frames, 3, 0.25);
    assert.deepEqual(kept.map(f => Math.round(f.t * 10)), [20, 46, 49]);
    assert.ok(kept.every((f, i) => i === 0 || f.t - kept[i - 1].t >= 0.25 - 1e-9));
    assert.equal(pickFrames([{ t: 0, score: 0 }]).length, 0, 'zero-score frames are never kept');
});

test('voteLines keeps lines most angles agree on (one slip allowed), with the usual spelling and role', () => {
    const a = [{ text: 'Velmar Studio', role: 'organization' }, { text: 'Kalo Renmi', role: 'name' }, { text: '555-0123', role: 'phone' }];
    const b = [{ text: 'Velmar  Studio', role: 'organization' }, { text: 'Kal0 Renmi', role: 'name' }, { text: '555-0123', role: 'phone' }];
    const c = [{ text: 'velmar studio', role: 'name' }, { text: 'Kalo Renmi', role: 'name' }, { text: 'noise', role: 'notes' }];
    const v = voteLines([a, b, c, []]);
    assert.deepEqual(v.map(l => [l.text, l.role, l.votes]), [['Velmar Studio', 'organization', 3], ['Kalo Renmi', 'name', 3], ['555-0123', 'phone', 2]]);
    assert.ok(v.every(l => l.of === 3), 'an angle that read nothing does not vote');
    assert.deepEqual(voteLines([]), []);
});

test('voteLines: two angles that each slip a letter still keep the line; different lines stay apart', () => {
    const v = voteLines([[{ text: 'hello@velmar.studio', role: 'email' }, { text: '555-0123', role: 'phone' }], [{ text: 'hell0@velmar.studio', role: 'email' }, { text: '555-O123', role: 'phone' }]]);
    assert.deepEqual(v.map(l => [l.role, l.votes]), [['email', 2], ['phone', 2]]);
    const apart = voteLines([[{ text: 'Velmar Studio', role: 'organization' }], [{ text: 'Kalo Renmi', role: 'name' }]]);
    assert.equal(apart.length, 0, 'unlike lines do not merge');
    assert.equal(likeness('abcd', 'abcd'), 1); assert.equal(likeness('abcd', 'abce'), 0.75); assert.equal(likeness('', 'a'), 0);
});

test('colour variants: white on blue becomes dark on light when inverted; the blue channel keeps the light text light', () => {
    const px = new Uint8ClampedArray([255, 255, 255, 255, 20, 40, 160, 255]);   // a white pixel, then a blue one
    const inv = variantPixels(px, 'invert'), blue = variantPixels(px, 'blue'), st = variantPixels(px, 'stretch');
    assert.ok(inv[0] < 10 && inv[4] > 200, 'inverted: the white text goes dark, the blue ground light');
    assert.ok(blue[0] === 255 && blue[4] === 160);
    assert.ok(st[0] === 255 && st[4] === 0, 'stretch spreads the two greys to black and white');
    assert.ok(inv[3] === 255 && VARIANTS.length === 6);
});

test('angleSummary names the best and weakest angle', () => {
    const s = angleSummary([{ name: 'a', chars: 0.9 }, { name: 'b', chars: 0.5 }, { name: 'c', chars: null }]);
    assert.equal(s.n, 2); assert.equal(s.best.name, 'a'); assert.equal(s.weakest.name, 'b'); assert.ok(Math.abs(s.average - 0.7) < 1e-9);
    assert.equal(angleSummary([]), null);
});

test('fieldTally counts, per field the key has, the angles that got it right and whether the vote did', () => {
    const truth = { lines: [{ text: 'Kalo Renmi', role: 'name' }, { text: '555-0123', role: 'phone' }, { text: 'kalo@velmar.test', role: 'email' }] };
    const score = (lines) => scoreSample({ set: 'inbox', name: '', outcome: 'read', lines: lines.map(([text, role]) => ({ text, role })) }, { ...truth, edgesOk: true, hadQuad: true });
    const a = score([['Kalo Renmi', 'name'], ['555-0123', 'phoneMobile'], ['kalo@velmar.test', 'email']]);
    const b = score([['Kal0 Renmi', 'name'], ['555-0128', 'phone'], ['Kalo@Velmar.test', 'email']]);
    const t = fieldTally([a, b], a, truth);
    assert.deepEqual(t.map(x => [x.field, x.right, x.of, x.vote]), [['name', 1, 2, true], ['phone', 1, 2, true], ['email', 2, 2, true]]);
    assert.deepEqual(fieldTally([b], null, truth).map(x => x.vote), [null, null, null]);
});

test('the inbox counts a reading as read when the app keeps it (10+ readable words), not when the app rejects it', () => {
    assert.equal(appKeeps({ confidence: 41, readableWords: 12, sharp: true }, 10), true);
    assert.equal(appKeeps({ confidence: 41, readableWords: 10, sharp: false }, 10), true);
    assert.equal(appKeeps({ confidence: 41, readableWords: 9, sharp: true }, 10), false);
    assert.equal(appKeeps(null, 10), false);
    // a build from before 11-20 has no OCR_CHECK_MIN_WORDS export: it rejects, so the inbox does too
    assert.equal(appKeeps({ confidence: 41, readableWords: 30, sharp: true }, undefined), false);
});

test('the report counts saved readings the app keeps as read (made-up card)', async () => {
    const { execFileSync } = await import('node:child_process');
    const { mkdirSync, writeFileSync } = await import('node:fs');
    const inbox = mkdtempSync(join(tmpdir(), 'inbox-report-'));
    process.on('exit', () => rmSync(inbox, { recursive: true, force: true }));
    mkdirSync(join(inbox, 'cards', 'c1'), { recursive: true });
    const lines = [{ text: 'Pat Example', role: 'name' }, { text: '555-0101', role: 'phone' }];
    const res = (extra) => ({ build: 'abc1234', edges: true, lines, ...extra });
    writeFileSync(join(inbox, 'cards', 'c1', 'card.json'), JSON.stringify({
        name: 'made-up', photos: [{ hash: 'a', name: 'a.jpg' }, { hash: 'b', name: 'b.jpg' }, { hash: 'c', name: 'c.jpg' }],
        truth: { lines: [{ text: 'Pat Example', role: 'name' }, { text: '555-0101', role: 'phone' }] },
        results: {
            a: res({ outcome: 'read' }),
            b: res({ outcome: 'OCR_UNREADABLE', failedGate: { confidence: 40, readableWords: 12, sharp: true }, error: 'x' }),
            c: res({ outcome: 'OCR_UNREADABLE', failedGate: { confidence: 30, readableWords: 4, sharp: true }, error: 'x' }),
        },
    }));
    const out = execFileSync(process.execPath, [join(repo, 'card-inbox/report/inbox-report.mjs'), inbox, lab], { encoding: 'utf8' });
    const row = out.split('\n').find(l => l.startsWith('made-up'));
    assert.match(row, /^made-up\s+3\s+2\s/);           // 3 angles, 2 read (one kept to check)
    assert.match(out, /marks every line to check \(10\+ readable words, low confidence\): 1/);
    assert.match(out, /made-up: 1 OCR_UNREADABLE/);       // the 4-word reading is still turned away
});

test('localInk lifts low-contrast coloured letters off a similar background, each spot on its own channel (made-up)', () => {
    // Left half: light blue letters on mid blue (differ in red only); right half: dark green on green (differ in green).
    const w = 120, h = 40, px = new Uint8ClampedArray(w * h * 4);
    const stroke = (x, y) => (x % 12 === 3 || x % 12 === 4) && y > 10 && y < 30;
    for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
        const i = (y * w + x) * 4, left = x < 60, on = stroke(x, y);
        const c = left ? (on ? [150, 120, 200] : [110, 120, 200]) : (on ? [60, 90, 60] : [60, 130, 60]);
        px[i] = c[0]; px[i + 1] = c[1]; px[i + 2] = c[2]; px[i + 3] = 255;
    }
    const out = localInk(px, w, h, { win: 15 });
    const at = (x, y) => out[(y * w + x) * 4];
    assert.equal(at(15, 20), 0);    // a left stroke is ink
    assert.equal(at(75, 20), 0);    // a right stroke is ink
    assert.equal(at(20, 20), 255);  // background between strokes is paper
    assert.equal(at(80, 20), 255);
    assert.equal(at(30, 2), 255);   // flat band above the letters is paper
    assert.equal(out[3], 255);
});
