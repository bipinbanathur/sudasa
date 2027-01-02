// Runs inside every website before its own scripts. Removes video, sound, frames, adverts and things that cover the page.
(function () {
  if (window.__sudasaClean) return;
  var on = true;
  var blocked = 'video,audio,iframe,frame,embed,object';
  var adverts = [
    'ins.adsbygoogle', 'amp-ad', 'amp-embed', 'amp-sticky-ad', '[id^="google_ads_"]', '[id^="div-gpt-ad"]', '[id*="gpt-ad" i]', '[data-google-query-id]', '[data-ad-slot]', '[data-ad-unit]',
    '[data-adunit]', '[id^="taboola" i]', '[class*="taboola" i]', '[class^="OUTBRAIN" i]', '[id^="outbrain" i]', '.trc_related_container', '[id^="ad-slot" i]', '[id^="ad_slot" i]', '[class~="ad" i]', '[class~="ads" i]',
    '[id="ad" i]', '[id="ads" i]', '[id^="ad-container" i]', '[class*="ad-container" i]', '[class*="ad-slot" i]', '[class*="ad-wrapper" i]', '[class*="ad-banner" i]', '[class*="banner-ad" i]', '[class*="ad-unit" i]',
    '[class*="adsbox" i]', '[class*="advert" i]', '[id*="advert" i]', '[aria-label="Advertisement" i]', '[class*="sponsored" i]', '[class*="sticky-ad" i]', 'a[href*="doubleclick.net"]', 'a[href*="googleadservices.com"]'
  ].map(function (s) { return 'html:not(.sudasa-off) ' + s + ':not(html):not(body):not(article):not(main)'; }).join(',');
  var css = blocked.split(',').map(function (s) { return 'html ' + s; }).join(',') + '{display:none!important}' + adverts + '{display:none!important}'
    + 'html:not(.sudasa-off) .sudasa-hidden{display:none!important}html:not(.sudasa-off).sudasa-scroll,html:not(.sudasa-off).sudasa-scroll body{overflow:auto!important;position:static!important}';

  window.open = function () { return null; };
  window.alert = function () { };
  window.confirm = function () { return false; };
  window.prompt = function () { return null; };
  window.print = function () { };
  var media = window.HTMLMediaElement && HTMLMediaElement.prototype;
  if (media) {
    media.play = function () { return Promise.reject(new Error('Sound and video are turned off')); };
    media.load = function () { };
  }
  try { window.AudioContext = window.webkitAudioContext = undefined; } catch (e) { }
  try { window.Notification = undefined; } catch (e) { }

  function drop(e) {
    try { if (e.pause) e.pause(); } catch (x) { }
    e.removeAttribute('src');
    e.remove();
  }
  function clean(n) {
    if (n.nodeType !== 1 && n.nodeType !== 9) return;
    if (n.nodeType === 1 && n.matches(blocked)) { drop(n); return; }
    n.querySelectorAll(blocked).forEach(drop);
  }
  function style() {
    var root = document.head || document.documentElement;
    if (!root || document.getElementById('sudasa-style')) return;
    var s = document.createElement('style');
    s.id = 'sudasa-style';
    s.textContent = css;
    root.appendChild(s);
  }

  var words = /cookie|consent|gdpr|subscri|newsletter|notif|push|popup|pop-up|modal|overlay|interstitial|install|app-?(banner|promo|download)|sticky-?(ad|bottom)|promo|advert/i;
  // What floats above the page: dialogs in the middle, and strips at the bottom. Menus at the top stay.
  function uncover() {
    if (!on || !document.body) return;
    var w = innerWidth, h = innerHeight, seen = [], found = false, all = document.body.innerText.length;
    [[.5, .5], [.5, .3], [.25, .5], [.75, .5], [.5, .97], [.1, .97], [.9, .97], [.5, .85], [.95, .6], [.9, .8]].forEach(function (p) {
      document.elementsFromPoint(w * p[0], h * p[1]).forEach(function (e) { if (seen.indexOf(e) < 0) seen.push(e); });
    });
    seen.forEach(function (e) {
      for (; e && e !== document.body && e !== document.documentElement; e = e.parentElement) {
        var position = getComputedStyle(e).position;
        if (position !== 'fixed' && position !== 'sticky') continue;
        var r = e.getBoundingClientRect(), share = r.width * r.height / (w * h), text = (e.innerText || '').length;
        if (text > 600 && text > all * .4 || e.matches('main,article,nav,header') || e.querySelector('main,article')) continue;
        var named = words.test(e.id + ' ' + (e.getAttribute('class') || '') + ' ' + (e.innerText || '').slice(0, 400));
        var centre = share > .2 && r.top < h * .6 && r.bottom > h * .4, strip = r.bottom > h - 5 && r.top > h * .55;
        if (position === 'fixed' && (centre || strip && (named || e.querySelector('img,canvas'))) || position === 'sticky' && strip && named) {
          e.classList.add('sudasa-hidden');
          found = true;
        }
      }
    });
    if (found) document.documentElement.classList.add('sudasa-scroll');
  }

  new MutationObserver(function (all) {
    style();
    all.forEach(function (m) { m.addedNodes.forEach(clean); });
  }).observe(document, { childList: true, subtree: true });
  clean(document);
  style();
  [500, 1500, 3000, 6000, 10000, 20000, 40000].forEach(function (t) { setTimeout(uncover, t); });
  var waiting = 0;
  addEventListener('scroll', function () {
    if (waiting) return;
    waiting = setTimeout(function () { waiting = 0; uncover(); }, 700);
  }, { passive: true });
  // Links that would open a new window open here.
  document.addEventListener('click', function (e) {
    var a = e.target.closest && e.target.closest('a[target]');
    if (a) a.removeAttribute('target');
  }, true);
  window.__sudasaClean = function (wanted) {
    on = wanted;
    document.documentElement.classList.toggle('sudasa-off', !wanted);
    if (wanted) uncover();
  };
})();
