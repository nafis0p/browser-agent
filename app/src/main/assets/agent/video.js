// Everything about videos: the Ask AI button on videos and YouTube thumbnails, and reading the
// captions of a video. It runs before content.js in the same page and offers window.__videoInit,
// which content.js calls once with its connection to the app.
//
// Reading YouTube captions: the web player's caption links need a token that only the YouTube
// player can make, so the request is made the way the YouTube apps make it (Android VR, Android and
// iOS clients), which do not need it. The transcript request that the YouTube page itself uses and
// the page's own transcript panel are the fallbacks. When everything fails, the answer says which
// step failed.

window.__videoInit = function (env) {
  var port = env.port;
  var isTop = env.isTop;
  var clean = env.clean;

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

  // The value of the first property with this name, anywhere in a nested object.
  function findKey(obj, key, depth) {
    if (!obj || typeof obj !== 'object' || depth > 16) return null;
    if (Object.prototype.hasOwnProperty.call(obj, key)) return obj[key];
    for (var k in obj) {
      var r = findKey(obj[k], key, depth + 1);
      if (r) return r;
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
    var j = await bg({ op: 'fetch', url: plain + '&fmt=json3', as: 'text', max: 6000000, credentials: 'omit' });
    var segs = j && j.ok ? parseJson3(j.text) : [];
    if (segs.length) return segs;
    var x = await bg({ op: 'fetch', url: plain, as: 'text', max: 6000000, credentials: 'omit' });
    return x && x.ok ? parseTimedXml(x.text) : [];
  }

  // The answer of the transcript request that the YouTube page itself makes.
  function parseTranscriptPanel(resp) {
    var list = findKey(resp, 'initialSegments', 0);
    var out = [];
    if (!list) return out;
    for (var i = 0; i < list.length; i++) {
      var r = list[i].transcriptSegmentRenderer;
      if (!r) continue;
      var runs = (r.snippet && r.snippet.runs) || [];
      var s = runs.map(function (x) { return x.text || ''; }).join('').replace(/\s+/g, ' ').trim();
      if (s) out.push([Math.round((parseInt(r.startMs, 10) || 0) / 1000), s]);
    }
    return out;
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

  // The clients that the YouTube apps use. They are asked one after the other.
  var CLIENTS = [
    {
      name: 'Android VR',
      num: '28',
      version: '1.60.19',
      ua: 'com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip',
      ctx: { clientName: 'ANDROID_VR', clientVersion: '1.60.19', deviceMake: 'Oculus', deviceModel: 'Quest 3', androidSdkVersion: 32, osName: 'Android', osVersion: '12L', hl: 'en', gl: 'US' }
    },
    {
      name: 'Android',
      num: '3',
      version: '20.10.38',
      ua: 'com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip',
      ctx: { clientName: 'ANDROID', clientVersion: '20.10.38', androidSdkVersion: 30, osName: 'Android', osVersion: '11', hl: 'en', gl: 'US' }
    },
    {
      name: 'iOS',
      num: '5',
      version: '20.10.4',
      ua: 'com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)',
      ctx: { clientName: 'IOS', clientVersion: '20.10.4', deviceMake: 'Apple', deviceModel: 'iPhone16,2', osName: 'iPhone', osVersion: '18.3.2.22D82', hl: 'en', gl: 'US' }
    }
  ];

  // The captions of a YouTube video, by its id (the page does not have to be open).
  async function ytTranscript(vid) {
    var lang = (document.documentElement.lang || navigator.language || 'en').slice(0, 2).toLowerCase();
    var diag = [];
    var title = '';
    var desc = '';
    var duration = 0;

    function note(details) {
      if (!details) return;
      if (!title) title = details.title || '';
      if (!desc) desc = details.shortDescription || '';
      if (!duration) duration = parseInt(details.lengthSeconds, 10) || 0;
    }
    function done(segs, source, track) {
      return {
        ok: true,
        source: source,
        title: title || document.title,
        lang: (track && track.languageCode) || '',
        auto: !!(track && track.kind === 'asr'),
        duration: duration,
        segs: segs
      };
    }

    // 1) The watch page: title, description and the data for the transcript request.
    var page = await bg({ op: 'fetch', url: 'https://www.youtube.com/watch?v=' + encodeURIComponent(vid) + '&hl=en', as: 'text', max: 9000000 });
    var html = page && page.ok ? page.text : '';
    diag.push('page ' + (page && page.ok ? 'ok' : ((page && page.error) || 'no answer')));
    var web = html ? jsonAfter(html, 'ytInitialPlayerResponse') : null;
    if (web) note(web.videoDetails);
    var keyMatch = /"INNERTUBE_API_KEY":"([^"]+)"/.exec(html);
    var apiKey = keyMatch ? keyMatch[1] : 'AIzaSyA8eiZmM1FaDVjRy-df2KTyQ_vz_yYM39w';
    var verMatch = /"INNERTUBE_CLIENT_VERSION":"([^"]+)"/.exec(html);
    var webVersion = verMatch ? verMatch[1] : '2.20260101.00.00';

    // 2) The app clients: caption links that need no token.
    for (var c = 0; c < CLIENTS.length; c++) {
      var cl = CLIENTS[c];
      var resp = await bg({
        op: 'fetch',
        url: 'https://www.youtube.com/youtubei/v1/player?key=' + encodeURIComponent(apiKey) + '&prettyPrint=false',
        as: 'text',
        method: 'POST',
        credentials: 'omit',
        headers: {
          'Content-Type': 'application/json',
          'User-Agent': cl.ua,
          'X-YouTube-Client-Name': cl.num,
          'X-YouTube-Client-Version': cl.version
        },
        body: JSON.stringify({ context: { client: cl.ctx }, videoId: vid, contentCheckOk: true, racyCheckOk: true }),
        max: 4000000
      });
      if (!resp || !resp.ok) {
        diag.push(cl.name + ' ' + ((resp && resp.error) || 'no answer'));
        continue;
      }
      var pr = null;
      try { pr = JSON.parse(resp.text); } catch (e) {}
      if (!pr) {
        diag.push(cl.name + ' bad answer');
        continue;
      }
      note(pr.videoDetails);
      var tracks = [];
      try { tracks = pr.captions.playerCaptionsTracklistRenderer.captionTracks || []; } catch (e) {}
      var st = pr.playabilityStatus || {};
      if (!tracks.length) {
        diag.push(cl.name + ' ' + (st.status || '?') + (st.reason ? ' (' + String(st.reason).slice(0, 60) + ')' : '') + ', no captions listed');
        continue;
      }
      var pick = pickTrack(tracks, lang);
      var segs = await readTrack(pick);
      if (segs.length) return done(segs, 'YouTube captions (' + cl.name + ' app route)', pick);
      diag.push(cl.name + ' caption file empty');
    }

    // 3) The transcript request that the YouTube page makes for its own transcript panel.
    try {
      var data = html ? jsonAfter(html, 'ytInitialData') : null;
      var ep = data ? findKey(data, 'getTranscriptEndpoint', 0) : null;
      if (ep && ep.params) {
        var tr = await bg({
          op: 'fetch',
          url: 'https://www.youtube.com/youtubei/v1/get_transcript?key=' + encodeURIComponent(apiKey) + '&prettyPrint=false',
          as: 'text',
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ context: { client: { clientName: 'WEB', clientVersion: webVersion, hl: 'en', gl: 'US' } }, params: ep.params }),
          max: 6000000
        });
        if (tr && tr.ok) {
          var panel = parseTranscriptPanel(JSON.parse(tr.text));
          if (panel.length) return done(panel, 'YouTube transcript', null);
          diag.push('transcript request empty');
        } else {
          diag.push('transcript request ' + ((tr && tr.error) || 'no answer'));
        }
      } else {
        diag.push('no transcript on the page');
      }
    } catch (e) {
      diag.push('transcript request failed');
    }

    // 4) The caption list of the web player (usually needs a token now).
    try {
      var wtracks = web.captions.playerCaptionsTracklistRenderer.captionTracks || [];
      var wp = pickTrack(wtracks, lang);
      if (wp && String(wp.baseUrl).indexOf('exp=xpe') < 0) {
        var wsegs = await readTrack(wp);
        if (wsegs.length) return done(wsegs, 'YouTube captions (web)', wp);
      }
    } catch (e) {}

    // 5) The transcript panel of the page, when this is the video that is open.
    if (isYouTube() && ytIdFromUrl(location.href) === vid) {
      var dom = await ytDomTranscript();
      if (dom && dom.length) return done(dom, 'YouTube transcript panel', null);
      diag.push('transcript panel empty');
    }
    return {
      ok: false,
      title: title,
      msg: 'No captions could be read for this video (' + diag.join('; ') + ').',
      fallback: (title + '\n' + desc).trim().slice(0, 2500)
    };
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
    var v = null;
    if (target && target.kind === 'youtube') {
      result = await ytTranscript(target.id);
    } else {
      if (target && target.kind === 'dom') v = document.querySelector('video[data-ai-video="' + target.n + '"]');
      else v = document.querySelector('video');
      var id = (!target && isYouTube()) ? ytIdFromUrl(location.href) : null;
      if (id) result = await ytTranscript(id);
      if (!result || !result.ok) {
        var h = await htmlTranscript(v);
        if (h) result = h;
      }
    }
    if (!result) {
      // No captions: what the page says is offered instead (the app asks the user).
      return {
        ok: false,
        msg: 'This video has no captions that can be read (the page offers no caption track).',
        fallback: clean(document.title + '. ' + (document.body ? document.body.innerText : ''), 2500)
      };
    }
    if (result.ok && !result.title) result.title = document.title;
    return result;
  }

  // ---------------------------------------------------------------- the Ask AI button on videos
  // Touching (or hovering) a video, or a thumbnail that links to a YouTube video, shows a small
  // button on that video. Tapping it tells the app which video was meant; the app then asks the
  // user what to know and reads the captions of that video only.

  var videoSeq = 0;
  var askEnabled = false;
  var askRemember = true;
  var askHost = null;
  var askButton = null;
  var askTarget = null;
  var askTimer = 0;
  var lastProbe = 0;
  var askPos = null;
  var askDrag = null;
  var askDragged = false;
  var ASK_POS_KEY = 'ask_ai_pos';

  function clampNum(v, lo, hi) { return Math.min(Math.max(v, lo), hi); }

  // The place the button was dragged to, kept in the add-on's own storage (not the site's).
  try {
    browser.storage.local.get(ASK_POS_KEY).then(function (res) {
      var p = res && res[ASK_POS_KEY];
      if (p && typeof p.x === 'number' && typeof p.y === 'number') {
        askPos = { x: clampNum(p.x, 0, 1), y: clampNum(p.y, 0, 1) };
      }
    }, function () {});
  } catch (e) {}

  function placeAsk(left, top) {
    if (!askHost) return;
    var w = askHost.offsetWidth || 112;
    var h = askHost.offsetHeight || 34;
    var maxLeft = Math.max(4, window.innerWidth - w - 4);
    var maxTop = Math.max(4, window.innerHeight - h - 4);
    askHost.style.left = clampNum(left, 4, maxLeft) + 'px';
    askHost.style.top = clampNum(top, 4, maxTop) + 'px';
  }

  function saveAskPosition() {
    if (!askHost || !askRemember) return;
    var w = askHost.offsetWidth || 112;
    var h = askHost.offsetHeight || 34;
    var r = askHost.getBoundingClientRect();
    var roomX = Math.max(1, window.innerWidth - w - 8);
    var roomY = Math.max(1, window.innerHeight - h - 8);
    askPos = {
      x: clampNum((r.left - 4) / roomX, 0, 1),
      y: clampNum((r.top - 4) / roomY, 0, 1)
    };
    try {
      var rec = {};
      rec[ASK_POS_KEY] = askPos;
      browser.storage.local.set(rec);
    } catch (e) {}
  }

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
    if (askDrag) return;
    clearTimeout(askTimer);
    askTarget = null;
    if (askHost) askHost.style.display = 'none';
  }

  function onAskClick(e) {
    e.preventDefault();
    e.stopPropagation();
    if (askDragged) {
      askDragged = false;
      return;
    }
    var t = askTarget;
    hideAsk();
    if (!t) return;
    port.postMessage({ type: 'askvideo', key: t.key, title: t.title, desc: t.desc, page: location.href });
  }

  function onAskDown(e) {
    if (!askHost || !askButton || (e.button !== undefined && e.button > 0)) return;
    e.stopPropagation();
    askDragged = false;
    var r = askHost.getBoundingClientRect();
    askDrag = { id: e.pointerId, x: e.clientX, y: e.clientY, left: r.left, top: r.top };
    try { askButton.setPointerCapture(e.pointerId); } catch (err) {}
    clearTimeout(askTimer);
  }

  function onAskMove(e) {
    if (!askDrag || e.pointerId !== askDrag.id) return;
    var dx = e.clientX - askDrag.x;
    var dy = e.clientY - askDrag.y;
    if (Math.abs(dx) < 3 && Math.abs(dy) < 3) return;
    askDragged = true;
    e.preventDefault();
    e.stopPropagation();
    placeAsk(askDrag.left + dx, askDrag.top + dy);
  }

  function onAskUp(e) {
    if (!askDrag || e.pointerId !== askDrag.id) return;
    askDrag = null;
    try { askButton.releasePointerCapture(e.pointerId); } catch (err) {}
    if (askDragged) saveAskPosition();
    if (askHost && askHost.style.display !== 'none') {
      clearTimeout(askTimer);
      askTimer = setTimeout(hideAsk, 4500);
    }
  }

  function setAskEnabled(on, remember) {
    askEnabled = !!on;
    var rememberNow = remember !== false;
    if (askRemember !== rememberNow) {
      askRemember = rememberNow;
      if (!askRemember) {
        askPos = null;
        try { browser.storage.local.remove(ASK_POS_KEY); } catch (e) {}
      }
    }
    if (!askEnabled) {
      askDrag = null;
      askDragged = false;
      hideAsk();
    }
  }

  function showAsk(t) {
    if (!askEnabled || askDrag) return;
    if (!askHost) {
      askHost = document.createElement('div');
      askHost.style.cssText = 'all:initial;position:fixed;z-index:2147483647;display:none;';
      var root = askHost.attachShadow({ mode: 'closed' });
      var b = document.createElement('button');
      b.textContent = '\u2728 Ask AI';
      b.style.cssText = 'all:initial;font:600 13px system-ui,sans-serif;color:#fff;background:rgba(20,20,30,.88);border:1px solid rgba(255,255,255,.5);border-radius:16px;padding:7px 12px;cursor:grab;box-shadow:0 2px 8px rgba(0,0,0,.4);touch-action:none;user-select:none;';
      b.addEventListener('pointerdown', onAskDown, true);
      b.addEventListener('pointermove', onAskMove, true);
      b.addEventListener('pointerup', onAskUp, true);
      b.addEventListener('pointercancel', onAskUp, true);
      b.addEventListener('click', onAskClick, true);
      root.appendChild(b);
      askButton = b;
    }
    var parent = document.fullscreenElement || document.documentElement;
    if (askHost.parentNode !== parent) parent.appendChild(askHost);
    askTarget = t;
    askHost.style.display = 'block';
    var r = t.rect;
    if (askRemember && askPos) {
      var w = askHost.offsetWidth || 112;
      var h = askHost.offsetHeight || 34;
      placeAsk(
        4 + askPos.x * Math.max(0, window.innerWidth - w - 8),
        4 + askPos.y * Math.max(0, window.innerHeight - h - 8)
      );
    } else {
      placeAsk(r.left + 8, Math.max(r.top, 0) + 8);
    }
    clearTimeout(askTimer);
    askTimer = setTimeout(hideAsk, 4500);
  }

  function probe(e) {
    if (!askEnabled || askDrag || e.target === askHost) return;
    var now = Date.now();
    if (e.type !== 'pointerdown' && now - lastProbe < 150) return;
    lastProbe = now;
    var t = videoAt(e.clientX, e.clientY);
    if (t) showAsk(t);
  }
  document.addEventListener('pointerdown', probe, true);
  document.addEventListener('pointerover', probe, true);
  window.addEventListener('scroll', hideAsk, true);

  return { report: reportVideo, getTranscript: getTranscript, setAskEnabled: setAskEnabled };
};
