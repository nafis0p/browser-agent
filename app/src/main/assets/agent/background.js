// Loads files for the page scripts with the add-on's own rights, so it may reach other sites.
// Used for the offline copy of a page (images, style sheets, fonts) and for reading the captions of
// videos (web pages and caption files of other sites, and POST requests to the YouTube app interface).
//
// Message: { op: 'fetch', url, as: 'text' | 'data', max, method, headers, body, credentials }
// credentials is include (cookies are sent, the default) or omit.

browser.runtime.onMessage.addListener(function (msg) {
  if (!msg || msg.op !== 'fetch') return undefined;
  return load(msg);
});

function toDataUrl(blob) {
  return new Promise(function (resolve, reject) {
    var reader = new FileReader();
    reader.onload = function () { resolve(reader.result); };
    reader.onerror = function () { reject(reader.error); };
    reader.readAsDataURL(blob);
  });
}

async function load(msg) {
  var timer;
  try {
    var ctrl = new AbortController();
    timer = setTimeout(function () { ctrl.abort(); }, 25000);
    var init = { credentials: msg.credentials || 'include', signal: ctrl.signal, redirect: 'follow' };
    if (msg.method) init.method = msg.method;
    if (msg.headers) init.headers = msg.headers;
    if (msg.body) init.body = msg.body;
    var resp = await fetch(msg.url, init);
    if (!resp.ok) return { ok: false, error: 'HTTP ' + resp.status };
    var max = msg.max;
    var len = parseInt(resp.headers.get('content-length') || '0', 10);
    if (max && len > max) return { ok: false, error: 'too big' };
    var blob = await resp.blob();
    if (max && blob.size > max) return { ok: false, error: 'too big' };
    if (msg.as === 'text') return { ok: true, text: await blob.text(), size: blob.size };
    return { ok: true, data: await toDataUrl(blob), size: blob.size };
  } catch (e) {
    return { ok: false, error: String(e && e.message ? e.message : e) };
  } finally {
    clearTimeout(timer);
  }
}
