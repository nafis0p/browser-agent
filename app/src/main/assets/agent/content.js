(function () {
  if (window.__agentBridge) return;
  window.__agentBridge = true;

  var SEL = 'a[href],button,input:not([type=hidden]),select,textarea,summary,[role=button],[role=link],[role=checkbox],[role=radio],[role=tab],[role=menuitem],[role=switch],[role=combobox],[role=option],[contenteditable]:not([contenteditable=false]),[onclick]';
  var MAX = 200;
  var isTop = window === window.top;
  var port = browser.runtime.connectNative('browser');
  var acting = false; // true while the agent itself is acting (its events are not "user" events)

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
      out.scrollMax = Math.max(0, Math.round(document.documentElement.scrollHeight - window.innerHeight));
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

  // ---------------------------------------------------------------- logins (password manager)
  // The page script only reports that a login form exists and what the user submitted. The app
  // decides what to do. Saved passwords are sent into the page only when the user (or the setting)
  // asks for a fill, and never kept there.

  function pwFields() {
    var all = document.querySelectorAll('input[type=password]');
    var out = [];
    for (var i = 0; i < all.length; i++) {
      if (visible(all[i])) out.push(all[i]);
    }
    return out;
  }

  // The text field just before the password field: the user name.
  function userFieldFor(pw) {
    var scope = pw.form || document;
    var cands = scope.querySelectorAll('input');
    var best = null;
    for (var i = 0; i < cands.length; i++) {
      var c = cands[i];
      var t = (c.getAttribute('type') || 'text').toLowerCase();
      if (t !== 'text' && t !== 'email' && t !== 'tel') continue;
      if (!visible(c)) continue;
      if (c.compareDocumentPosition(pw) & Node.DOCUMENT_POSITION_FOLLOWING) best = c;
    }
    return best;
  }

  var lastPresent = null;
  function reportForm() {
    if (!isTop) return;
    reportVideo();
    var present = pwFields().length > 0;
    if (present !== lastPresent) {
      lastPresent = present;
      port.postMessage({ type: 'loginform', origin: location.origin, present: present });
    }
  }
  var formTimer = 0;
  function scheduleForm() {
    clearTimeout(formTimer);
    formTimer = setTimeout(reportForm, 600);
  }
  if (isTop) {
    document.addEventListener('DOMContentLoaded', scheduleForm);
    window.addEventListener('load', scheduleForm);
    try {
      new MutationObserver(scheduleForm).observe(document, { childList: true, subtree: true });
    } catch (e) {}
  }

  // What the user typed into a password field, kept until the form is sent.
  var typedLogin = null;
  function rememberLogin(pw) {
    if (!pw || !pw.value) return;
    var u = userFieldFor(pw);
    typedLogin = { user: u ? u.value : '', pass: pw.value };
  }
  function sendLogin() {
    if (!isTop || !typedLogin || !typedLogin.pass) return;
    var t = typedLogin;
    typedLogin = null;
    port.postMessage({ type: 'login', origin: location.origin, user: t.user, pass: t.pass });
  }
  document.addEventListener('input', function (e) {
    if (e.isTrusted && e.target && e.target.type === 'password') rememberLogin(e.target);
  }, true);
  document.addEventListener('submit', function (e) {
    if (!e.isTrusted) return;
    var f = e.target;
    var pw = f && f.querySelector ? f.querySelector('input[type=password]') : null;
    if (pw && pw.value) {
      rememberLogin(pw);
      sendLogin();
    }
  }, true);
  window.addEventListener('pagehide', sendLogin);

  function fillLogin(user, pass) {
    var pws = pwFields();
    if (!pws.length) return false;
    var pw = pws[0];
    var u = userFieldFor(pw);
    function put(el, v) {
      el.focus();
      el.value = v;
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
    }
    if (u && user) put(u, user);
    put(pw, pass);
    return true;
  }

  // ---------------------------------------------------------------- video captions
  // The captions of a video are read here and sent to the app as one list of [seconds, text].
  // The app keeps them and gives the AI only small pieces on request (search, a time range).

  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function isYouTube() { return /(^|\.)youtube\.com$/.test(location.hostname); }

  // Tells the app whether the page shows a video (a watch page on YouTube, a video element elsewhere).
  var lastVideo = null;
  function reportVideo() {
    if (!isTop) return;
    var present = isYouTube()
      ? (location.pathname === '/watch' || location.pathname.indexOf('/shorts/') === 0)
      : !!document.querySelector('video');
    if (present !== lastVideo) {
      lastVideo = present;
      port.postMessage({ type: 'video', present: present });
    }
  }

  // 1:23 or 1:02:03 or 12.5 -> whole seconds
  function secs(ts) {
    var p = String(ts).replace(',', '.').split(':');
    var n = 0;
    for (var i = 0; i < p.length; i++) n = n * 60 + (parseFloat(p[i]) || 0);
    return Math.round(n);
  }

  // The first {...} after a marker in a text, found by counting braces (strings are respected).
  function jsonAfter(text, marker) {
    var at = text.indexOf(marker);
    if (at < 0) return null;
    var start = text.indexOf('{', at + marker.length);
    if (start < 0) return null;
    var depth = 0;
    var inStr = false;
    var esc = false;
    for (var i = start; i < text.length; i++) {
      var c = text.charAt(i);
      if (inStr) {
        if (esc) esc = false;
        else if (c === '\\') esc = true;
        else if (c === '"') inStr = false;
      } else if (c === '"') {
        inStr = true;
      } else if (c === '{') {
        depth++;
      } else if (c === '}') {
        depth--;
        if (depth === 0) {
          try { return JSON.parse(text.slice(start, i + 1)); } catch (e) { return null; }
        }
      }
    }
    return null;
  }

  // WebVTT text -> [[seconds, text], ...]
  function parseVtt(text) {
    var out = [];
    var blocks = text.replace(/\r/g, '').split(/\n\n+/);
    blocks.forEach(function (b) {
      var lines = b.split('\n');
      for (var i = 0; i < lines.length; i++) {
        var m = /((?:\d+:)?\d+:\d+(?:[.,]\d+)?)\s*-->/.exec(lines[i]);
        if (m) {
          var s = lines.slice(i + 1).join(' ').replace(/<[^>]+>/g, '').replace(/\s+/g, ' ').trim();
          if (s) out.push([secs(m[1]), s]);
          break;
        }
      }
    });
    return out;
  }

  // The video id of an address that points to a YouTube video (watch, shorts, embed, youtu.be).
  function ytIdFromUrl(href) {
    try {
      var u = new URL(href, location.href);
      if (u.hostname.replace(/^www\./, '') === 'youtu.be') return u.pathname.slice(1).split('/')[0] || null;
      if (/(^|\.)youtube\.com$|(^|\.)youtube-nocookie\.com$/.test(u.hostname)) {
        if (u.pathname === '/watch') return u.searchParams.get('v');
        var m = /^\/(shorts|embed|live|v)\/([\w-]{6,})/.exec(u.pathname);
        if (m) return m[2];
      }
    } catch (e) {}
    return null;
  }

  function decodeEntities(s) {
    var ta = document.createElement('textarea');
    ta.innerHTML = s;
    return ta.value;
  }

  // A request made by the add-on itself, which may reach other sites.
  async function bg(msg) {
    try { return await browser.runtime.sendMessage(msg); } catch (e) { return null; }
  }

  function parseJson3(txt) {
    var out = [];
    try {
      var data = JSON.parse(txt);
      (data.events || []).forEach(function (ev) {
        if (!ev.segs) return;
        var s = ev.segs.map(function (x) { return x.utf8 || ''; }).join('').replace(/\s+/g, ' ').trim();
        if (s) out.push([Math.round((ev.tStartMs || 0) / 1000), s]);
      });
    } catch (e) {}
    return out;
  }

  // The older caption formats of YouTube: <text start="1.2" dur="3"> or <p t="1200" d="3000">
  function parseTimedXml(txt) {
    var out = [];
    try {
      var doc = new DOMParser().parseFromString(txt, 'text/xml');
      var texts = doc.getElementsByTagName('text');
      for (var i = 0; i < texts.length; i++) {
        var s = decodeEntities(String(texts[i].textContent || '')).replace(/\s+/g, ' ').trim();
        if (s) out.push([Math.round(parseFloat(texts[i].getAttribute('start')) || 0), s]);
      }
      if (out.length) return out;
      var ps = doc.getElementsByTagName('p');
      for (var j = 0; j < ps.length; j++) {
        var s2 = decodeEntities(String(ps[j].textContent || '')).replace(/\s+/g, ' ').trim();
        if (s2) out.push([Math.round((parseFloat(ps[j].getAttribute('t')) || 0) / 1000), s2]);
      }
    } catch (e) {}
    return out;
  }

  // The best caption track: a written one in the language of the page, then any written one, then
  // an automatic one in that language, then anything.
  function pickTrack(tracks, lang) {
    for (var pass = 0; pass < 4; pass++) {
      for (var i = 0; i < tracks.length; i++) {
        var tr = tracks[i];
        var manual = tr.kind !== 'asr';
        var same = String(tr.languageCode || '').slice(0, 2).toLowerCase() === lang;
        if ((pass === 0 && manual && same) || (pass === 1 && manual) || (pass === 2 && same) || pass === 3) return tr;
      }
    }
    return null;
  }

  async function readTrack(track) {
    var base = String(track.baseUrl || '');
    if (!base) return [];
    var plain = base.replace(/&fmt=[^&]*/, '');
    var j = await bg({ op: 'fetch', url: plain + '&fmt=json3', as: 'text', max: 6000000 });
    var segs = j && j.ok ? parseJson3(j.text) : [];
    if (segs.length) return segs;
    var x = await bg({ op: 'fetch', url: plain, as: 'text', max: 6000000 });
    return x && x.ok ? parseTimedXml(x.text) : [];
  }

  // The transcript panel of YouTube, opened by the script when it is not open yet. Only for the
  // video that is open in this page.
  async function ytDomTranscript() {
    var rows = document.querySelectorAll('ytd-transcript-segment-renderer');
    if (!rows.length) {
      var findBtn = function () {
        return document.querySelector('ytd-video-description-transcript-section-renderer button, button[aria-label*="ranscript"]');
      };
      var btn = findBtn();
      if (!btn) {
        var more = document.querySelector('#description-inline-expander #expand, #expand');
        if (more) more.click();
        await sleep(500);
        btn = findBtn();
      }
      if (btn) btn.click();
      for (var i = 0; i < 24 && !document.querySelectorAll('ytd-transcript-segment-renderer').length; i++) await sleep(250);
      rows = document.querySelectorAll('ytd-transcript-segment-renderer');
    }
    var out = [];
    for (var j = 0; j < rows.length; j++) {
      var ts = rows[j].querySelector('.segment-timestamp');
      var tx = rows[j].querySelector('.segment-text');
      if (!ts || !tx) continue;
      var s = tx.textContent.replace(/\s+/g, ' ').trim();
      if (s) out.push([secs(ts.textContent.trim()), s]);
    }
    return out;
  }

  // The captions of a YouTube video, by its id (the page does not have to be open). YouTube's web
  // player now often hides the caption links behind an extra token, so the request is first made
  // the way the YouTube app for Android makes it, which does not need the token. The web player
  // answer and the transcript panel are the fallbacks.
  async function ytTranscript(vid) {
    var lang = (document.documentElement.lang || navigator.language || 'en').slice(0, 2).toLowerCase();
    var page = await bg({ op: 'fetch', url: 'https://www.youtube.com/watch?v=' + encodeURIComponent(vid) + '&hl=en', as: 'text', max: 9000000 });
    var html = page && page.ok ? page.text : '';
    var web = html ? jsonAfter(html, 'ytInitialPlayerResponse') : null;
    var keyMatch = /"INNERTUBE_API_KEY":"([^"]+)"/.exec(html);
    var apiKey = keyMatch ? keyMatch[1] : 'AIzaSyA8eiZmM1FaDVjRy-df2KTyQ_vz_yYM39w';

    var android = null;
    var resp = await bg({
      op: 'fetch',
      url: 'https://www.youtube.com/youtubei/v1/player?key=' + encodeURIComponent(apiKey) + '&prettyPrint=false',
      as: 'text',
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'User-Agent': 'com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip',
        'X-YouTube-Client-Name': '3',
        'X-YouTube-Client-Version': '20.10.38'
      },
      body: JSON.stringify({
        context: { client: { clientName: 'ANDROID', clientVersion: '20.10.38', androidSdkVersion: 30, osName: 'Android', osVersion: '11', hl: 'en', gl: 'US' } },
        videoId: vid,
        contentCheckOk: true,
        racyCheckOk: true
      }),
      max: 4000000
    });
    if (resp && resp.ok) {
      try { android = JSON.parse(resp.text); } catch (e) {}
    }

    var details = (android && android.videoDetails) || (web && web.videoDetails) || null;
    var title = (details && details.title) || '';
    var duration = details ? (parseInt(details.lengthSeconds, 10) || 0) : 0;

    var sources = [android, web];
    for (var s = 0; s < sources.length; s++) {
      var tracks = [];
      try { tracks = sources[s].captions.playerCaptionsTracklistRenderer.captionTracks || []; } catch (e) {}
      var pick = pickTrack(tracks, lang);
      if (!pick) continue;
      var segs = await readTrack(pick);
      if (segs.length) {
        return {
          ok: true,
          source: s === 0 ? 'YouTube captions (app route)' : 'YouTube captions',
          title: title,
          lang: pick.languageCode || '',
          auto: pick.kind === 'asr',
          duration: duration,
          segs: segs
        };
      }
    }

    if (isYouTube() && ytIdFromUrl(location.href) === vid) {
      var dom = await ytDomTranscript();
      if (dom && dom.length) {
        return { ok: true, source: 'YouTube transcript panel', title: title || document.title, lang: '', auto: false, duration: duration, segs: dom };
      }
    }
    return { ok: false, title: title, msg: 'This video has no captions that could be read.' };
  }

  // A normal video element: its caption files, or the cues of its text tracks.
  async function htmlTranscript(v) {
    if (!v) return null;
    var lang = (document.documentElement.lang || navigator.language || 'en').slice(0, 2).toLowerCase();
    var isCap = function (k) { return !k || k === 'subtitles' || k === 'captions'; };
    var els = Array.prototype.slice.call(v.querySelectorAll('track[src]')).filter(function (t) { return isCap(t.kind); });
    var best = null;
    for (var i = 0; i < els.length && !best; i++) {
      if (String(els[i].srclang || '').slice(0, 2).toLowerCase() === lang) best = els[i];
    }
    if (!best) best = els[0] || null;
    if (best) {
      var r = await bg({ op: 'fetch', url: best.src, as: 'text', max: 3000000 });
      if (r && r.ok && r.text) {
        var segs = parseVtt(r.text);
        if (segs.length) {
          return { ok: true, source: 'video captions', title: document.title, lang: best.srclang || '', auto: false, duration: Math.round(v.duration || 0) || 0, segs: segs };
        }
      }
    }
    var tts = Array.prototype.slice.call(v.textTracks || []).filter(function (t) { return isCap(t.kind); });
    for (var k = 0; k < tts.length; k++) {
      var tt = tts[k];
      var was = tt.mode;
      if (was === 'disabled') tt.mode = 'hidden';
      await sleep(700);
      var out = [];
      var cues = tt.cues || [];
      for (var c = 0; c < cues.length; c++) {
        var s = String(cues[c].text || '').replace(/<[^>]+>/g, '').replace(/\s+/g, ' ').trim();
        if (s) out.push([Math.round(cues[c].startTime), s]);
      }
      if (was === 'disabled') tt.mode = was;
      if (out.length) {
        return { ok: true, source: 'video text track', title: document.title, lang: tt.language || '', auto: false, duration: Math.round(v.duration || 0) || 0, segs: out };
      }
    }
    return null;
  }

  // target says which video: { kind: 'youtube', id } or { kind: 'dom', n } (a video element of this
  // frame). Without a target, the main video of the page.
  async function getTranscript(target) {
    var result = null;
    if (target && target.kind === 'youtube') {
      result = await ytTranscript(target.id);
    } else if (target && target.kind === 'dom') {
      result = await htmlTranscript(document.querySelector('video[data-ai-video="' + target.n + '"]'));
    } else {
      var id = isYouTube() ? ytIdFromUrl(location.href) : null;
      if (id) result = await ytTranscript(id);
      if (!result || !result.ok) {
        var h = await htmlTranscript(document.querySelector('video'));
        if (h) result = h;
      }
    }
    if (!result) return { ok: false, msg: 'No captions were found for this video.' };
    if (result.ok && !result.title) result.title = document.title;
    return result;
  }

  // ---------------------------------------------------------------- the Ask AI button on videos
  // Touching (or hovering) a video, or a thumbnail that links to a YouTube video, shows a small
  // button on that video. Tapping it tells the app which video was meant; the app then asks the
  // user what to know and reads the captions of that video only.

  var videoSeq = 0;
  var askHost = null;
  var askTarget = null;
  var askTimer = 0;
  var lastProbe = 0;

  function pageTitleClean() {
    return String(document.title || '').replace(/ - YouTube$/, '');
  }

  // The video under a point of the screen: a video element, or a link to a YouTube video.
  function videoAt(x, y) {
    var vids = document.querySelectorAll('video');
    for (var i = 0; i < vids.length; i++) {
      var v = vids[i];
      var r = v.getBoundingClientRect();
      if (r.width < 140 || r.height < 80) continue;
      if (x < r.left || x > r.right || y < r.top || y > r.bottom) continue;
      var id = null;
      if (isYouTube()) {
        id = ytIdFromUrl(location.href);
        if (!id) continue;
      }
      if (!v.hasAttribute('data-ai-video')) v.setAttribute('data-ai-video', String(++videoSeq));
      var n = v.getAttribute('data-ai-video');
      return {
        rect: r,
        title: pageTitleClean(),
        key: id ? 'yt:' + id : 'dom:' + location.href + '#' + n,
        desc: id ? { kind: 'youtube', id: id } : { kind: 'dom', n: n }
      };
    }
    var els = document.elementsFromPoint ? document.elementsFromPoint(x, y) : [];
    for (var j = 0; j < els.length; j++) {
      var link = els[j].closest ? els[j].closest('a[href]') : null;
      if (!link) continue;
      var vid = ytIdFromUrl(link.href);
      if (!vid) continue;
      var lr = link.getBoundingClientRect();
      if (lr.width < 120 || lr.height < 60 || lr.height > window.innerHeight * 0.9) continue;
      var label = link.getAttribute('title') || link.getAttribute('aria-label') || '';
      if (!label) {
        var img = link.querySelector('img[alt]');
        if (img) label = img.getAttribute('alt');
      }
      return { rect: lr, title: clean(label || link.textContent, 120), key: 'yt:' + vid, desc: { kind: 'youtube', id: vid } };
    }
    return null;
  }

  function hideAsk() {
    clearTimeout(askTimer);
    askTarget = null;
    if (askHost) askHost.style.display = 'none';
  }

  function onAskClick(e) {
    e.preventDefault();
    e.stopPropagation();
    var t = askTarget;
    hideAsk();
    if (!t) return;
    port.postMessage({ type: 'askvideo', key: t.key, title: t.title, desc: t.desc, page: location.href });
  }

  function showAsk(t) {
    if (!askHost) {
      askHost = document.createElement('div');
      askHost.style.cssText = 'all:initial;position:fixed;z-index:2147483647;display:none;';
      var root = askHost.attachShadow({ mode: 'closed' });
      var b = document.createElement('button');
      b.textContent = '\u2728 Ask AI';
      b.style.cssText = 'all:initial;font:600 13px system-ui,sans-serif;color:#fff;background:rgba(20,20,30,.88);border:1px solid rgba(255,255,255,.5);border-radius:16px;padding:7px 12px;cursor:pointer;box-shadow:0 2px 8px rgba(0,0,0,.4);';
      b.addEventListener('click', onAskClick, true);
      root.appendChild(b);
    }
    var parent = document.fullscreenElement || document.documentElement;
    if (askHost.parentNode !== parent) parent.appendChild(askHost);
    askTarget = t;
    var r = t.rect;
    var left = Math.min(Math.max(r.left + 8, 4), Math.max(4, window.innerWidth - 110));
    var top = Math.min(Math.max(r.top, 0) + 8, Math.max(4, window.innerHeight - 40));
    askHost.style.left = left + 'px';
    askHost.style.top = top + 'px';
    askHost.style.display = 'block';
    clearTimeout(askTimer);
    askTimer = setTimeout(hideAsk, 4500);
  }

  function probe(e) {
    if (e.target === askHost) return;
    var now = Date.now();
    if (e.type !== 'pointerdown' && now - lastProbe < 150) return;
    lastProbe = now;
    var t = videoAt(e.clientX, e.clientY);
    if (t) showAsk(t);
  }
  document.addEventListener('pointerdown', probe, true);
  document.addEventListener('pointerover', probe, true);
  window.addEventListener('scroll', hideAsk, true);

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
    if (msg.op === 'capture') {
      capturePage().then(
        function (d) { port.postMessage({ type: 'reply', rid: msg.rid, data: d }); },
        function (e) { port.postMessage({ type: 'reply', rid: msg.rid, data: { ok: false, msg: String(e && e.message ? e.message : e) } }); }
      );
      return;
    }
    if (msg.op === 'transcript') {
      getTranscript(msg.target).then(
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

  // ---- Tell the app how the page is scrolled. Only changes are sent.
  //  - scroll: whether the page is at the very top (pull to refresh only works there).
  //  - scrolldir: whether the user is scrolling down (the toolbar hides) or up (it comes back).
  if (isTop) {
    var wasAtTop = true;
    var goingDown = false;
    var anchorY = 0;
    window.addEventListener('scroll', function () {
      var y = window.scrollY || (document.documentElement && document.documentElement.scrollTop) || 0;
      var atTop = y <= 2;
      if (atTop !== wasAtTop) {
        wasAtTop = atTop;
        port.postMessage({ type: 'scroll', top: atTop });
      }
      if (goingDown) {
        if (y > anchorY) {
          anchorY = y;
        } else if (anchorY - y > 16 || atTop) {
          goingDown = false;
          anchorY = y;
          port.postMessage({ type: 'scrolldir', down: false });
        }
      } else {
        if (y < anchorY) {
          anchorY = y;
        } else if (y - anchorY > 24 && y > 120) {
          goingDown = true;
          anchorY = y;
          port.postMessage({ type: 'scrolldir', down: true });
        }
      }
    }, { passive: true });
  }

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
