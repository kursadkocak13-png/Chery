/* Borsa Asistanı – canvas grafikleri: mum grafiği (EMA, işlem işaretleri, kaydır/yakınlaştır) ve sermaye eğrisi */
(function () {
  'use strict';
  const B = window.B;

  const css = name => getComputedStyle(document.documentElement).getPropertyValue(name).trim();

  function setup(canvas) {
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    const w = canvas.clientWidth, h = canvas.clientHeight;
    if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(h * dpr)) {
      canvas.width = Math.round(w * dpr); canvas.height = Math.round(h * dpr);
    }
    const c = canvas.getContext('2d');
    c.setTransform(dpr, 0, 0, dpr, 0, 0);
    return { c, w, h };
  }

  /** Mum grafiği. opts: {bars, ind, trades, levels:[{price,color,label}], params} */
  class PriceChart {
    constructor(canvas) {
      this.cv = canvas;
      this.count = 120;   // görünen mum sayısı
      this.end = 0;       // son görünen mumun indeksi (+1)
      this.data = null;
      this.hover = -1;
      this.bind();
      new ResizeObserver(() => this.draw()).observe(canvas);
    }
    set(data) {
      this.data = data;
      this.end = data.bars.length;
      this.count = Math.min(this.count, data.bars.length);
      this.draw();
    }
    bind() {
      const cv = this.cv;
      let drag = null, pinch = null;
      const barW = () => (cv.clientWidth - 56) / this.count;
      const clampEnd = () => {
        if (!this.data) return;
        const n = this.data.bars.length;
        this.count = Math.max(20, Math.min(n, Math.round(this.count)));
        this.end = Math.max(this.count, Math.min(n, Math.round(this.end)));
      };
      cv.addEventListener('pointerdown', e => {
        if (e.pointerType === 'touch') return;
        drag = { x: e.clientX, end: this.end };
        cv.setPointerCapture(e.pointerId);
      });
      cv.addEventListener('pointermove', e => {
        const r = cv.getBoundingClientRect();
        if (drag) { this.end = drag.end - (e.clientX - drag.x) / barW(); clampEnd(); }
        this.hoverAt(e.clientX - r.left);
        this.draw();
      });
      cv.addEventListener('pointerup', () => { drag = null; });
      cv.addEventListener('pointerleave', () => { this.hover = -1; this.draw(); });
      cv.addEventListener('wheel', e => {
        e.preventDefault();
        const f = e.deltaY > 0 ? 1.15 : 1 / 1.15;
        this.count *= f; clampEnd(); this.draw();
      }, { passive: false });
      // dokunmatik: tek parmak kaydır, iki parmak yakınlaştır
      cv.addEventListener('touchstart', e => {
        if (e.touches.length === 1) {
          drag = { x: e.touches[0].clientX, end: this.end };
          const r = cv.getBoundingClientRect();
          this.hoverAt(e.touches[0].clientX - r.left); this.draw();
        } else if (e.touches.length === 2) {
          drag = null;
          pinch = { d: Math.abs(e.touches[0].clientX - e.touches[1].clientX), count: this.count };
        }
      }, { passive: true });
      cv.addEventListener('touchmove', e => {
        if (pinch && e.touches.length === 2) {
          const d = Math.abs(e.touches[0].clientX - e.touches[1].clientX);
          this.count = pinch.count * (pinch.d / Math.max(20, d)); clampEnd(); this.draw();
          e.preventDefault();
        } else if (drag && e.touches.length === 1) {
          const dx = e.touches[0].clientX - drag.x;
          if (Math.abs(dx) > 4) {
            this.end = drag.end - dx / barW(); clampEnd();
            const r = cv.getBoundingClientRect();
            this.hoverAt(e.touches[0].clientX - r.left);
            this.draw();
            e.preventDefault();
          }
        }
      }, { passive: false });
      cv.addEventListener('touchend', () => { drag = null; pinch = null; });
    }
    hoverAt(x) {
      if (!this.data) return;
      const w = this.cv.clientWidth - 56;
      const k = Math.floor(x / (w / this.count));
      const i = this.end - this.count + k;
      this.hover = k >= 0 && k < this.count && i >= 0 && i < this.data.bars.length ? i : -1;
    }
    zoom(f) { this.count *= f; if (this.data) { this.count = Math.max(20, Math.min(this.data.bars.length, Math.round(this.count))); this.end = Math.max(this.count, Math.min(this.data.bars.length, this.end)); } this.draw(); }

    draw() {
      if (!this.data || !this.cv.clientWidth) return;
      const { c, w, h } = setup(this.cv);
      const { bars, ind, trades = [], levels = [], params = B.DEFAULTS } = this.data;
      const up = css('--up') || '#16a34a', down = css('--down') || '#dc2626', grid = css('--grid') || 'rgba(0,0,0,.08)', text = css('--muted') || '#64748b', ink = css('--ink') || '#111';
      c.clearRect(0, 0, w, h);
      const padR = 56, padB = 22, padT = 8;
      const cw = w - padR, ch = h - padB - padT;
      const s = Math.max(0, this.end - this.count), e = this.end;
      let lo = Infinity, hi = -Infinity;
      for (let i = s; i < e; i++) { lo = Math.min(lo, bars[i].l); hi = Math.max(hi, bars[i].h); }
      levels.forEach(l => { lo = Math.min(lo, l.price); hi = Math.max(hi, l.price); });
      const padP = (hi - lo) * 0.06 || 1;
      lo -= padP; hi += padP;
      const y = p => padT + (hi - p) / (hi - lo) * ch;
      const bw = cw / (e - s);
      const x = i => (i - s + 0.5) * bw;

      // ızgara ve fiyat ekseni
      c.font = '11px system-ui, sans-serif';
      c.fillStyle = text; c.strokeStyle = grid; c.lineWidth = 1;
      const step = niceStep((hi - lo) / 5);
      for (let p = Math.ceil(lo / step) * step; p <= hi; p += step) {
        c.beginPath(); c.moveTo(0, y(p)); c.lineTo(cw, y(p)); c.stroke();
        c.textAlign = 'left'; c.textBaseline = 'middle';
        c.fillText(B.fmt(p, p < 10 ? 2 : p < 100 ? 2 : 1), cw + 6, y(p));
      }
      // tarih ekseni
      c.textAlign = 'center'; c.textBaseline = 'top';
      let lastM = -1;
      const every = Math.ceil(70 / bw);
      for (let i = s; i < e; i += 1) {
        const d = new Date(bars[i].t);
        const m = d.getUTCFullYear() * 12 + d.getUTCMonth();
        if (m !== lastM && (i - s) % 1 === 0) {
          if (lastM !== -1 && (i - s) >= every / 2) {
            c.fillText(d.toLocaleDateString('tr-TR', { month: 'short', year: '2-digit', timeZone: 'UTC' }), x(i), h - padB + 5);
            c.beginPath(); c.moveTo(x(i), padT); c.lineTo(x(i), h - padB); c.stroke();
          }
          lastM = m;
          i += every - 1;
        }
      }

      // mumlar
      const body = Math.max(1, bw * 0.7);
      for (let i = s; i < e; i++) {
        const b = bars[i];
        const col = b.c >= b.o ? up : down;
        c.strokeStyle = col; c.fillStyle = col;
        c.beginPath(); c.moveTo(x(i), y(b.h)); c.lineTo(x(i), y(b.l)); c.stroke();
        const top = y(Math.max(b.o, b.c)), bot = y(Math.min(b.o, b.c));
        c.fillRect(x(i) - body / 2, top, body, Math.max(1, bot - top));
      }
      // ortalamalar
      const line = (arr, color, width) => {
        c.strokeStyle = color; c.lineWidth = width; c.beginPath();
        let started = false;
        for (let i = s; i < e; i++) {
          if (isNaN(arr[i])) continue;
          if (!started) { c.moveTo(x(i), y(arr[i])); started = true; } else c.lineTo(x(i), y(arr[i]));
        }
        c.stroke();
      };
      if (ind) {
        line(ind.emaT, '#a855f7', 1.6);
        line(ind.emaS, '#f59e0b', 1.3);
        line(ind.emaF, '#3b82f6', 1.3);
      }
      // işlemler
      trades.forEach(t => {
        if (t.exitI < s || t.entryI >= e) return;
        const win = t.pnl > 0;
        c.fillStyle = win ? 'rgba(22,163,74,.10)' : 'rgba(220,38,38,.10)';
        c.fillRect(x(Math.max(t.entryI, s)) - bw / 2, padT, (Math.min(t.exitI, e - 1) - Math.max(t.entryI, s) + 1) * bw, ch);
        tri(c, x(t.entryI), y(bars[t.entryI].l) + 10, 6, true, up);
        (t.exits || []).forEach(ex => tri(c, x(ex.i), y(bars[ex.i].h) - 10, 6, false, ex.why.startsWith('Kısmi') || ex.why === 'Hedef' ? '#f59e0b' : down));
      });
      // seviyeler (giriş, stop, hedef)
      levels.forEach(l => {
        c.strokeStyle = l.color; c.lineWidth = 1.2; c.setLineDash([5, 4]);
        c.beginPath(); c.moveTo(0, y(l.price)); c.lineTo(cw, y(l.price)); c.stroke();
        c.setLineDash([]);
        c.fillStyle = l.color;
        c.fillRect(cw, y(l.price) - 8, padR, 16);
        c.fillStyle = '#fff'; c.textAlign = 'left'; c.textBaseline = 'middle';
        c.fillText(B.fmt(l.price), cw + 4, y(l.price));
        c.fillStyle = l.color; c.textAlign = 'right';
        c.fillText(l.label, cw - 4, y(l.price) - 9);
      });
      // bilgi satırı
      const hi2 = this.hover >= 0 ? this.hover : e - 1;
      const b = bars[hi2];
      if (b) {
        if (this.hover >= 0) { c.strokeStyle = text; c.setLineDash([2, 3]); c.beginPath(); c.moveTo(x(hi2), padT); c.lineTo(x(hi2), h - padB); c.stroke(); c.setLineDash([]); }
        const chg = hi2 > 0 ? b.c / bars[hi2 - 1].c - 1 : 0;
        const info = w < 460
          ? `${B.fmtDate(b.t)}  K ${B.fmt(b.c)}  ${B.fmtPct(chg, 2)}`
          : `${B.fmtDate(b.t)}  A ${B.fmt(b.o)}  Y ${B.fmt(b.h)}  D ${B.fmt(b.l)}  K ${B.fmt(b.c)}  ${B.fmtPct(chg, 2)}`;
        c.font = '12px system-ui, sans-serif'; c.textAlign = 'left'; c.textBaseline = 'top';
        const tw = c.measureText(info).width;
        c.fillStyle = css('--card') || '#fff'; c.globalAlpha = 0.85; c.fillRect(4, padT, tw + 10, 18); c.globalAlpha = 1;
        c.fillStyle = ink; c.fillText(info, 9, padT + 3);
        if (ind) {
          c.font = '11px system-ui, sans-serif';
          const leg = [[`EMA${params.fastLen}`, '#3b82f6'], [`EMA${params.slowLen}`, '#f59e0b'], [`EMA${params.trendLen}`, '#a855f7']];
          let lx = 9;
          leg.forEach(([t, col]) => { c.fillStyle = col; c.fillText(t, lx, padT + 22); lx += c.measureText(t).width + 10; });
        }
      }
    }
  }
  function tri(c, x, y, r, upward, col) {
    c.fillStyle = col; c.beginPath();
    if (upward) { c.moveTo(x, y - r); c.lineTo(x + r, y + r); c.lineTo(x - r, y + r); }
    else { c.moveTo(x, y + r); c.lineTo(x + r, y - r); c.lineTo(x - r, y - r); }
    c.closePath(); c.fill();
  }
  function niceStep(raw) {
    const p = Math.pow(10, Math.floor(Math.log10(raw)));
    const n = raw / p;
    return (n < 1.5 ? 1 : n < 3 ? 2 : n < 7 ? 5 : 10) * p;
  }
  B.PriceChart = PriceChart;

  /** Sermaye eğrisi + al-tut karşılaştırması */
  B.drawEquity = function (canvas, bars, equity, start, capital) {
    const { c, w, h } = setup(canvas);
    c.clearRect(0, 0, w, h);
    const s = start, n = bars.length - s;
    if (n < 2) return;
    const bh = bars.slice(s).map(b => capital * b.c / bars[s].c);
    const eq = equity.slice(s);
    let lo = Math.min(...eq, ...bh), hi = Math.max(...eq, ...bh);
    const pad = (hi - lo) * 0.08 || 1; lo -= pad; hi += pad;
    const padR = 56, padT = 6, padB = 6;
    const x = i => i / (n - 1) * (w - padR);
    const y = v => padT + (hi - v) / (hi - lo) * (h - padT - padB);
    const muted = css('--muted') || '#64748b', grid = css('--grid') || 'rgba(0,0,0,.08)';
    c.strokeStyle = grid; c.fillStyle = muted; c.font = '11px system-ui, sans-serif'; c.textBaseline = 'middle';
    const step = niceStep((hi - lo) / 4);
    for (let v = Math.ceil(lo / step) * step; v <= hi; v += step) {
      c.beginPath(); c.moveTo(0, y(v)); c.lineTo(w - padR, y(v)); c.stroke();
      c.fillText(v >= 1e6 ? (v / 1e6).toLocaleString('tr-TR', { maximumFractionDigits: 2 }) + ' Mn' : Math.round(v / 1000).toLocaleString('tr-TR') + ' B', w - padR + 6, y(v));
    }
    c.strokeStyle = muted; c.setLineDash([4, 3]); c.beginPath(); c.moveTo(0, y(capital)); c.lineTo(w - padR, y(capital)); c.stroke(); c.setLineDash([]);
    const plot = (arr, col, lw) => { c.strokeStyle = col; c.lineWidth = lw; c.beginPath(); arr.forEach((v, i) => (i ? c.lineTo(x(i), y(v)) : c.moveTo(x(i), y(v)))); c.stroke(); };
    plot(bh, '#94a3b8', 1.3);
    plot(eq, css('--accent') || '#2563eb', 2);
  };
})();
