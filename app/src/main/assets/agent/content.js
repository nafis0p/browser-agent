(function () {
  if (window.__agentBridge) return;
  window.__agentBridge = true;

  var SEL = 'a[href],button,input:not([type=hidden]),select,textarea,summary,[role=button],[role=link],[role=checkbox],[role=radio],[role=tab],[role=menuitem],[role=switch],[role=combobox],[role=option],[contenteditable]:not([contenteditable=false]),[onclick]';
  var MAX = 200;
  var isTop = window === window.top;
  var port = browser.runtime.connectNative('browser');
  var acting = false; // true while the agent itself is acting (its events are not "user" events)

  // ---------------------------------------------------------------- background playback
  // With background playback on, sites are told the page is still visible. Many players (YouTube
  // for example) pause their media when the Page Visibility API reports hidden, which happens when
  // the browser is left or another tab is shown. With the setting off the real visibility is kept.
  var backgroundPlaybackOn = true;
  var backgroundPatched = false;
  var pageDocument = document;
  try { if (document.wrappedJSObject) pageDocument = document.wrappedJSObject; } catch (e) {}

  function applyBackgroundPlayback(on) {
    backgroundPlaybackOn = !!on;
    if (!pageDocument) return;
    try {
      if (backgroundPlaybackOn) {
        if (!backgroundPatched) {
          Object.defineProperties(pageDocument, {
            hidden: { configurable: true, value: false },
            visibilityState: { configurable: true, value: 'visible' },
          });
          backgroundPatched = true;
        }
      } else if (backgroundPatched) {
        try { delete pageDocument.hidden; } catch (e) {}
        try { delete pageDocument.visibilityState; } catch (e) {}
        backgroundPatched = false;
      }
    } catch (e) {}
  }

  function stopHiddenEvent(e) {
    if (backgroundPlaybackOn) e.stopImmediatePropagation();
  }
  window.addEventListener('visibilitychange', stopHiddenEvent, true);
  window.addEventListener('webkitvisibilitychange', stopHiddenEvent, true);
  applyBackgroundPlayback(true);

  // Fields that hold personal data: their values are never sent to the AI.
  var SENS = new RegExp('pass|pwd|pin|otp|cvv|cvc|card|cc-|iban|account|ssn|social|e-?mail|phone|tel|mobile|address|street|zip|postal|billing|birth|dob|user|login|first-?name|last-?name|full-?name|surname', 'i');

  function sensitive(el) {
    var type = (el.getAttribute('type') || '').toLowerCase();
    if (type === 'password' || type === 'email' || type === 'tel') return true;
    var hay = [el.getAttribute('autocomplete'), el.getAttribute('name'), el.id, el.getAttribute('placeholder'), el.getAttribute('aria-label')].join(' ');
    return SENS.test(hay);
  }

  function clean(t, max) {
    t = String(t == null ? '' : t).replace(/\s+/g, ' ').trim();
    return t.length > max ? t.slice(0, max) + '...' : t;
  }

  // Videos: the Ask AI button and the captions. The code is in video.js, which runs before this file.
  var video = null;
  try {
    if (window.__videoInit) video = window.__videoInit({ port: port, isTop: isTop, clean: clean });
  } catch (e) {}

  // Reader mode. The code is in reader.js, which runs before this file.
  var reader = null;
  try {
    if (window.__readerInit) reader = window.__readerInit({ port: port, isTop: isTop, clean: clean });
  } catch (e) {}

  // Scrolling (pull to refresh, hiding the toolbar) and the suggestions under text fields. The
  // code is in pageui.js, which runs before this file.
  try {
    if (window.__pageUiInit) window.__pageUiInit({ port: port, isTop: isTop, isActing: function () { return acting; } });
  } catch (e) {}

  // Content scripts can see closed shadow roots in Firefox.
  function shadowOf(el) {
    return el.openOrClosedShadowRoot || el.shadowRoot || null;
  }

  function visible(el) {
    var r = el.getBoundingClientRect();
    if (r.width === 0 || r.height === 0) return false;
    var s = window.getComputedStyle(el);
    return !(s.visibility === 'hidden' || s.display === 'none' || parseFloat(s.opacity) === 0);
  }

  function labelOf(el) {
    var a = el.getAttribute('aria-label');
    if (a) return a;
    if (el.labels && el.labels.length) return el.labels[0].innerText;
    var lb = el.getAttribute('aria-labelledby');
    if (lb) {
      var ref = document.getElementById(lb.split(' ')[0]);
      if (ref) return ref.innerText;
    }
    return el.getAttribute('placeholder') || el.getAttribute('title') || el.getAttribute('name') || '';
  }

  function collect(root, acc) {
    var olds = root.querySelectorAll('[data-agent-id]');
    for (var k = 0; k < olds.length; k++) olds[k].removeAttribute('data-agent-id');
    var els = root.querySelectorAll(SEL);
    for (var i = 0; i < els.length; i++) acc.push(els[i]);
    var all = root.querySelectorAll('*');
    for (var j = 0; j < all.length; j++) {
      var sr = shadowOf(all[j]);
      if (sr) collect(sr, acc);
    }
  }

  // prefix is '' for the top frame and 'f1', 'f2', ... for sub-frames, so ids are unique.
  function snapshot(prefix) {
    var acc = [];
    collect(document, acc);
    var items = [];
    var truncated = false;
    for (var n = 0; n < acc.length; n++) {
      var el = acc[n];
      if (!visible(el)) continue;
      if (items.length >= MAX) { truncated = true; break; }
      var id = prefix + 'e' + (items.length + 1);
      el.setAttribute('data-agent-id', id);
      var tag = el.tagName.toLowerCase();
      var type = (el.getAttribute('type') || '').toLowerCase();
      var role = el.getAttribute('role') || (tag === 'input' ? 'input:' + (type || 'text') : tag);
      var item = { id: id, role: role, label: clean(labelOf(el) || el.innerText || el.value, 80) };
      if (tag === 'input' || tag === 'textarea') {
        if (type !== 'checkbox' && type !== 'radio' && type !== 'submit' && type !== 'button') {
          item.value = sensitive(el) ? (el.value ? '(set)' : '') : clean(el.value, 80);
        }
      }
      if (tag === 'input' && (type === 'checkbox' || type === 'radio')) item.checked = !!el.checked;
      else if (el.getAttribute('aria-checked')) item.checked = el.getAttribute('aria-checked') === 'true';
      if (tag === 'select') {
        var opts = [];
        for (var o = 0; o < el.options.length && o < 20; o++) opts.push(clean(el.options[o].text, 40));
        item.options = opts;
        item.value = el.selectedIndex >= 0 ? clean(el.options[el.selectedIndex].text, 40) : '';
      }
      if (tag === 'a') item.href = clean(el.getAttribute('href'), 80);
      if (el.disabled) item.disabled = true;
      if (isTop) {
        var rect = el.getBoundingClientRect();
        if (rect.bottom < 0 || rect.top > (window.innerHeight || 0)) item.off = true;
      }
      items.push(item);
    }
    var out = { url: location.href, elements: items, truncated: truncated };
    if (isTop) {
      var body = document.body;
      out.title = document.title;
      out.scrollY = Math.round(window.scrollY);
      out.scrollMax = Math.max(0, Math.round((document.documentElement ? document.documentElement.scrollHeight : 0) - window.innerHeight));
      out.text = clean(body ? body.innerText : '', 3500);
    }
    return out;
  }

  function find(id, root) {
    var el = root.querySelector('[data-agent-id=' + id + ']');
    if (el) return el;
    var all = root.querySelectorAll('*');
    for (var i = 0; i < all.length; i++) {
      var sr = shadowOf(all[i]);
      if (sr) {
        var f = find(id, sr);
        if (f) return f;
      }
    }
    return null;
  }

  function res(ok, msg) { return { ok: ok, msg: msg }; }

  function act(op, id, arg) {
    if (op === 'scroll') {
      var h = window.innerHeight * 0.8;
      if (arg === 'up') window.scrollBy(0, -h);
      else if (arg === 'top') window.scrollTo(0, 0);
      else if (arg === 'bottom') window.scrollTo(0, document.documentElement.scrollHeight);
      else window.scrollBy(0, h);
      return res(true, 'scrolled ' + arg);
    }
    var el = find(id, document);
    if (!el) return res(false, 'Element ' + id + ' not found. Ids change after the page updates; use ids from the latest snapshot.');
    el.scrollIntoView({ block: 'center', inline: 'center' });
    var tag = el.tagName;

    if (op === 'click') {
      var a = el.closest ? el.closest('a') : null;
      if (a && a.target === '_blank') a.target = '_self';
      el.click();
      return res(true, 'clicked ' + id);
    }

    if (op === 'fill') {
      el.focus();
      if (tag === 'INPUT' || tag === 'TEXTAREA') {
        el.value = arg;
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
      } else if (el.isContentEditable) {
        el.textContent = arg;
        el.dispatchEvent(new Event('input', { bubbles: true }));
      } else {
        return res(false, id + ' is not a text field');
      }
      return res(true, 'filled ' + id);
    }

    if (op === 'select') {
      if (tag !== 'SELECT') return res(false, id + ' is not a select');
      var want = String(arg).toLowerCase();
      var idx = -1;
      for (var i = 0; i < el.options.length; i++) {
        var opt = el.options[i];
        if (opt.text.trim().toLowerCase() === want || opt.value.toLowerCase() === want) { idx = i; break; }
      }
      if (idx < 0) {
        for (var j = 0; j < el.options.length; j++) {
          if (el.options[j].text.toLowerCase().indexOf(want) >= 0) { idx = j; break; }
        }
      }
      if (idx < 0) return res(false, 'No option matching ' + arg);
      el.selectedIndex = idx;
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
      return res(true, 'selected ' + el.options[idx].text);
    }

    if (op === 'enter') {
      var init = { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true };
      el.focus();
      var notPrevented = el.dispatchEvent(new KeyboardEvent('keydown', init));
      el.dispatchEvent(new KeyboardEvent('keypress', init));
      el.dispatchEvent(new KeyboardEvent('keyup', init));
      if (notPrevented && el.form) {
        if (el.form.requestSubmit) el.form.requestSubmit(); else el.form.submit();
      }
      return res(true, 'pressed Enter on ' + id);
    }

    return res(false, 'unknown op ' + op);
  }

  // ---------------------------------------------------------------- page zoom (per site)
  // The zoom of a site is kept in the add-on's storage and put on the page when it opens. It is
  // done with the CSS zoom of the root element, so text and layout both follow it.

  var zoomKey = 'zoom:' + location.hostname;
  var currentZoom = 1;

  function applyZoom(z) {
    currentZoom = z;
    var root = document.documentElement;
    if (!root) return;
    if (z && z !== 1) root.style.setProperty('zoom', String(z), 'important');
    else root.style.removeProperty('zoom');
  }

  if (isTop && location.hostname) {
    browser.storage.local.get(zoomKey).then(function (stored) {
      var z = stored ? stored[zoomKey] : undefined;
      if (typeof z === 'number' && z > 0) {
        applyZoom(z);
        port.postMessage({ type: 'zoom', value: z });
      }
    }, function () {});
    // A page may rewrite the style of the root element; the zoom is put back once it is ready.
    document.addEventListener('DOMContentLoaded', function () {
      if (currentZoom !== 1) applyZoom(currentZoom);
    });
  }

  // ---------------------------------------------------------------- picture-in-picture
  // For Android's PiP window the playing video is made to fill the whole browser view. The page
  // itself is left in place, only its video and the page scroll are styled for the moment; leaving
  // PiP puts every saved style back exactly as it was.

  var pipVideo = null;
  var pipSaved = null;

  function saveStyle(el) {
    return el.hasAttribute('style') ? el.getAttribute('style') : null;
  }

  function restoreStyle(el, saved) {
    if (saved === null) el.removeAttribute('style');
    else el.setAttribute('style', saved);
  }

  function clearPip() {
    if (pipSaved) {
      if (pipVideo) restoreStyle(pipVideo, pipSaved.video);
      if (document.documentElement) restoreStyle(document.documentElement, pipSaved.html);
      if (document.body) restoreStyle(document.body, pipSaved.body);
      pipVideo = null;
      pipSaved = null;
      try { window.dispatchEvent(new Event('resize')); } catch (e) {}
    }
    return { ok: true, active: false };
  }

  function setPip(on) {
    if (!on) return clearPip();
    if (pipVideo) {
      return {
        ok: true, active: true,
        width: pipVideo.videoWidth || 16,
        height: pipVideo.videoHeight || 9,
        title: document.title || ''
      };
    }
    var vids = document.querySelectorAll('video');
    var best = null;
    var bestScore = 0;
    for (var i = 0; i < vids.length; i++) {
      var v = vids[i];
      var r = v.getBoundingClientRect();
      var area = Math.max(0, r.width) * Math.max(0, r.height);
      // A playing video, or one with loaded frames, wins; then the largest one on screen.
      var score = area + (v.paused ? 0 : 10000000) + ((v.videoWidth || 0) > 0 ? 1000000 : 0);
      if (score > bestScore) {
        bestScore = score;
        best = v;
      }
    }
    if (!best) return { ok: false, msg: 'No video found on this page.' };
    pipVideo = best;
    pipSaved = {
      video: saveStyle(best),
      html: document.documentElement ? saveStyle(document.documentElement) : null,
      body: document.body ? saveStyle(document.body) : null
    };
    best.style.cssText = [
      'position:fixed!important',
      'inset:0!important',
      'left:0!important',
      'top:0!important',
      'right:0!important',
      'bottom:0!important',
      'width:100vw!important',
      'height:100vh!important',
      'max-width:none!important',
      'max-height:none!important',
      'min-width:0!important',
      'min-height:0!important',
      'margin:0!important',
      'padding:0!important',
      'border:0!important',
      'border-radius:0!important',
      'background:#000!important',
      'object-fit:contain!important',
      'z-index:2147483647!important',
      'transform:none!important',
      'display:block!important',
    ].join(';');
    if (document.documentElement) document.documentElement.style.setProperty('overflow', 'hidden', 'important');
    if (document.body) document.body.style.setProperty('overflow', 'hidden', 'important');
    try { window.dispatchEvent(new Event('resize')); } catch (e) {}
    return {
      ok: true, active: true,
      width: best.videoWidth || 16,
      height: best.videoHeight || 9,
      title: document.title || ''
    };
  }

  // ---------------------------------------------------------------- logins (password manager)
  // The page script only reports that a login form exists and what the user submitted. The app
  // decides what to do. Saved passwords are sent into the page only when the user (or the setting)
  // asks for a fill, and never kept there.

  function isHttp() {
    return location.protocol === 'http:' || location.protocol === 'https:';
  }

  function inputType(el) {
    return String(el.getAttribute('type') || el.type || 'text').toLowerCase();
  }

  // One-time codes (OTP, 2FA, email or SMS verification) are short-lived. Never treat them as a
  // password or a username, fill them from saved logins, or offer to save them as one.
  function isOtpInput(el) {
    if (!el || el.tagName !== 'INPUT') return false;
    var t = inputType(el);
    if (/^(checkbox|radio|submit|button|reset|file|range|color|date|datetime-local|month|time|week|hidden|image)$/.test(t)) return false;
    var ac = (el.getAttribute('autocomplete') || '').toLowerCase();
    if (/(^|\s)one-time-code(\s|$)/.test(ac)) return true;
    var label = '';
    try { label = labelOf(el); } catch (e) {}
    var hay = [
      el.getAttribute('name'), el.id, el.getAttribute('placeholder'),
      el.getAttribute('aria-label'), el.getAttribute('title'),
      el.getAttribute('formcontrolname'), label
    ].join(' ');
    if (/otp|one[\s_-]*time|passcode|two[\s_-]*(factor|step)|2fa|mfa|totp|authenticator|verification[\s_-]*(code|pin|token)|verify[\s_-]*(code|pin|token)|security[\s_-]*(code|pin)|sms[\s_-]*(code|pin)|email[\s_-]*(code|pin)|auth[\s_-]*(code|pin|token)|confirmation[\s_-]*(code|pin)|login[\s_-]*code|sign[\s_-]*in[\s_-]*code|enter[\s_-]+(the[\s_-]+)?(code|pin|otp)|6[\s_-]*digit[\s_-]*(code|pin)|(code|pin)[^.]{0,24}(sent|texted|emailed|sms|email|phone)|(sent|texted|emailed)[^.]{0,24}(code|pin)/i.test(hay)) return true;
    // A short numeric field next to a "code / verify" label is a one-time code even when the
    // site does not use autocomplete=one-time-code (many banks and carriers do not).
    if (/\b(postal|zip|zipcode|country|area|dial|promo|coupon|discount|invite|referral|street)\b/i.test(hay)) return false;
    var numeric = t === 'number' || t === 'tel' || (el.getAttribute('inputmode') || '').toLowerCase() === 'numeric';
    var maxLen = typeof el.maxLength === 'number' && el.maxLength > 0
      ? el.maxLength : parseInt(el.getAttribute('maxlength') || '', 10);
    if (numeric && maxLen >= 4 && maxLen <= 8 && /code|pin|verify|verification|digit|token/i.test(hay)) return true;
    return false;
  }

  function isPwInput(el) {
    if (!el || el.tagName !== 'INPUT' || isOtpInput(el)) return false;
    var t = inputType(el);
    if (t === 'password') return true;
    if (t === 'text' || t === '') {
      var ac = (el.getAttribute('autocomplete') || '').toLowerCase();
      return /(^|\s)current-password(\s|$)/.test(ac);
    }
    return false;
  }

  function isUserInput(el) {
    if (!el || el.tagName !== 'INPUT' || isOtpInput(el)) return false;
    var t = inputType(el);
    return t === '' || t === 'text' || t === 'email' || t === 'tel';
  }

  // Shadow roots are found by a slow scan (and by events inside them), not on every form check:
  // pages without a login form can change their DOM all the time.
  var shadowHosts = [];
  var shadowScannedAt = 0;
  function addShadowHost(el) {
    if (!el || !el.nodeType || !shadowOf(el)) return;
    for (var i = 0; i < shadowHosts.length; i++) if (shadowHosts[i] === el) return;
    shadowHosts.push(el);
  }
  function refreshShadowHosts(force) {
    var now = Date.now();
    if (!force && now - shadowScannedAt < 2500) return;
    shadowScannedAt = now;
    var found = [];
    var all = document.querySelectorAll('*');
    for (var i = 0; i < all.length; i++) {
      if (shadowOf(all[i])) found.push(all[i]);
    }
    shadowHosts = found;
  }
  function collectShadowPws(root, out) {
    var all = root.querySelectorAll('*');
    for (var i = 0; i < all.length; i++) {
      var sr = shadowOf(all[i]);
      if (!sr) continue;
      var list = sr.querySelectorAll('input');
      for (var j = 0; j < list.length; j++) {
        if (isPwInput(list[j])) out.push(list[j]);
      }
      collectShadowPws(sr, out);
    }
  }
  function shadowPwFields() {
    refreshShadowHosts(false);
    var out = [];
    var hosts = shadowHosts.slice();
    for (var i = 0; i < hosts.length; i++) {
      var host = hosts[i];
      if (!host.isConnected) continue;
      var sr = shadowOf(host);
      if (!sr) continue;
      var list = sr.querySelectorAll('input');
      for (var j = 0; j < list.length; j++) {
        if (isPwInput(list[j])) out.push(list[j]);
      }
      collectShadowPws(sr, out);
    }
    return out.filter(function (el) { return visible(el) && !el.disabled; });
  }

  function pwFields() {
    var out = [];
    var list = document.querySelectorAll('input');
    for (var i = 0; i < list.length; i++) {
      if (isPwInput(list[i]) && visible(list[i]) && !list[i].disabled) out.push(list[i]);
    }
    if (!out.length) out = shadowPwFields();
    return out;
  }

  function userHint(el) {
    if (isOtpInput(el)) return false;
    var ac = (el.getAttribute('autocomplete') || '').toLowerCase();
    var hay = [el.getAttribute('name'), el.id, el.getAttribute('placeholder'), el.getAttribute('aria-label')].join(' ');
    return /(^|\s)(username|email)(\s|$)/.test(ac) || inputType(el) === 'email' ||
      /user|email|login|account|phone|mobile|identifier/i.test(hay);
  }

  function userScore(el, pw) {
    if (isOtpInput(el)) return -1;
    var ac = (el.getAttribute('autocomplete') || '').toLowerCase();
    var hay = [el.getAttribute('name'), el.id, el.getAttribute('placeholder'), el.getAttribute('aria-label')].join(' ');
    var score = 0;
    if (/(^|\s)(username|email)(\s|$)/.test(ac)) score += 8;
    if (inputType(el) === 'email') score += 4;
    if (/user|email|login|account|phone|mobile|identifier/i.test(hay)) score += 3;
    if (pw && pw.form && el.form === pw.form) score += 2;
    return score;
  }

  // The text field just before the password field: the user name.
  function userFieldFor(pw) {
    var scopes = [];
    var rootNode = (pw.getRootNode && pw.getRootNode()) || document;
    var own = pw.form || rootNode;
    if (own && own.querySelectorAll) scopes.push(own);
    if (own !== document && rootNode === document) scopes.push(document);
    for (var s = 0; s < scopes.length; s++) {
      var scope = scopes[s];
      var cands = scope.querySelectorAll('input');
      var best = null;
      var bestScore = -1;
      var bestIdx = -1;
      for (var i = 0; i < cands.length; i++) {
        var c = cands[i];
        if (c === pw || !isUserInput(c) || !visible(c) || c.disabled) continue;
        if (!(c.compareDocumentPosition(pw) & Node.DOCUMENT_POSITION_FOLLOWING)) continue;
        var sc = userScore(c, pw);
        if (sc > bestScore || (sc === bestScore && i > bestIdx)) {
          best = c;
          bestScore = sc;
          bestIdx = i;
        }
      }
      if (best) return best;
    }
    return null;
  }

  var lastPresent = null;
  var lastPage = '';
  function reportForm() {
    if (!isHttp()) return;
    if (isTop && video) video.report();
    var page = location.origin + location.pathname + location.search;
    if (page !== lastPage) {
      lastPage = page;
      lastPresent = null;
    }
    var present = pwFields().length > 0;
    if (present !== lastPresent) {
      lastPresent = present;
      port.postMessage({ type: 'loginform', origin: location.origin, present: present });
    }
  }
  var formTimer = 0;
  function scheduleForm() {
    // Throttle instead of debouncing: pages that update their DOM all the time must not keep
    // pushing the check back forever.
    if (formTimer) return;
    formTimer = setTimeout(function () {
      formTimer = 0;
      reportForm();
    }, 400);
  }
  document.addEventListener('DOMContentLoaded', scheduleForm);
  window.addEventListener('load', scheduleForm);
  window.addEventListener('pageshow', scheduleForm);
  document.addEventListener('click', scheduleForm, true);
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Enter' || e.key === ' ') scheduleForm();
  }, true);
  document.addEventListener('focusin', scheduleForm, true);
  try {
    new MutationObserver(function (changes) {
      for (var i = 0; i < changes.length; i++) {
        var added = changes[i].addedNodes || [];
        for (var j = 0; j < added.length; j++) {
          if (added[j] && added[j].nodeType === 1) addShadowHost(added[j]);
        }
      }
      scheduleForm();
    }).observe(document, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ['type', 'disabled', 'readonly', 'hidden', 'aria-hidden'],
    });
  } catch (e) {}
  scheduleForm();

  // What the user typed into a login form, kept until the form is sent. The user name of a
  // multi-step login (email on one page, password on the next) is remembered for the tab.
  var LOGIN_USER_KEY = '__ba_login_user';
  function rememberedUser() {
    try { return sessionStorage.getItem(LOGIN_USER_KEY) || ''; } catch (e) { return ''; }
  }
  function rememberUser(v) {
    try {
      if (v) sessionStorage.setItem(LOGIN_USER_KEY, v);
      else sessionStorage.removeItem(LOGIN_USER_KEY);
    } catch (e) {}
  }

  function eventElement(e) {
    var first = null;
    try {
      var path = e.composedPath ? e.composedPath() : null;
      if (path && path.length) {
        for (var i = 0; i < path.length; i++) {
          var n = path[i];
          if (n && n.nodeType === 1) {
            if (!first) first = n;
            if (shadowOf(n)) addShadowHost(n);
          }
        }
      }
    } catch (x) {}
    if (first) return first;
    return e.target && e.target.nodeType === 1 ? e.target : null;
  }

  var typedLogin = null;
  var lastPwField = null;
  var lastUserField = null;
  var loginAttempted = false;
  var sendTimer = 0;

  function rememberLogin(pw) {
    if (!pw || isOtpInput(pw)) return;
    if (!pw.value) {
      if (lastPwField === pw) typedLogin = null;
      lastPwField = pw;
      return;
    }
    var u = null;
    try { u = userFieldFor(pw); } catch (e) {}
    if (!u && lastUserField && lastUserField.isConnected && visible(lastUserField)) u = lastUserField;
    var user = u && u.value ? u.value : '';
    if (!user) user = rememberedUser();
    if (!user && lastPwField === pw && typedLogin && typedLogin.user) user = typedLogin.user;
    typedLogin = { user: user, pass: pw.value };
    lastPwField = pw;
  }

  function sendLogin() {
    if (sendTimer) {
      clearTimeout(sendTimer);
      sendTimer = 0;
    }
    if (!isHttp() || !typedLogin || !typedLogin.pass) return;
    var t = typedLogin;
    typedLogin = null;
    loginAttempted = false;
    port.postMessage({ type: 'login', origin: location.origin, user: t.user || '', pass: t.pass });
  }

  function scheduleSendLogin(delay) {
    if (sendTimer) clearTimeout(sendTimer);
    sendTimer = setTimeout(function () {
      sendTimer = 0;
      sendLogin();
    }, delay);
  }

  function findPasswordIn(root) {
    if (!root || !root.querySelectorAll) return null;
    var list = root.querySelectorAll('input');
    for (var i = 0; i < list.length; i++) {
      if (isPwInput(list[i]) && list[i].value) return list[i];
    }
    return null;
  }

  function isLoginControl(el) {
    if (!el) return false;
    var e = el.closest ? (el.closest('button,input,[role=button],a') || el) : el;
    var tag = String(e.tagName || '').toLowerCase();
    var type = String((e.getAttribute && e.getAttribute('type')) || '').toLowerCase();
    if (tag === 'input' && (type === 'submit' || type === 'image')) return true;
    if (tag === 'button' && (type === 'submit' || type === '')) return true;
    var label = [];
    if (e.getAttribute) {
      label.push(e.getAttribute('aria-label') || '', e.getAttribute('title') || '', e.getAttribute('value') || '');
    }
    label.push(e.innerText || '', e.textContent || '');
    return /log[\s-]*in|sign[\s-]*in|continue|next|submit|verify|\benter\b/i.test(label.join(' '));
  }

  document.addEventListener('input', function (e) {
    if (!e.isTrusted) return;
    var t = eventElement(e);
    if (!t) return;
    if (isPwInput(t)) {
      loginAttempted = false;
      rememberLogin(t);
    } else if (isUserInput(t) && userHint(t)) {
      lastUserField = t;
      rememberUser(t.value);
    }
  }, true);
  document.addEventListener('change', function (e) {
    if (!e.isTrusted) return;
    var t = eventElement(e);
    if (t && isPwInput(t)) rememberLogin(t);
  }, true);

  document.addEventListener('submit', function (e) {
    if (!e.isTrusted) return;
    var pw = findPasswordIn(e.target);
    if (!pw && lastPwField && lastPwField.isConnected && lastPwField.value) pw = lastPwField;
    if (pw && pw.value) {
      rememberLogin(pw);
      loginAttempted = true;
      sendLogin();
    }
  }, true);

  document.addEventListener('click', function (e) {
    if (!e.isTrusted) return;
    var t = eventElement(e);
    if (!t || !isLoginControl(t)) return;
    var pw = lastPwField && lastPwField.isConnected && lastPwField.value ? lastPwField : null;
    if (!pw) pw = findPasswordIn(t.form || document);
    if (pw && pw.value) rememberLogin(pw);
    else if (!typedLogin || !typedLogin.pass) return;
    loginAttempted = true;
    scheduleSendLogin(400);
  }, true);

  document.addEventListener('keydown', function (e) {
    if (!e.isTrusted || e.key !== 'Enter') return;
    var t = eventElement(e);
    if (!t) return;
    var pw = isPwInput(t) ? t : null;
    if (!pw && isUserInput(t) && userHint(t)) {
      if (lastPwField && lastPwField.isConnected && lastPwField.value) pw = lastPwField;
      else pw = findPasswordIn(t.form || document);
    }
    if (!pw || !pw.value) {
      if (pw) rememberLogin(pw);
      return;
    }
    rememberLogin(pw);
    loginAttempted = true;
    scheduleSendLogin(400);
  }, true);

  function flushLogin() {
    if (loginAttempted && lastPwField && lastPwField.isConnected && lastPwField.value) {
      rememberLogin(lastPwField);
    }
    if (loginAttempted) sendLogin();
  }
  window.addEventListener('pagehide', flushLogin);
  window.addEventListener('beforeunload', flushLogin);

  function setFieldValue(el, v) {
    el.focus();
    try {
      var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
      var desc = Object.getOwnPropertyDescriptor(proto, 'value');
      if (desc && desc.set) desc.set.call(el, v);
      else el.value = v;
    } catch (e) {
      el.value = v;
    }
    try {
      el.dispatchEvent(new InputEvent('input', { bubbles: true, composed: true, inputType: 'insertText', data: v }));
    } catch (e) {
      el.dispatchEvent(new Event('input', { bubbles: true, composed: true }));
    }
    el.dispatchEvent(new Event('change', { bubbles: true, composed: true }));
  }

  function fillLogin(user, pass) {
    var pws = pwFields();
    if (!pws.length) return false;
    var pw = pws[0];
    for (var i = 0; i < pws.length; i++) {
      var ac = (pws[i].getAttribute('autocomplete') || '').toLowerCase();
      if (/(^|\s)current-password(\s|$)/.test(ac)) {
        pw = pws[i];
        break;
      }
    }
    var u = null;
    try { u = userFieldFor(pw); } catch (e) {}
    if (u && user) setFieldValue(u, user);
    setFieldValue(pw, pass);
    lastPwField = pw;
    typedLogin = null;
    loginAttempted = false;
    return true;
  }

  // ---------------------------------------------------------------- offline copy of the page
  // The rendered page is copied, its style sheets, images and fonts are loaded (by the background
  // page of this add-on) and put into the copy as data, scripts are removed. The result is one
  // HTML file that opens without a connection. It is sent to the app in pieces.

  var MIME_BY_EXT = {
    png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif', webp: 'image/webp',
    svg: 'image/svg+xml', ico: 'image/x-icon', avif: 'image/avif', woff2: 'font/woff2', woff: 'font/woff',
    ttf: 'font/ttf', otf: 'font/otf'
  };

  function guessType(u) {
    var m = /\.([a-z0-9]+)(?:[?#]|$)/i.exec(u);
    return m ? MIME_BY_EXT[m[1].toLowerCase()] : undefined;
  }

  function fixType(d, u) {
    if (!d) return d;
    var t = guessType(u);
    if (t && /^data:(application\/octet-stream)?;/.test(d.slice(0, 40))) {
      return 'data:' + t + d.slice(d.indexOf(';'));
    }
    return d;
  }

  async function capturePage() {
    var base = document.baseURI;
    var budget = 25 * 1024 * 1024;
    var count = 0;
    var skipped = 0;
    var cache = new Map();
    var active = 0;
    var waiting = [];

    function slot() {
      return new Promise(function (resolve) {
        if (active < 6) { active++; resolve(); } else { waiting.push(resolve); }
      });
    }
    function release() {
      active--;
      var next = waiting.shift();
      if (next) { active++; next(); }
    }

    function absolute(u, b) {
      try { return new URL(u, b || base).href; } catch (e) { return null; }
    }

    async function fetchRes(url, as, max) {
      await slot();
      try {
        return await browser.runtime.sendMessage({ op: 'fetch', url: url, as: as, max: max });
      } catch (e) {
        return null;
      } finally {
        release();
      }
    }

    function dataUrl(url, max) {
      if (!url) return Promise.resolve(null);
      if (url.indexOf('data:') === 0) return Promise.resolve(url);
      if (!/^https?:/i.test(url)) return Promise.resolve(null);
      var key = 'd' + url;
      if (cache.has(key)) return cache.get(key);
      var p = (async function () {
        if (budget <= 0 || count > 600) { skipped++; return null; }
        count++;
        var r = await fetchRes(url, 'data', max);
        if (!r || !r.ok) { skipped++; return null; }
        budget -= r.size || 0;
        return fixType(r.data, url);
      })();
      cache.set(key, p);
      return p;
    }

    function textOf(url) {
      if (!url || !/^https?:/i.test(url)) return Promise.resolve('');
      var key = 't' + url;
      if (cache.has(key)) return cache.get(key);
      var p = (async function () {
        var r = await fetchRes(url, 'text', 2000000);
        if (!r || !r.ok) { skipped++; return ''; }
        return r.text || '';
      })();
      cache.set(key, p);
      return p;
    }

    // Puts the files that a style sheet uses into it (imported sheets, fonts, background images).
    async function processCss(css, cssBase, depth) {
      if (!css) return '';
      var importRe = /@import\s+(?:url\(\s*)?(['"]?)([^'")\s;]+)\1\s*\)?\s*([^;]*);/gi;
      var imports = [];
      var m;
      while ((m = importRe.exec(css)) !== null) {
        imports.push({ start: m.index, end: importRe.lastIndex, url: absolute(m[2], cssBase), media: (m[3] || '').trim() });
      }
      var out = '';
      var pos = 0;
      for (var i = 0; i < imports.length; i++) {
        var imp = imports[i];
        out += css.slice(pos, imp.start);
        pos = imp.end;
        if (depth < 3 && imp.url) {
          var t = await textOf(imp.url);
          if (t) {
            var inner = await processCss(t, imp.url, depth + 1);
            out += imp.media ? '@media ' + imp.media + ' {' + inner + '}' : inner;
          }
        }
      }
      out += css.slice(pos);

      var urlRe = /url\(\s*(['"]?)([^'")]+)\1\s*\)/gi;
      var found = [];
      while ((m = urlRe.exec(out)) !== null) {
        found.push({ start: m.index, end: urlRe.lastIndex, raw: m[2].trim() });
      }
      var results = await Promise.all(found.map(function (f) {
        if (f.raw.indexOf('data:') === 0 || f.raw.charAt(0) === '#') return Promise.resolve(null);
        var a = absolute(f.raw, cssBase);
        return a ? dataUrl(a, 1500000) : Promise.resolve(null);
      }));
      var res2 = '';
      var p2 = 0;
      for (var j = 0; j < found.length; j++) {
        res2 += out.slice(p2, found[j].start);
        var raw = found[j].raw;
        if (results[j]) {
          res2 += 'url("' + results[j] + '")';
        } else if (raw.indexOf('data:') === 0 || raw.charAt(0) === '#') {
          res2 += out.slice(found[j].start, found[j].end);
        } else {
          var a2 = absolute(raw, cssBase);
          res2 += 'url("' + (a2 || raw) + '")';
        }
        p2 = found[j].end;
      }
      res2 += out.slice(p2);
      return res2;
    }

    function rulesText(sheet) {
      try {
        if (sheet && sheet.cssRules && sheet.cssRules.length) {
          return Array.prototype.map.call(sheet.cssRules, function (r) { return r.cssText; }).join('\n');
        }
      } catch (e) {}
      return '';
    }

    // Lists of the original and the copied elements, taken before anything is removed, so that
    // the n-th element of one is the n-th element of the other.
    var clone = document.documentElement.cloneNode(true);
    // The zoom of the site is not part of the page itself.
    clone.style.removeProperty('zoom');
    function all(sel) { return Array.prototype.slice.call(clone.querySelectorAll(sel)); }
    function origAll(sel) { return Array.prototype.slice.call(document.querySelectorAll(sel)); }
    var origStyles = origAll('style');
    var cloneStyles = all('style');
    var origLinks = origAll('link[rel~="stylesheet"]');
    var cloneLinks = all('link[rel~="stylesheet"]');
    var origImgs = origAll('img');
    var cloneImgs = all('img');
    var origCanvas = origAll('canvas');
    var cloneCanvas = all('canvas');

    // Active content and things that would stop the copy from working offline.
    all('script, noscript, iframe, frame, object, embed, applet, base, template, audio, picture source').forEach(function (e) { e.remove(); });
    all('meta[http-equiv]').forEach(function (e) {
      var h = (e.getAttribute('http-equiv') || '').toLowerCase();
      if (h === 'refresh' || h === 'content-security-policy') e.remove();
    });
    all('link[rel~="preload"], link[rel~="prefetch"], link[rel~="modulepreload"], link[rel~="dns-prefetch"], link[rel~="preconnect"], link[rel~="manifest"]').forEach(function (e) { e.remove(); });
    all('*').forEach(function (e) {
      Array.prototype.slice.call(e.attributes).forEach(function (a) {
        if (a.name.toLowerCase().indexOf('on') === 0) e.removeAttribute(a.name);
      });
      if (e.tagName === 'A') {
        var h = e.getAttribute('href');
        if (h && /^\s*javascript:/i.test(h)) {
          e.setAttribute('href', '#');
        } else if (h && h.charAt(0) !== '#') {
          var ab = absolute(h);
          if (ab) e.setAttribute('href', ab);
        }
      }
    });
    // The password a person typed is not copied into a saved page.
    all('input[type=password]').forEach(function (e) { e.removeAttribute('value'); });

    var tasks = [];

    cloneStyles.forEach(function (el, i) {
      tasks.push((async function () {
        var css = rulesText(origStyles[i]) || el.textContent;
        el.textContent = await processCss(css, base, 0);
      })());
    });

    cloneLinks.forEach(function (el, i) {
      tasks.push((async function () {
        var rel = (el.getAttribute('rel') || '').toLowerCase();
        if (rel.indexOf('alternate') >= 0) { el.remove(); return; }
        var href = absolute(el.getAttribute('href'));
        var css = rulesText(origLinks[i]);
        if (!css && href) css = await textOf(href);
        if (!css) { el.remove(); return; }
        var st = document.createElement('style');
        var media = el.getAttribute('media');
        if (media) st.setAttribute('media', media);
        st.textContent = await processCss(css, href || base, 0);
        if (el.parentNode) el.parentNode.replaceChild(st, el);
      })());
    });

    cloneImgs.forEach(function (el, i) {
      tasks.push((async function () {
        var o = origImgs[i];
        var src = (o && (o.currentSrc || o.src)) || el.getAttribute('data-src') ||
          el.getAttribute('data-lazy-src') || el.getAttribute('data-original') || el.getAttribute('src');
        el.removeAttribute('srcset');
        el.removeAttribute('sizes');
        el.removeAttribute('loading');
        var a = src ? absolute(src) : null;
        if (!a) return;
        var d = await dataUrl(a, 2500000);
        el.setAttribute('src', d || a);
      })());
    });

    cloneCanvas.forEach(function (el, i) {
      try {
        var d = origCanvas[i].toDataURL();
        var img = document.createElement('img');
        img.setAttribute('src', d);
        img.setAttribute('style', el.getAttribute('style') || '');
        if (el.getAttribute('width')) img.setAttribute('width', el.getAttribute('width'));
        if (el.getAttribute('height')) img.setAttribute('height', el.getAttribute('height'));
        el.parentNode.replaceChild(img, el);
      } catch (e) {}
    });

    all('video').forEach(function (v) {
      tasks.push((async function () {
        var poster = v.getAttribute('poster');
        var a = poster ? absolute(poster) : null;
        var d = a ? await dataUrl(a, 2500000) : null;
        if (d && v.parentNode) {
          var img = document.createElement('img');
          img.setAttribute('src', d);
          img.setAttribute('style', 'max-width:100%;height:auto');
          v.parentNode.replaceChild(img, v);
        } else {
          v.remove();
        }
      })());
    });

    all('link[rel~="icon"], link[rel~="shortcut"], link[rel~="apple-touch-icon"]').forEach(function (el) {
      tasks.push((async function () {
        var a = absolute(el.getAttribute('href'));
        var d = a ? await dataUrl(a, 300000) : null;
        if (d) el.setAttribute('href', d); else el.remove();
      })());
    });

    all('[style*="url("]').forEach(function (el) {
      tasks.push((async function () {
        el.setAttribute('style', await processCss(el.getAttribute('style'), base, 0));
      })());
    });

    await Promise.all(tasks);

    try {
      var adopted = document.adoptedStyleSheets;
      if (adopted && adopted.length) {
        var extra = '';
        Array.prototype.forEach.call(adopted, function (s) { extra += rulesText(s) + '\n'; });
        if (extra.trim()) {
          var st2 = document.createElement('style');
          st2.textContent = await processCss(extra, base, 0);
          (clone.querySelector('head') || clone).appendChild(st2);
        }
      }
    } catch (e) {}

    var head = clone.querySelector('head');
    if (head && !head.querySelector('meta[charset]')) {
      var mc = document.createElement('meta');
      mc.setAttribute('charset', 'utf-8');
      head.insertBefore(mc, head.firstChild);
    }
    var doctype = document.doctype ? new XMLSerializer().serializeToString(document.doctype) : '<!DOCTYPE html>';
    var html = doctype + '\n<!-- Saved from ' + location.href.replace(/--/g, '-') + ' on ' + new Date().toISOString() + ' -->\n' + clone.outerHTML;

    // Sent in pieces, so a big page does not have to travel as one message.
    var STEP = 400000;
    var pos2 = 0;
    while (pos2 < html.length) {
      var end = Math.min(pos2 + STEP, html.length);
      var last = html.charCodeAt(end - 1);
      if (end < html.length && last >= 0xD800 && last <= 0xDBFF) end--;
      port.postMessage({ type: 'capchunk', part: html.slice(pos2, end) });
      pos2 = end;
    }
    return { ok: true, title: document.title, url: location.href, resources: count, skipped: skipped, length: html.length };
  }

  port.onMessage.addListener(function (msg) {
    if (msg.op === 'background_playback') {
      applyBackgroundPlayback(!!msg.enabled);
      return;
    }
    if (msg.op === 'ask_ai') {
      if (video) video.setAskEnabled(!!msg.enabled, msg.remember !== false);
      return;
    }
    if (msg.op === 'capture') {
      capturePage().then(
        function (d) { port.postMessage({ type: 'reply', rid: msg.rid, data: d }); },
        function (e) { port.postMessage({ type: 'reply', rid: msg.rid, data: { ok: false, msg: String(e && e.message ? e.message : e) } }); }
      );
      return;
    }
    if (msg.op === 'transcript') {
      var job = video ? video.getTranscript(msg.target) : Promise.resolve({ ok: false, msg: 'The video helper did not load.' });
      job.then(
        function (d) { port.postMessage({ type: 'reply', rid: msg.rid, data: d }); },
        function (e) { port.postMessage({ type: 'reply', rid: msg.rid, data: { ok: false, msg: String(e && e.message ? e.message : e) } }); }
      );
      return;
    }
    if (msg.op === 'zoom') {
      var zv = Number(msg.value);
      if (zv > 0) {
        applyZoom(zv);
        var rec = {};
        rec[zoomKey] = zv;
        if (zv === 1) browser.storage.local.remove(zoomKey); else browser.storage.local.set(rec);
      }
      port.postMessage({ type: 'reply', rid: msg.rid, data: { ok: true, zoom: currentZoom } });
      return;
    }
    if (msg.op === 'reader') {
      var rr;
      try {
        rr = reader ? reader.set(!!msg.on) : { ok: false, msg: 'Reader mode is not available.' };
      } catch (e) {
        rr = { ok: false, msg: String(e && e.message ? e.message : e) };
      }
      port.postMessage({ type: 'reply', rid: msg.rid, data: rr });
      return;
    }
    if (msg.op === 'pip') {
      var pp;
      try {
        pp = setPip(!!msg.on);
      } catch (e) {
        pp = { ok: false, msg: String(e && e.message ? e.message : e) };
      }
      port.postMessage({ type: 'reply', rid: msg.rid, data: pp });
      return;
    }
    if (msg.op === 'fill_login') {
      var filled = false;
      try { filled = fillLogin(msg.user, msg.pass); } catch (e) {}
      port.postMessage({ type: 'reply', rid: msg.rid, data: { ok: filled } });
      return;
    }
    var data;
    try {
      if (msg.op === 'snapshot') {
        data = snapshot(msg.prefix || '');
      } else {
        acting = true;
        try {
          data = act(msg.op, msg.id, msg.arg);
        } finally {
          acting = false;
        }
      }
    } catch (e) {
      data = { ok: false, msg: String(e && e.message ? e.message : e) };
    }
    port.postMessage({ type: 'reply', rid: msg.rid, data: data });
  });

  port.postMessage({ type: 'hello', top: isTop, url: location.href });

  // ---- Tell the app which page is open (browsing history) and its HTTP status (404 page).
  function sendPage() {
    if (!isTop) return;
    var status = 0;
    try {
      var nav = performance.getEntriesByType('navigation')[0];
      if (nav && nav.responseStatus) status = nav.responseStatus;
    } catch (e) {}
    port.postMessage({ type: 'page', url: location.href, title: document.title, status: status });
  }
  document.addEventListener('DOMContentLoaded', sendPage);
  window.addEventListener('load', function () {
    sendPage();
    setTimeout(sendPage, 1500);
  });

  // ---- Report what the USER does by hand, so the agent never works from a stale picture.
  var lastKey = '';
  var lastAt = 0;

  function describe(el) {
    var t = el;
    if (el && el.closest) {
      t = el.closest('a,button,input,select,textarea,summary,label,[role=button],[role=link],[role=checkbox],[role=radio],[role=tab],[role=menuitem]') || el;
    }
    return clean(labelOf(t) || t.innerText || t.value || t.tagName, 60);
  }

  function report(kind, el, value) {
    if (acting || !el || el.nodeType !== 1) return;
    var label = describe(el);
    var key = kind + '|' + label + '|' + value;
    var now = Date.now();
    if (key === lastKey && now - lastAt < 800) return;
    lastKey = key;
    lastAt = now;
    port.postMessage({ type: 'user', kind: kind, label: label, value: value || '', url: location.href });
  }

  // Only real user events are trusted; events created by scripts are not.
  document.addEventListener('click', function (e) {
    if (e.isTrusted) report('click', e.target, '');
  }, true);
  document.addEventListener('change', function (e) {
    if (!e.isTrusted) return;
    var el = e.target;
    // Personal data typed by the user is never reported with its value.
    if (el.getAttribute && sensitive(el)) report('changed', el, '(value hidden)');
    else report('changed', el, clean(el.value, 60));
  }, true);
  document.addEventListener('submit', function (e) {
    if (e.isTrusted) report('submit', e.target, '');
  }, true);

  // Links that would open a new window load in the same tab instead.
  document.addEventListener('click', function (e) {
    var t = e.target;
    var a = t && t.closest ? t.closest('a[target=_blank]') : null;
    if (a) a.target = '_self';
  }, true);
})();
