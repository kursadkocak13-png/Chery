/* Borsa Asistanı – veri: Yahoo Finance (Android'de yerel köprü ile), CSV içe aktarma, göstergeler */
(function () {
  'use strict';
  const B = (window.B = window.B || {});

  // ---------- Android köprüsü ----------
  const listeners = {};
  B.isAndroid = typeof window.Android !== 'undefined';
  window.__native = { emit(ev, d) { (listeners[ev] || []).forEach(f => { try { f(d); } catch (e) { console.error(e); } }); } };
  B.on = (ev, f) => { (listeners[ev] = listeners[ev] || []).push(f); };
  if (B.isAndroid) document.documentElement.classList.add('is-android');

  let seq = 0;
  const pending = {};
  B.on('http', d => {
    const p = d && pending[d.id];
    if (!p) return;
    delete pending[d.id];
    if (d.error) p.reject(new Error(d.error)); else p.resolve({ status: d.status, text: d.body });
  });
  /** GET isteği → {status, text}. Android'de yerel köprü (CORS yok), tarayıcıda fetch. */
  B.httpGet = function (url) {
    if (B.isAndroid && typeof window.Android.http === 'function') {
      return new Promise((resolve, reject) => {
        const id = String(++seq);
        pending[id] = { resolve, reject };
        window.Android.http(id, 'GET', url, JSON.stringify({ Accept: 'application/json' }), '', false);
      });
    }
    return fetch(url).then(async r => ({ status: r.status, text: await r.text() }));
  };

  // ---------- Sembol ----------
  /** "thyao" → "THYAO"; Yahoo için "THYAO.IS". Endeksler: XU100 → XU100.IS */
  B.cleanSymbol = s => (s || '').trim().toUpperCase().replace(/\.IS$/, '').replace(/[^A-Z0-9]/g, '');
  B.yahooSymbol = s => B.cleanSymbol(s) + '.IS';

  // ---------- Yahoo Finance ----------
  const memo = new Map();
  /** Günlük mumlar: [{t (ms), o, h, l, c, v}] — eskiden yeniye */
  B.fetchBars = async function (symbol, range = '5y') {
    const sym = B.cleanSymbol(symbol);
    if (!sym) throw new Error('Hisse kodu girin (ör. THYAO).');
    const key = sym + '|' + range;
    const hit = memo.get(key);
    if (hit && Date.now() - hit.at < 10 * 60 * 1000) return hit.data;
    const url = `https://query1.finance.yahoo.com/v8/finance/chart/${encodeURIComponent(B.yahooSymbol(sym))}?range=${range}&interval=1d&includePrePost=false&events=div%2Csplit`;
    let r;
    try {
      r = await B.httpGet(url);
    } catch (e) {
      throw new Error(B.isAndroid
        ? 'Veri alınamadı. İnternet bağlantısını kontrol edin.'
        : 'Tarayıcı Yahoo verisine doğrudan erişemiyor. Android uygulamasını kullanın ya da CSV dosyası içe aktarın.');
    }
    let j;
    try { j = JSON.parse(r.text); } catch (e) { throw new Error(`Veri okunamadı (HTTP ${r.status}).`); }
    const res = j && j.chart && j.chart.result && j.chart.result[0];
    if (!res) {
      const msg = j && j.chart && j.chart.error && j.chart.error.description;
      throw new Error(/not found|No data/i.test(msg || '') || r.status === 404 ? `"${sym}" bulunamadı. Kodu kontrol edin.` : `Veri alınamadı${msg ? ': ' + msg : ''}.`);
    }
    const data = B.parseYahoo(res);
    if (data.bars.length < 30) throw new Error(`"${sym}" için yeterli geçmiş veri yok.`);
    data.symbol = sym;
    memo.set(key, { at: Date.now(), data });
    return data;
  };

  B.parseYahoo = function (res) {
    const ts = res.timestamp || [];
    const q = (res.indicators && res.indicators.quote && res.indicators.quote[0]) || {};
    const bars = [];
    for (let i = 0; i < ts.length; i++) {
      const o = q.open[i], h = q.high[i], l = q.low[i], c = q.close[i];
      if (o == null || h == null || l == null || c == null || !(c > 0)) continue; // tatil / eksik
      bars.push({ t: ts[i] * 1000, o, h: Math.max(h, o, c), l: Math.min(l, o, c), c, v: (q.volume && q.volume[i]) || 0 });
    }
    const meta = res.meta || {};
    return { bars, currency: meta.currency || 'TRY', name: meta.longName || meta.shortName || '', source: 'Yahoo Finance' };
  };

  // ---------- CSV (TradingView, Investing.com, Excel) ----------
  function num(s) {
    if (s == null) return NaN;
    s = String(s).trim().replace(/["\s]/g, '');
    if (!s) return NaN;
    let mult = 1;
    const suf = s.slice(-1).toUpperCase();
    if (suf === 'K') { mult = 1e3; s = s.slice(0, -1); } else if (suf === 'M') { mult = 1e6; s = s.slice(0, -1); } else if (suf === 'B') { mult = 1e9; s = s.slice(0, -1); }
    // 1.234,56 (TR) veya 1,234.56 (EN)
    const lc = s.lastIndexOf(','), ld = s.lastIndexOf('.');
    if (lc > ld) s = s.replace(/\./g, '').replace(',', '.');
    else s = s.replace(/,/g, '');
    return parseFloat(s) * mult;
  }
  function parseDate(s) {
    s = String(s).trim().replace(/"/g, '');
    if (/^\d{9,13}$/.test(s)) return +s < 1e11 ? +s * 1000 : +s; // unix
    let m = /^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})/.exec(s);
    if (m) return Date.UTC(+m[1], +m[2] - 1, +m[3]);
    m = /^(\d{1,2})[-/.](\d{1,2})[-/.](\d{4})/.exec(s); // gg.aa.yyyy (TR)
    if (m) return Date.UTC(+m[3], +m[2] - 1, +m[1]);
    const d = Date.parse(s);
    return isNaN(d) ? NaN : d;
  }
  function splitLine(line, sep) {
    const out = [];
    let cur = '', q = false;
    for (const ch of line) {
      if (ch === '"') q = !q;
      else if (ch === sep && !q) { out.push(cur); cur = ''; }
      else cur += ch;
    }
    out.push(cur);
    return out;
  }
  B.parseCSV = function (text) {
    const lines = text.replace(/^﻿/, '').split(/\r?\n/).filter(l => l.trim());
    if (lines.length < 2) throw new Error('CSV dosyası boş.');
    const head = lines[0];
    const sep = (head.match(/;/g) || []).length > (head.match(/,/g) || []).length ? ';' : (head.includes('\t') ? '\t' : ',');
    const cols = splitLine(head, sep).map(c => c.trim().replace(/"/g, '').toLocaleLowerCase('tr'));
    const find = (...names) => cols.findIndex(c => names.some(n => c === n || c.startsWith(n)));
    const iT = find('date', 'time', 'tarih', 'zaman');
    const iO = find('open', 'açılış', 'acilis');
    const iH = find('high', 'yüksek', 'yuksek');
    const iL = find('low', 'düşük', 'dusuk');
    const iC = find('close', 'şimdi', 'simdi', 'kapanış', 'kapanis', 'son', 'price', 'fiyat');
    const iV = find('volume', 'vol', 'hac', 'hacim');
    if (iT < 0 || iC < 0) throw new Error('CSV\'de tarih ve kapanış sütunu bulunamadı.');
    const bars = [];
    for (let k = 1; k < lines.length; k++) {
      const f = splitLine(lines[k], sep);
      const t = parseDate(f[iT]);
      const c = num(f[iC]);
      if (isNaN(t) || !(c > 0)) continue;
      const o = iO >= 0 ? num(f[iO]) : c, h = iH >= 0 ? num(f[iH]) : c, l = iL >= 0 ? num(f[iL]) : c;
      bars.push({ t, o: o > 0 ? o : c, h: Math.max(h > 0 ? h : c, o > 0 ? o : c, c), l: Math.min(l > 0 ? l : c, o > 0 ? o : c, c), c, v: iV >= 0 ? (num(f[iV]) || 0) : 0 });
    }
    bars.sort((a, b) => a.t - b.t);
    // aynı güne ait tekrarları at
    const out = bars.filter((b, i) => i === 0 || Math.floor(b.t / 864e5) !== Math.floor(bars[i - 1].t / 864e5));
    if (out.length < 30) throw new Error('CSV\'de en az 30 günlük veri olmalı (bulunan: ' + out.length + ').');
    return { bars: out, currency: 'TRY', name: '', source: 'CSV' };
  };

  // ---------- Göstergeler ----------
  B.ema = function (vals, n) {
    const out = new Array(vals.length).fill(NaN);
    const k = 2 / (n + 1);
    let prev = NaN, sum = 0;
    for (let i = 0; i < vals.length; i++) {
      if (i < n - 1) { sum += vals[i]; continue; }
      if (i === n - 1) { sum += vals[i]; prev = sum / n; out[i] = prev; continue; }
      prev = vals[i] * k + prev * (1 - k);
      out[i] = prev;
    }
    return out;
  };
  /** Wilder ATR */
  B.atr = function (bars, n) {
    const out = new Array(bars.length).fill(NaN);
    let prev = NaN, sum = 0;
    for (let i = 0; i < bars.length; i++) {
      const b = bars[i];
      const tr = i === 0 ? b.h - b.l : Math.max(b.h - b.l, Math.abs(b.h - bars[i - 1].c), Math.abs(b.l - bars[i - 1].c));
      if (i < n) { sum += tr; if (i === n - 1) { prev = sum / n; out[i] = prev; } continue; }
      prev = (prev * (n - 1) + tr) / n;
      out[i] = prev;
    }
    return out;
  };
  B.rsi = function (vals, n = 14) {
    const out = new Array(vals.length).fill(NaN);
    let g = 0, l = 0;
    for (let i = 1; i < vals.length; i++) {
      const d = vals[i] - vals[i - 1];
      const up = Math.max(d, 0), dn = Math.max(-d, 0);
      if (i <= n) { g += up; l += dn; if (i === n) { g /= n; l /= n; out[i] = l === 0 ? 100 : 100 - 100 / (1 + g / l); } continue; }
      g = (g * (n - 1) + up) / n; l = (l * (n - 1) + dn) / n;
      out[i] = l === 0 ? 100 : 100 - 100 / (1 + g / l);
    }
    return out;
  };

  // ---------- Biçimleme ----------
  B.fmt = (v, d = 2) => (v == null || isNaN(v) ? '–' : v.toLocaleString('tr-TR', { minimumFractionDigits: d, maximumFractionDigits: d }));
  B.fmtTL = (v, d = 0) => (v == null || isNaN(v) ? '–' : v.toLocaleString('tr-TR', { minimumFractionDigits: d, maximumFractionDigits: d }) + ' ₺');
  B.fmtPct = (v, d = 1) => (v == null || isNaN(v) ? '–' : (v > 0 ? '+' : '') + (v * 100).toLocaleString('tr-TR', { minimumFractionDigits: d, maximumFractionDigits: d }) + '%');
  B.fmtDate = t => new Date(t).toLocaleDateString('tr-TR', { day: '2-digit', month: '2-digit', year: 'numeric', timeZone: 'UTC' });

  // BIST 30 (örnek liste – endeks bileşimi dönem dönem değişir; uygulamada düzenlenebilir)
  B.BIST30 = ['AKBNK', 'ALARK', 'ARCLK', 'ASELS', 'ASTOR', 'BIMAS', 'EKGYO', 'ENKAI', 'EREGL', 'FROTO', 'GARAN', 'GUBRF',
    'HEKTS', 'ISCTR', 'KCHOL', 'KONTR', 'KRDMD', 'MGROS', 'OYAKC', 'PETKM', 'PGSUS', 'SAHOL', 'SASA', 'SISE', 'TAVHL',
    'TCELL', 'THYAO', 'TOASO', 'TUPRS', 'YKBNK'];

  // ---------- Kalıcı kayıt ----------
  B.store = {
    get(k, d) { try { const v = localStorage.getItem('ba.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
    set(k, v) { try { localStorage.setItem('ba.' + k, JSON.stringify(v)); } catch (e) { /* yok say */ } },
  };
})();
