(function () {
  if (window.top !== window) return;
  if (document.getElementById('browser-agent-back-to-top')) return;

  var button = document.createElement('button');
  button.id = 'browser-agent-back-to-top';
  button.type = 'button';
  button.title = 'Back to top';
  button.setAttribute('aria-label', 'Back to top');
  button.textContent = '\u2191';
  button.style.cssText = [
    'position:fixed', 'right:14px', 'bottom:104px', 'z-index:2147483646',
    'width:44px', 'height:44px', 'padding:0', 'border:0', 'border-radius:50%',
    'background:#2b2a33', 'color:#ffffff', 'font:600 24px/44px sans-serif',
    'text-align:center', 'box-shadow:0 3px 12px rgba(0,0,0,.35)',
    'display:none', 'cursor:pointer', 'touch-action:manipulation', 'opacity:.92',
  ].join(';');

  function mount() {
    var parent = document.body || document.documentElement;
    if (parent && !button.isConnected) parent.appendChild(button);
  }

  function currentY() {
    return window.scrollY || window.pageYOffset ||
      (document.documentElement && document.documentElement.scrollTop) ||
      (document.body && document.body.scrollTop) || 0;
  }

  var shown = false;
  function update() {
    mount();
    var show = currentY() > 480;
    if (show !== shown) {
      shown = show;
      button.style.display = show ? 'block' : 'none';
    }
  }

  button.addEventListener('click', function (event) {
    event.preventDefault();
    event.stopPropagation();
    try {
      window.scrollTo({ top: 0, left: 0, behavior: 'smooth' });
    } catch (e) {
      window.scrollTo(0, 0);
    }
    update();
  }, true);

  window.addEventListener('scroll', update, { capture: true, passive: true });
  window.addEventListener('resize', update, { passive: true });
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', update, { once: true });
  }
  update();
})();
