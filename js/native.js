/* Android uygulaması ile web arayüzü arasındaki köprü.
 * Android tarafı `window.Android` (JavascriptInterface) sağlar ve olayları
 * `window.__native.emit(ad, veri)` ile gönderir. Tarayıcıda Android yoktur. */
(function () {
  'use strict';

  const listeners = {};
  const Native = {
    get isAndroid() { return typeof window.Android !== 'undefined'; },
    on(event, fn) { (listeners[event] = listeners[event] || []).push(fn); },
    emit(event, data) { (listeners[event] || []).forEach(fn => { try { fn(data); } catch (e) { console.error(e); } }); },
    call(method, ...args) {
      if (!this.isAndroid || typeof window.Android[method] !== 'function') return null;
      return window.Android[method](...args);
    },
    callJson(method, ...args) {
      const r = this.call(method, ...args);
      try { return r ? JSON.parse(r) : null; } catch (e) { return null; }
    },
  };

  window.__native = Native;
  window.Native = Native;
  if (Native.isAndroid) document.documentElement.classList.add('is-android');
})();
