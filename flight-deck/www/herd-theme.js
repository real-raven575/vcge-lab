/* Herd light/dark switch for every Flight Deck page (raven575 card tap, 05:25 UTC 2026-12-09: "remember it").
   Auto follows the device; Light and Dark are remembered in this browser (localStorage herd_theme) and
   follow raven575 to every page. Loaded by the deck bar right after it, so the theme is set before the page
   below it draws. Same-site file only; it sends nothing anywhere. */
(function () {
  var KEY = 'herd_theme', MODES = ['auto', 'light', 'dark'], root = document.documentElement;
  var WORDS = { auto: 'Auto', light: 'Light', dark: 'Dark' }, ICONS = { auto: '\u{1F313}', light: '☀️', dark: '\u{1F319}' };
  function read() { try { var v = localStorage.getItem(KEY); return MODES.indexOf(v) > 0 ? v : 'auto'; } catch (e) { return 'auto'; } }
  function apply(m) { if (m === 'auto') root.removeAttribute('data-theme'); else root.setAttribute('data-theme', m); }
  var mode = read();
  apply(mode);
  function label(b) {
    var plain = !document.querySelector('.deckbar .db-home span');   // the plain edition shows no emoji
    b.textContent = (plain ? '' : ICONS[mode] + ' ') + WORDS[mode];
    b.setAttribute('aria-label', 'Colour theme: ' + WORDS[mode] + '. Press to change.');
    b.title = 'Auto follows your device. Light and Dark stay on every Flight Deck page.';
  }
  function addSwitch() {
    var bar = document.querySelector('.deckbar');
    if (!bar || bar.querySelector('.db-theme')) return;
    var b = document.createElement('button');
    b.type = 'button'; b.className = 'db-theme'; label(b);
    b.addEventListener('click', function () {
      mode = MODES[(MODES.indexOf(mode) + 1) % MODES.length];
      try { if (mode === 'auto') localStorage.removeItem(KEY); else localStorage.setItem(KEY, mode); } catch (e) { /* private window: this page only */ }
      apply(mode); label(b);
    });
    bar.insertBefore(b, bar.querySelector('.db-here'));
  }
  if (document.querySelector('.deckbar')) addSwitch(); else document.addEventListener('DOMContentLoaded', addSwitch);
  window.addEventListener('storage', function (e) {   // another tab changed it
    if (e.key !== KEY) return; mode = read(); apply(mode);
    var b = document.querySelector('.deckbar .db-theme'); if (b) label(b);
  });
})();
