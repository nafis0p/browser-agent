// What the page itself needs from the browser:
//  1. Scrolling: whether the page (or a container inside it) is at the top, which decides if
//     pull to refresh may start, and whether the user scrolls down or up, which hides and shows the
//     toolbar of the app.
//  2. Suggestions under text fields, like Chrome: the options of a <datalist> (Firefox for Android
//     draws none) and the entries that were typed in the same field on this site before.
// It runs before content.js in the same page and offers window.__pageUiInit.

window.__pageUiInit = function (env) {
  var port = env.port;
  var isTop = env.isTop;
  var isActing = env.isActing;

  // ---------------------------------------------------------------- scrolling

  var wasAtTop = true;
  var innerScrolled = [];
  var barHidden = false;
  var anchorY = 0;
  var quietUntil = 0;
  var lastTouch = 0;

  function rootY() {
    return window.scrollY || (document.documentElement && document.documentElement.scrollTop) || 0;
  }

  // Containers inside the page that are scrolled down. Many sites scroll inside a container while
  // the page itself stays at the top, and a pull down there must scroll the container back up.
  function innerCount() {
    innerScrolled = innerScrolled.filter(function (e) { return e.isConnected && e.scrollTop > 2; });
    return innerScrolled.length;
  }

  function reportTop() {
    var atTop = rootY() <= 2 && innerCount() === 0;
    if (atTop !== wasAtTop) {
      wasAtTop = atTop;
      port.postMessage({ type: 'scroll', top: atTop });
    }
  }

  // The toolbar hides after a long scroll down and comes back after a short scroll up. Hiding it
  // changes the size of the page, which looks like a scroll too, so for a moment after every change
  // (and after every resize) the direction is not looked at. Scrolls that no finger caused (the
  // page resizing itself, sites restoring their position) never flip the bar either.
  function reportDirection(y) {
    var now = Date.now();
    if (now < quietUntil || now - lastTouch > 1500) {
      anchorY = y;
      return;
    }
    if (!barHidden) {
      if (y < anchorY) {
        anchorY = y;
      } else if (y - anchorY > 96 && y > 200) {
        barHidden = true;
        anchorY = y;
        quietUntil = now + 800;
        port.postMessage({ type: 'scrolldir', down: true });
      }
    } else if (y > anchorY) {
      anchorY = y;
    } else if (anchorY - y > 48 || y <= 2) {
      barHidden = false;
      anchorY = y;
      quietUntil = now + 800;
      port.postMessage({ type: 'scrolldir', down: false });
    }
  }

  if (isTop) {
    function noteTouch() { lastTouch = Date.now(); }
    window.addEventListener('touchstart', noteTouch, { capture: true, passive: true });
    window.addEventListener('touchmove', noteTouch, { capture: true, passive: true });
    window.addEventListener('touchend', noteTouch, { capture: true, passive: true });
    document.addEventListener('scroll', function (e) {
      var t = e.target;
      if (t && t.nodeType === 1 && t !== document.documentElement && t !== document.body) {
        // Scrolling inside a container: it counts for pull to refresh, never for the toolbar.
        if (t.scrollTop > 2 && innerScrolled.indexOf(t) < 0) innerScrolled.push(t);
        reportTop();
        return;
      }
      reportTop();
      reportDirection(rootY());
    }, { capture: true, passive: true });
    window.addEventListener('resize', function () {
      quietUntil = Date.now() + 700;
      anchorY = rootY();
    });
  }

  // ---------------------------------------------------------------- suggestions under text fields

  var incognito = false;
  try { incognito = !!browser.extension.inIncognitoContext; } catch (e) {}

  // Fields that must never be remembered.
  var NEVER = /pass|pwd|otp|cvv|cvc|cc-|card|iban|ssn|social|captcha|token|secret|2fa|verif|one[-_\s]*time|passcode|(^|[^a-z])code([^a-z]|$)|(^|[^a-z])pin([^a-z]|$)/i;

  var TEXT_TYPES = ['', 'text', 'search', 'email', 'tel', 'url'];

  function inputType(el) {
    return String(el.getAttribute('type') || '').toLowerCase();
  }

  // A field that can show the options of a datalist or its remembered entries.
  function suggestible(el) {
    if (!el || el.tagName !== 'INPUT' || el.readOnly || el.disabled) return false;
    if (el.list) return true;
    return TEXT_TYPES.indexOf(inputType(el)) >= 0;
  }

  function fieldName(el) {
    return String(el.getAttribute('name') || el.id || el.getAttribute('autocomplete') || inputType(el) || 'text').toLowerCase().slice(0, 60);
  }

  // Remembered entries are kept for text fields that do not say autocomplete=off, are not in a
  // login form and do not look like a code, a card or a secret.
  function historyAllowed(el) {
    if (incognito) return false;
    if (TEXT_TYPES.indexOf(inputType(el)) < 0) return false;
    if (String(el.getAttribute('autocomplete') || '').toLowerCase() === 'off') return false;
    if (NEVER.test(fieldName(el) + ' ' + (el.getAttribute('placeholder') || ''))) return false;
    if (el.form && el.form.querySelector('input[type=password]')) return false;
    return true;
  }

  function storeKey(el) {
    return 'fh:' + location.hostname + '|' + fieldName(el);
  }

  async function remember(el) {
    try {
      if (!suggestible(el) || !historyAllowed(el)) return;
      var v = String(el.value || '').trim();
      if (!v || v.length > 200) return;
      var key = storeKey(el);
      var got = await browser.storage.local.get(key);
      var list = got && got[key] ? got[key] : [];
      list = [v].concat(list.filter(function (x) { return x !== v; })).slice(0, 10);
      var o = {};
      o[key] = list;
      await browser.storage.local.set(o);
    } catch (e) {}
  }

  async function forget(el, text) {
    try {
      var key = storeKey(el);
      var got = await browser.storage.local.get(key);
      var list = (got && got[key] ? got[key] : []).filter(function (x) { return x !== text; });
      var o = {};
      o[key] = list;
      await browser.storage.local.set(o);
    } catch (e) {}
  }

  // The suggestions for a field: the options of its datalist, then what was typed here before.
  async function itemsFor(el) {
    var typed = String(el.value || '').toLowerCase();
    var out = [];
    var seen = {};
    function add(text, label, kind) {
      var k = text.toLowerCase();
      if (!text || seen[k] || k === typed) return;
      seen[k] = true;
      out.push({ text: text, label: label, kind: kind });
    }
    if (el.list) {
      var opts = el.list.options || [];
      for (var i = 0; i < opts.length && out.length < 12; i++) {
        var o = opts[i];
        if (o.disabled) continue;
        var val = String(o.value || '');
        var lab = String(o.label || o.textContent || '').trim();
        if (!typed || val.toLowerCase().indexOf(typed) >= 0 || lab.toLowerCase().indexOf(typed) >= 0) {
          add(val, lab === val ? '' : lab, 'list');
        }
      }
    }
    if (historyAllowed(el)) {
      try {
        var key = storeKey(el);
        var got = await browser.storage.local.get(key);
        var list = got && got[key] ? got[key] : [];
        for (var j = 0; j < list.length && out.length < 12; j++) {
          if (!typed || list[j].toLowerCase().indexOf(typed) >= 0) add(list[j], '', 'history');
        }
      } catch (e) {}
    }
    return out;
  }

  var host = null;
  var box = null;
  var current = null;

  function ensureBox() {
    if (host) return;
    host = document.createElement('div');
    host.style.cssText = 'all:initial;position:fixed;z-index:2147483646;display:none;';
    var root = host.attachShadow({ mode: 'closed' });
    var style = document.createElement('style');
    style.textContent =
      '.box{font:14px system-ui,sans-serif;background:#fff;color:#111;border:1px solid #bbb;border-radius:8px;box-shadow:0 4px 14px rgba(0,0,0,.3);overflow-x:hidden;overflow-y:auto;max-height:240px}' +
      '.row{display:flex;align-items:center;gap:8px;padding:11px 12px;border-bottom:1px solid #eee}' +
      '.row:last-child{border-bottom:0}' +
      '.t{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}' +
      '.l{color:#666;font-size:12px;max-width:40%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}' +
      '.x{color:#888;padding:0 6px;font-size:15px}' +
      '@media (prefers-color-scheme:dark){.box{background:#2b2b33;color:#eee;border-color:#555}.row{border-color:#444}.l{color:#aaa}}';
    box = document.createElement('div');
    box.className = 'box';
    // A tap on the list must not take the focus away from the field.
    box.addEventListener('pointerdown', function (e) { e.preventDefault(); }, true);
    root.appendChild(style);
    root.appendChild(box);
  }

  function hideBox() {
    if (host) host.style.display = 'none';
  }

  function placeBox() {
    if (!host || !current || host.style.display === 'none') return;
    var r = current.getBoundingClientRect();
    if (r.bottom < 0 || r.top > window.innerHeight) {
      hideBox();
      return;
    }
    var width = Math.max(r.width, 180);
    box.style.width = width + 'px';
    var left = Math.min(Math.max(r.left, 4), Math.max(4, window.innerWidth - width - 4));
    var h = box.getBoundingClientRect().height;
    var top = r.bottom + 2;
    if (top + h > window.innerHeight && r.top - h - 2 > 0) top = r.top - h - 2;
    host.style.left = left + 'px';
    host.style.top = top + 'px';
  }

  function pick(el, text) {
    hideBox();
    el.focus();
    el.value = text;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }

  async function refresh(el) {
    var items = await itemsFor(el);
    if (current !== el || document.activeElement !== el) return;
    if (!items.length) {
      hideBox();
      return;
    }
    ensureBox();
    box.textContent = '';
    items.forEach(function (it) {
      var row = document.createElement('div');
      row.className = 'row';
      var t = document.createElement('span');
      t.className = 't';
      t.textContent = it.text;
      row.appendChild(t);
      if (it.label) {
        var l = document.createElement('span');
        l.className = 'l';
        l.textContent = it.label;
        row.appendChild(l);
      }
      if (it.kind === 'history') {
        var x = document.createElement('span');
        x.className = 'x';
        x.textContent = '\u2715';
        x.addEventListener('click', function (e) {
          e.preventDefault();
          e.stopPropagation();
          forget(el, it.text);
          hideBox();
        }, true);
        row.appendChild(x);
      }
      row.addEventListener('click', function () { pick(el, it.text); }, true);
      box.appendChild(row);
    });
    var parent = document.fullscreenElement || document.documentElement;
    if (host.parentNode !== parent) parent.appendChild(host);
    host.style.display = 'block';
    placeBox();
  }

  document.addEventListener('focusin', function (e) {
    var el = e.target;
    if (isActing() || !suggestible(el)) {
      current = null;
      hideBox();
      return;
    }
    current = el;
    refresh(el);
  }, true);

  document.addEventListener('input', function (e) {
    if (e.isTrusted && e.target === current) refresh(current);
  }, true);

  document.addEventListener('focusout', function () {
    setTimeout(function () {
      if (document.activeElement !== current) hideBox();
    }, 200);
  }, true);

  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape') hideBox();
  }, true);

  document.addEventListener('scroll', placeBox, { capture: true, passive: true });
  window.addEventListener('resize', placeBox);

  // What the user typed is remembered when the field is left or the form is sent.
  document.addEventListener('change', function (e) {
    if (e.isTrusted) remember(e.target);
  }, true);
  document.addEventListener('submit', function (e) {
    if (!e.isTrusted || !e.target || !e.target.querySelectorAll) return;
    var fields = e.target.querySelectorAll('input');
    for (var i = 0; i < fields.length; i++) remember(fields[i]);
  }, true);

  return {};
};
