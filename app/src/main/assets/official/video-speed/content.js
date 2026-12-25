(function () {
  if (window.top !== window) return;
  if (document.getElementById('browser-agent-video-speed')) return;

  var speeds = [1, 1.25, 1.5, 2];
  var labels = ['1\u00d7', '1.25\u00d7', '1.5\u00d7', '2\u00d7'];
  var index = 0;

  var button = document.createElement('button');
  button.id = 'browser-agent-video-speed';
  button.type = 'button';
  button.title = 'Video speed';
  button.setAttribute('aria-label', 'Change video playback speed');
  button.textContent = labels[index];
  button.style.cssText = [
    'position:fixed', 'right:14px', 'bottom:156px', 'z-index:2147483646',
    'min-width:48px', 'height:36px', 'padding:0 10px', 'border:0', 'border-radius:18px',
    'background:#2b2a33', 'color:#ffffff', 'font:600 13px/36px sans-serif',
    'text-align:center', 'box-shadow:0 3px 12px rgba(0,0,0,.35)',
    'display:none', 'cursor:pointer', 'touch-action:manipulation', 'opacity:.92',
  ].join(';');

  function videos() {
    return document.querySelectorAll('video');
  }
  function hasVideo() {
    return videos().length > 0;
  }
  function apply() {
    var list = videos();
    for (var i = 0; i < list.length; i++) {
      try { list[i].playbackRate = speeds[index]; } catch (e) {}
    }
  }
  function mount() {
    var parent = document.body || document.documentElement;
    if (!parent) return;
    if (!button.isConnected) parent.appendChild(button);
    var show = hasVideo();
    button.style.display = show ? 'block' : 'none';
    button.textContent = labels[index];
  }
  function update() {
    mount();
  }

  button.addEventListener('click', function (event) {
    event.preventDefault();
    event.stopPropagation();
    index = (index + 1) % speeds.length;
    apply();
    mount();
  }, true);

  // Keep a chosen speed when a site starts another video in the same page.
  document.addEventListener('play', function (event) {
    var el = event.target;
    if (el && String(el.tagName).toLowerCase() === 'video') {
      try { el.playbackRate = speeds[index]; } catch (e) {}
      mount();
    }
  }, true);

  var scheduled = false;
  function queueUpdate() {
    if (scheduled) return;
    scheduled = true;
    setTimeout(function () {
      scheduled = false;
      update();
    }, 150);
  }

  if (window.MutationObserver) {
    new MutationObserver(queueUpdate).observe(document.documentElement, {
      childList: true, subtree: true,
    });
  }
  window.addEventListener('loadedmetadata', queueUpdate, true);
  window.addEventListener('resize', queueUpdate, { passive: true });
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', update, { once: true });
  }
  update();
})();
