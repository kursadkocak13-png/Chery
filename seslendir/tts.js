/* Seslendirme motorları ve metni cümlelere bölme.
 *
 * - Tarayıcıda: Web Speech API (speechSynthesis)
 * - Android uygulamasında: cihazın kendi ses motoru (android.speech.tts), `window.Android` köprüsü ile.
 *   Android WebView speechSynthesis desteklemediği için yerel motor şarttır.
 *
 * Her iki motor da aynı arayüzü sunar:
 *   init(onVoices)                 → onVoices([{id, name, lang, local}], bilgi)
 *   speak(metin, {voice, rate, pitch}, {onStart, onEnd, onBoundary(index, uzunluk), onError(mesaj)})
 *   stop()
 */
(function () {
  'use strict';

  // ---------- Android köprüsü ----------
  const listeners = {};
  const isAndroid = typeof window.Android !== 'undefined';
  window.__native = {
    emit(event, data) {
      (listeners[event] || []).forEach(fn => { try { fn(data); } catch (e) { console.error(e); } });
    },
  };
  function on(event, fn) { (listeners[event] = listeners[event] || []).push(fn); }
  function callJson(method, ...args) {
    if (!isAndroid || typeof window.Android[method] !== 'function') return null;
    try { return JSON.parse(window.Android[method](...args) || 'null'); } catch (e) { return null; }
  }
  if (isAndroid) document.documentElement.classList.add('is-android');

  // ---------- Cümlelere bölme ----------
  // Uzun cümleler virgül/boşluktan bölünür: bazı tarayıcılar uzun konuşmaları yarıda keser
  // ve kısa parçalar vurgulama ile ileri/geri atlamayı kolaylaştırır.
  const MAX = 220;
  const END = '.!?…';
  const CLOSE = '.!?…"\'”’)]»';
  const SPACE = /\s/;
  const WORDY = /[\p{L}\p{N}]/u;
  // Sonundaki nokta cümle bitirmeyen kısaltmalar ve baş harfler ("Dr. Ahmet", "A. Yılmaz")
  const ABBR = new Set(['dr', 'prof', 'doç', 'doc', 'av', 'sn', 'sayın', 'bkz', 'örn', 'orn', 'yrd', 'op', 'uzm',
    'mah', 'cad', 'sok', 'sk', 'apt', 'no', 'tel', 'şti', 'ltd', 'st', 'mr', 'mrs', 'ms', 'vd', 'krş', 'hz', 'gen', 'alb', 'çev', 'yay']);
  function isAbbrev(text, dot) {
    let k = dot;
    while (k > 0 && /[\p{L}]/u.test(text[k - 1])) k--;
    const word = text.slice(k, dot);
    if (!word) return false;
    if (word.length === 1 && word === word.toLocaleUpperCase('tr')) return true;
    return ABBR.has(word.toLocaleLowerCase('tr'));
  }

  function splitSentences(text) {
    const segs = [];
    const n = text.length;

    function push(a, b) {
      while (a < b && SPACE.test(text[a])) a++;
      while (b > a && SPACE.test(text[b - 1])) b--;
      if (b <= a || !WORDY.test(text.slice(a, b))) return;
      while (b - a > MAX) {
        const part = text.slice(a, a + MAX);
        let cut = Math.max(part.lastIndexOf(', '), part.lastIndexOf('; '), part.lastIndexOf(': '));
        if (cut < MAX * 0.4) cut = part.lastIndexOf(' ');
        cut = cut <= 0 ? MAX : cut + 1;
        let e = a + cut;
        while (e > a && SPACE.test(text[e - 1])) e--;
        segs.push({ start: a, end: e });
        a += cut;
        while (a < b && SPACE.test(text[a])) a++;
      }
      if (b > a) segs.push({ start: a, end: b });
    }

    let s = 0;
    for (let i = 0; i < n; i++) {
      const c = text[i];
      if (c === '\n') { push(s, i); s = i + 1; continue; }
      if (END.includes(c)) {
        if (c === '.' && text[i + 1] !== '.' && isAbbrev(text, i)) continue;
        let j = i + 1;
        while (j < n && CLOSE.includes(text[j])) j++;
        if (j >= n || SPACE.test(text[j])) { push(s, j); s = j; i = j - 1; }
      }
    }
    push(s, n);
    return segs;
  }

  // ---------- Duraklama işaretleri: "[ara 1,5 sn]" ----------
  const PAUSE_RE = /\[\s*ara\s*(\d+(?:[.,]\d+)?)\s*(ms|sn|s|saniye)?\s*\]/gi;

  /** Cümleler + duraklamalar: [{start, end}] veya [{start, end, pause: ms}] */
  function buildSegments(text) {
    const out = [];
    let last = 0;
    const add = (a, b) => splitSentences(text.slice(a, b)).forEach(s => out.push({ start: s.start + a, end: s.end + a }));
    for (const m of text.matchAll(PAUSE_RE)) {
      add(last, m.index);
      const v = parseFloat(m[1].replace(',', '.'));
      const ms = (m[2] || '').toLowerCase() === 'ms' ? v : v * 1000;
      out.push({ start: m.index, end: m.index + m[0].length, pause: Math.max(100, Math.min(10000, Math.round(ms))) });
      last = m.index + m[0].length;
    }
    add(last, text.length);
    return out;
  }

  // ---------- Telaffuz sözlüğü ----------
  /**
   * entries: [{from, to}] → (metin) → {out, map(start, len) → {start, len} özgün metinde}
   * Tam kelime, büyük/küçük harf duyarsız eşleşir. Motorun bildirdiği kelime konumları
   * özgün metne geri çevrilebilsin diye karakter eşlemesi tutulur.
   */
  function makeDictionary(entries) {
    const list = (entries || []).filter(e => e && e.from && e.from.trim() && typeof e.to === 'string');
    if (!list.length) return t => ({ out: t, map: (s, l) => ({ start: s, len: l }) });
    const esc = s => s.trim().replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    list.sort((a, b) => b.from.length - a.from.length);
    const re = new RegExp('(?<![\\p{L}\\p{N}])(?:' + list.map(e => esc(e.from)).join('|') + ')(?![\\p{L}\\p{N}])', 'giu');
    const lookup = new Map(list.map(e => [e.from.trim().toLocaleLowerCase('tr'), e.to]));
    return text => {
      let out = '';
      const a = []; // out karakteri → özgün başlangıç
      const b = []; // out karakteri → özgün bitiş
      let pos = 0;
      const copy = (s, e) => { for (let i = s; i < e; i++) { a.push(i); b.push(i + 1); } out += text.slice(s, e); };
      for (const m of text.matchAll(re)) {
        const to = lookup.get(m[0].toLocaleLowerCase('tr'));
        if (to == null) continue;
        copy(pos, m.index);
        for (let i = 0; i < to.length; i++) { a.push(m.index); b.push(m.index + m[0].length); }
        out += to;
        pos = m.index + m[0].length;
      }
      if (pos === 0) return { out: text, map: (s, l) => ({ start: s, len: l }) };
      copy(pos, text.length);
      return {
        out,
        map(s, l) {
          if (!a.length) return { start: 0, len: 0 };
          const si = Math.max(0, Math.min(a.length - 1, s));
          const ei = Math.max(si, Math.min(a.length - 1, s + Math.max(1, l) - 1));
          return { start: a[si], len: b[ei] - a[si] };
        },
      };
    };
  }

  // ---------- Tarayıcı motoru ----------
  const WebEngine = {
    kind: 'web',
    available: 'speechSynthesis' in window && typeof SpeechSynthesisUtterance !== 'undefined',
    _voices: [],
    _tok: 0,

    init(onVoices) {
      if (!this.available) { onVoices([], { ready: true, error: 'unsupported' }); return; }
      let reported = false;
      const load = () => {
        const list = speechSynthesis.getVoices();
        if (!list.length) return;
        reported = true;
        this._voices = list;
        onVoices(list.map(v => ({ id: v.voiceURI, name: v.name, lang: v.lang, local: v.localService })), { ready: true });
      };
      load();
      speechSynthesis.addEventListener('voiceschanged', load);
      // Bazı tarayıcılar hiç ses yüklemez
      setTimeout(() => { if (!reported) onVoices([], { ready: true }); }, 2500);
    },

    speak(text, o, h) {
      this.stop();
      const tok = this._tok;
      const u = new SpeechSynthesisUtterance(text);
      const v = this._voices.find(x => x.voiceURI === o.voice);
      if (v) { u.voice = v; u.lang = v.lang; } else { u.lang = 'tr-TR'; }
      u.rate = o.rate;
      u.pitch = o.pitch;
      u.onstart = () => { if (tok === this._tok) h.onStart(); };
      u.onend = () => { if (tok === this._tok) h.onEnd(); };
      u.onerror = e => {
        if (tok !== this._tok || e.error === 'interrupted' || e.error === 'canceled') return;
        h.onError(e.error === 'not-allowed' ? 'Tarayıcı sesi engelledi, tekrar dokunun.' : 'Seslendirme hatası: ' + e.error);
      };
      u.onboundary = e => {
        if (tok === this._tok && e.name === 'word') h.onBoundary(e.charIndex, e.charLength || 0);
      };
      this._u = u; // Chrome'da çöp toplayıcı konuşmayı yarıda kesmesin
      speechSynthesis.speak(u);
    },

    stop() {
      this._tok++;
      if (this.available) speechSynthesis.cancel();
    },
  };

  // ---------- Android motoru ----------
  const AndroidEngine = {
    kind: 'android',
    available: isAndroid,
    _tok: 0,
    _cur: null,

    init(onVoices) {
      on('ttsReady', d => onVoices((d && d.voices) || [], d || {}));
      const st = callJson('ttsState');
      if (st && st.ready) onVoices(st.voices || [], st);
    },

    speak(text, o, h) {
      const id = String(++this._tok);
      this._cur = { id, h };
      window.Android.ttsSpeak(id, text, o.rate, o.pitch, o.voice || '');
    },

    stop() {
      this._tok++;
      this._cur = null;
      window.Android.ttsStop();
    },
  };
  on('tts', d => {
    const c = AndroidEngine._cur;
    if (!d || !c || d.id !== c.id) return;
    if (d.ev === 'start') c.h.onStart();
    else if (d.ev === 'done') c.h.onEnd();
    else if (d.ev === 'range') c.h.onBoundary(d.start, d.end - d.start);
    else if (d.ev === 'error') c.h.onError(d.msg || 'Seslendirme hatası');
  });

  window.TTS = {
    engine: isAndroid ? AndroidEngine : WebEngine, // cihaz motoru
    isAndroid,
    on,
    callJson,
    splitSentences,
    buildSegments,
    makeDictionary,
    PAUSE_RE,
  };
})();
